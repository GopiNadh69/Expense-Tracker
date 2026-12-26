package com.example.data

import android.accounts.Account
import android.content.Context
import android.content.Intent
import com.example.auth.GoogleAccountStore
import com.google.android.gms.auth.GoogleAuthException
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException

/**
 * The one file the app keeps in Drive.
 *
 * It lives in the app's own data folder (`appDataFolder`), which is the part of Drive only this
 * app can see: the user's other files are never listed, never read and never touched, and the
 * backup does not appear among their documents.
 *
 * Only one file is kept. Backing up again replaces its contents rather than piling up copies, so
 * restoring never has to guess which one is the newest.
 */
class DriveBackupClient(private val context: Context) {

    /** What happened, in terms the screen can say out loud. */
    sealed class Result<out T> {
        data class Success<T>(val value: T) : Result<T>()
        object NotSignedIn : Result<Nothing>()
        object NoNetwork : Result<Nothing>()
        object Empty : Result<Nothing>()
        data class NeedsPermission(val intent: Intent) : Result<Nothing>()
        data class Refused(val message: String) : Result<Nothing>()
    }

    private val accountStore = GoogleAccountStore(context)

    fun signedInEmail(): String? = accountStore.current()?.email

    /** Replaces the copy in Drive with [json]. */
    fun backUp(json: String): Result<Unit> {
        val token = when (val granted = accessToken()) {
            is Result.Success -> granted.value
            is Result.NeedsPermission -> return granted
            is Result.Refused -> return granted
            Result.NotSignedIn -> return Result.NotSignedIn
            Result.NoNetwork -> return Result.NoNetwork
            Result.Empty -> return Result.Empty
        }

        return try {
            val existing = findFileId(token)
            val fileId = existing ?: createFile(token)
                ?: return Result.Refused("Drive would not create the file.")
            writeContent(token, fileId, json)
            Result.Success(Unit)
        } catch (noNetwork: UnknownHostException) {
            Result.NoNetwork
        } catch (io: IOException) {
            Result.NoNetwork
        } catch (error: Exception) {
            Result.Refused(error.message ?: "Drive could not be reached.")
        }
    }

    /** The backup already in Drive, or [Result.Empty] when there is none. */
    fun download(): Result<String> {
        val token = when (val granted = accessToken()) {
            is Result.Success -> granted.value
            is Result.NeedsPermission -> return granted
            is Result.Refused -> return granted
            Result.NotSignedIn -> return Result.NotSignedIn
            Result.NoNetwork -> return Result.NoNetwork
            Result.Empty -> return Result.Empty
        }

        return try {
            val id = findFileId(token) ?: return Result.Empty
            val text = readContent(token, id)
            if (text.isNullOrBlank()) Result.Empty else Result.Success(text)
        } catch (noNetwork: UnknownHostException) {
            Result.NoNetwork
        } catch (io: IOException) {
            Result.NoNetwork
        } catch (error: Exception) {
            Result.Refused(error.message ?: "Drive could not be reached.")
        }
    }

    // ---- the token ---------------------------------------------------------------------------

    private fun accessToken(): Result<String> {
        val email = signedInEmail() ?: return Result.NotSignedIn
        return try {
            val token = GoogleAuthUtil.getToken(
                context,
                Account(email, GOOGLE_ACCOUNT_TYPE),
                "oauth2:$DRIVE_APPDATA_SCOPE"
            )
            Result.Success(token)
        } catch (recoverable: UserRecoverableAuthException) {
            val intent = recoverable.intent
            if (intent != null) {
                Result.NeedsPermission(intent)
            } else {
                Result.Refused("Drive access has not been allowed for this app.")
            }
        } catch (refused: GoogleAuthException) {
            Result.Refused(refused.message ?: "Google would not give this app access to Drive.")
        } catch (io: IOException) {
            Result.NoNetwork
        }
    }

    // ---- the Drive calls ---------------------------------------------------------------------

    private fun findFileId(token: String): String? {
        val url = URL(
            "$DRIVE_FILES?spaces=appDataFolder&pageSize=10" +
                "&fields=files(id,name,modifiedTime)&orderBy=modifiedTime%20desc&q=trashed%3Dfalse"
        )
        val response = call("GET", url, token, null)
        val files = JSONObject(response).optJSONArray("files") ?: return null
        for (index in 0 until files.length()) {
            val file = files.optJSONObject(index) ?: continue
            if (file.optString("name") == FILE_NAME) return file.optString("id")
        }
        return null
    }

    private fun createFile(token: String): String? {
        val metadata = JSONObject().apply {
            put("name", FILE_NAME)
            put("parents", org.json.JSONArray().put("appDataFolder"))
        }
        val response = call("POST", URL(DRIVE_FILES), token, metadata.toString())
        return JSONObject(response).optString("id").takeIf { it.isNotBlank() }
    }

    private fun writeContent(token: String, fileId: String, json: String) {
        call("PATCH", URL("$DRIVE_UPLOAD/$fileId?uploadType=media"), token, json)
    }

    private fun readContent(token: String, fileId: String): String? {
        return call("GET", URL("$DRIVE_FILES/$fileId?alt=media"), token, null)
    }

    /**
     * One request, with the token in the header. A 401 is reported as a refusal rather than
     * retried in a loop: a token that has gone stale is replaced on the next attempt, and a loop
     * here would only hammer Drive.
     */
    private fun call(method: String, url: URL, token: String, body: String?): String {
        val connection = url.openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = method
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.connectTimeout = 20_000
            connection.readTimeout = 20_000
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { out -> out.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status == 401) throw IOException("Drive did not accept the sign-in.")
            if (status == 403) throw IOException("Drive refused the request.")
            if (status !in 200..299) throw IOException("Drive answered $status.")
            text
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val FILE_NAME = "expense_tracker_backup.json"
        const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"

        private const val GOOGLE_ACCOUNT_TYPE = "com.google"
        private const val DRIVE_FILES = "https://www.googleapis.com/drive/v3/files"
        private const val DRIVE_UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
    }
}
