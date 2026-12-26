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
 * Its own home is the app's data folder (`appDataFolder`), which only this app can see: the user's
 * other files are never listed, read or touched, and the backup does not appear among their
 * documents.
 *
 * If Google will not allow that scope - the app is not verified for it, or the consent screen does
 * not offer it - the app falls back to `drive.file`, which reaches only files this app created.
 * That puts the backup in the user's own Drive under [FILE_NAME], so the screen says which of the
 * two it used rather than leaving them to guess.
 *
 * Only one file is kept either way. Backing up again replaces its contents, so restoring never has
 * to choose between copies.
 */
class DriveBackupClient(private val context: Context) {

    /** Where the file can live, and the scope that reaches it. */
    data class Space(
        val scope: String,
        /** The folder a new file is created in, or null for the top of the user's Drive. */
        val parent: String?,
        /** Whether this is the app's own folder rather than the visible Drive. */
        val appFolder: Boolean
    )

    /** What happened, in terms the screen can say out loud. */
    sealed class Result<out T> {
        data class Success<T>(val value: T, val appFolder: Boolean = true) : Result<T>()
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
        var last: Result<Unit> = Result.Refused("Drive could not be reached.")
        for (space in placesToTry()) {
            val outcome = attempt(space) { token -> upload(token, space, json) }
            when (outcome) {
                is Result.Success -> return outcome
                is Result.Refused -> last = outcome
                else -> return outcome
            }
        }
        return last
    }

    /** The backup already in Drive, or [Result.Empty] when there is none. */
    fun download(): Result<String> {
        var last: Result<String> = Result.Refused("Drive could not be reached.")
        var empty = false
        for (space in placesToTry()) {
            val outcome = attempt(space) { token -> fetch(token, space) }
            when (outcome) {
                is Result.Success -> return outcome
                is Result.Refused -> last = outcome
                Result.Empty -> empty = true
                else -> return outcome
            }
        }
        return if (empty) Result.Empty else last
    }

    /**
     * The app's own folder first, then the visible Drive. The second is only reached when the first
     * is refused outright, because it means the file shows up in the user's Drive.
     */
    fun placesToTry(): List<Space> = listOf(
        Space(APP_FOLDER_SCOPE, "appDataFolder", appFolder = true),
        Space(FILE_SCOPE, null, appFolder = false)
    )

    // ---- one place at a time -----------------------------------------------------------------

    private fun <T> attempt(space: Space, block: (String) -> T): Result<T> {
        val token = when (val granted = accessToken(space.scope)) {
            is Result.Success -> granted.value
            is Result.NeedsPermission -> return granted
            is Result.Refused -> return granted
            Result.NotSignedIn -> return Result.NotSignedIn
            Result.NoNetwork -> return Result.NoNetwork
            Result.Empty -> return Result.Empty
        }
        return try {
            Result.Success(block(token), space.appFolder)
        } catch (nothing: NoSuchFile) {
            Result.Empty
        } catch (refused: ScopeRefused) {
            Result.Refused(refused.message ?: "Drive refused the request.")
        } catch (noNetwork: UnknownHostException) {
            Result.NoNetwork
        } catch (io: IOException) {
            Result.NoNetwork
        } catch (error: Exception) {
            Result.Refused(error.message ?: "Drive could not be reached.")
        }
    }

    private fun upload(token: String, space: Space, json: String) {
        val existing = findFileId(space, token)
        val fileId = existing ?: createFile(space, token)
        writeContent(space, token, fileId, json)
    }

    private fun fetch(token: String, space: Space): String {
        val id = findFileId(space, token)
            ?: throw NoSuchFile()
        val text = call("GET", URL("$DRIVE_FILES/$id?alt=media"), space, token, null)
        if (text.isBlank()) throw NoSuchFile()
        return text
    }

    // ---- the token ---------------------------------------------------------------------------

    private fun accessToken(scope: String): Result<String> {
        val email = signedInEmail() ?: return Result.NotSignedIn
        return try {
            Result.Success(
                GoogleAuthUtil.getToken(context, Account(email, GOOGLE_ACCOUNT_TYPE), "oauth2:$scope")
            )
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

    private fun freshToken(scope: String, stale: String): String {
        try {
            GoogleAuthUtil.invalidateToken(context, stale)
        } catch (_: Exception) {
            // Nothing to do: the request below asks for a token either way.
        }
        return when (val granted = accessToken(scope)) {
            is Result.Success -> granted.value
            is Result.NeedsPermission -> throw ScopeRefused("Google needs permission again.")
            is Result.Refused -> throw ScopeRefused(granted.message)
            Result.NotSignedIn -> throw ScopeRefused("Not signed in any more.")
            Result.NoNetwork -> throw UnknownHostException("no connection")
            Result.Empty -> throw ScopeRefused("No account to use.")
        }
    }

    // ---- the Drive calls ---------------------------------------------------------------------

    private fun findFileId(space: Space, token: String): String? {
        val query = if (space.appFolder) {
            "$DRIVE_FILES?spaces=appDataFolder&pageSize=10" +
                "&fields=files(id,name,modifiedTime)&orderBy=modifiedTime%20desc&q=trashed%3Dfalse"
        } else {
            "$DRIVE_FILES?pageSize=10&fields=files(id,name,modifiedTime)" +
                "&orderBy=modifiedTime%20desc&q=name%3D%27${FILE_NAME.replace("'", "%27")}%27%20and%20trashed%3Dfalse"
        }
        val response = call("GET", URL(query), space, token, null)
        val files = JSONObject(response).optJSONArray("files") ?: return null
        for (index in 0 until files.length()) {
            val file = files.optJSONObject(index) ?: continue
            if (file.optString("name") == FILE_NAME) return file.optString("id")
        }
        return null
    }

    private fun createFile(space: Space, token: String): String {
        val metadata = JSONObject().apply {
            put("name", FILE_NAME)
            space.parent?.let { put("parents", org.json.JSONArray().put(it)) }
        }
        val response = call("POST", URL(DRIVE_FILES), space, token, metadata.toString())
        return JSONObject(response).optString("id").takeIf { it.isNotBlank() }
            ?: throw IOException("Drive did not name the file it created.")
    }

    private fun writeContent(space: Space, token: String, fileId: String, json: String) {
        call("PATCH", URL("$DRIVE_UPLOAD/$fileId?uploadType=media"), space, token, json)
    }

    /**
     * One request. A token that has gone stale is replaced and the request is made once more, so a
     * backup does not fail because a token expired between the last one and this one.
     */
    private fun call(
        method: String,
        url: URL,
        space: Space?,
        token: String,
        body: String?
    ): String {
        val first = execute(method, url, token, body)
        if (first.code != 401 || space == null) {
            return finish(first)
        }
        val renewed = freshToken(space.scope, token)
        return finish(execute(method, url, renewed, body))
    }

    private fun execute(method: String, url: URL, token: String, body: String?): Reply {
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
            Reply(status, stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty())
        } finally {
            connection.disconnect()
        }
    }

    private fun finish(reply: Reply): String {
        if (reply.code in 200..299) return reply.body
        if (reply.code == 401) throw ScopeRefused("Drive did not accept the sign-in.")
        if (reply.code == 403) throw ScopeRefused("Drive refused the request.")
        throw IOException("Drive answered ${reply.code}.")
    }

    private data class Reply(val code: Int, val body: String)

    /** Drive said no to this scope or this request; another place may still work. */
    private class ScopeRefused(message: String?) : IOException(message)

    /** There is nothing in this place yet. */
    private class NoSuchFile : IOException("nothing here")

    companion object {
        const val FILE_NAME = "expense_tracker_backup.json"
        const val APP_FOLDER_SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        const val FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"

        private const val GOOGLE_ACCOUNT_TYPE = "com.google"
        private const val DRIVE_FILES = "https://www.googleapis.com/drive/v3/files"
        private const val DRIVE_UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
    }
}
