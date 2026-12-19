package com.example.data

import android.content.Context
import android.net.Uri
import com.example.model.Expense
import com.example.model.ExpenseCategory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class BackupFileSummary(
    val fileName: String,
    val filePath: String,
    val timestamp: Long,
    val formattedDate: String,
    val totalRecords: Int,
    val totalExpense: Double,
    val totalIncome: Double,
    val isAutoBackup: Boolean
)

class LocalBackupManager(private val context: Context) {

    private val backupDir: File by lazy {
        File(context.filesDir, "backups").apply {
            if (!exists()) {
                mkdirs()
            }
        }
    }

    private val latestBackupFile: File
        get() = File(backupDir, LATEST_BACKUP_NAME)

    companion object {
        const val LATEST_BACKUP_NAME = "latest_backup.json"
        private const val BACKUP_VERSION = 1
        private const val CSV_LINE_END = "\r\n"
        private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

        // Limits for an imported file. Anything outside them is treated as not a valid backup.
        private const val MAX_IMPORT_CHARS = 8 * 1024 * 1024
        private const val MAX_IMPORT_RECORDS = 20000
        private const val MAX_TEXT_LENGTH = 2000
        private const val MAX_AMOUNT = 1_000_000_000.0
        private const val MIN_DATE_MILLIS = 0L
        private const val MAX_DATE_MILLIS = 4102444800000L // 2100-01-01
    }

    fun suggestedExportFileName(): String {
        val dateStr = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return "ExpenseTracker_Backup_$dateStr.json"
    }

    fun suggestedCsvFileName(): String {
        val dateStr = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return "ExpenseTracker_Ledger_$dateStr.csv"
    }

    /**
     * Serializes expenses into a portable JSON backup string along with summary totals.
     */
    private fun serializeExpenses(
        expenses: List<Expense>,
        isAutoBackup: Boolean,
        now: Long,
        readableDate: String
    ): Triple<String, Double, Double> {
        var totalExpense = 0.0
        var totalIncome = 0.0

        val jsonArray = JSONArray()
        for (expense in expenses) {
            if (expense.type == "INCOME") {
                totalIncome += expense.amount
            } else {
                totalExpense += expense.amount
            }

            val itemObj = JSONObject().apply {
                put("id", expense.id)
                put("amount", expense.amount)
                put("category", expense.category)
                put("merchant", expense.merchant)
                put("type", expense.type)
                put("paymentMethod", expense.paymentMethod)
                put("source", expense.source)
                put("rawText", expense.rawText ?: "")
                put("confidence", expense.confidence)
                put("notes", expense.notes)
                put("dateMillis", expense.dateMillis)
                put("createdAtMillis", expense.createdAtMillis)
            }
            jsonArray.put(itemObj)
        }

        val rootJson = JSONObject().apply {
            put("version", BACKUP_VERSION)
            put("timestamp", now)
            put("formattedDate", readableDate)
            put("totalRecords", expenses.size)
            put("totalExpense", totalExpense)
            put("totalIncome", totalIncome)
            put("isAutoBackup", isAutoBackup)
            put("records", jsonArray)
        }

        return Triple(rootJson.toString(2), totalExpense, totalIncome)
    }

    /**
     * Saves the current list of expenses and incomes to local device storage.
     * Writes to a timestamped file and updates `latest_backup.json`.
     */
    fun saveBackup(expenses: List<Expense>, isAutoBackup: Boolean = false): BackupFileSummary? {
        val now = System.currentTimeMillis()
        val timeStampStr = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
        val readableDate = SimpleDateFormat("MMM dd, yyyy 'at' hh:mm a", Locale.getDefault()).format(Date(now))

        val fileName = if (isAutoBackup) {
            "auto_backup_pre_clear_$timeStampStr.json"
        } else {
            "backup_$timeStampStr.json"
        }

        val targetFile = File(backupDir, fileName)
        val (jsonString, totalExpense, totalIncome) = serializeExpenses(expenses, isAutoBackup, now, readableDate)

        // A full disk or an unwritable directory must not throw out of a button click.
        try {
            targetFile.writeText(jsonString)
            latestBackupFile.writeText(jsonString)
        } catch (_: Exception) {
            return null
        }

        return BackupFileSummary(
            fileName = fileName,
            filePath = targetFile.absolutePath,
            timestamp = now,
            formattedDate = readableDate,
            totalRecords = expenses.size,
            totalExpense = totalExpense,
            totalIncome = totalIncome,
            isAutoBackup = isAutoBackup
        )
    }

    /**
     * Creates/updates a clean JSON file in app's backups directory ready for Android Share Sheet / FileProvider.
     */
    fun prepareShareableBackupFile(expenses: List<Expense>): File? {
        val now = System.currentTimeMillis()
        val readableDate = SimpleDateFormat("MMM dd, yyyy 'at' hh:mm a", Locale.getDefault()).format(Date(now))
        val (jsonString, _, _) = serializeExpenses(expenses, isAutoBackup = false, now = now, readableDate = readableDate)

        val shareFile = File(backupDir, suggestedExportFileName())
        return try {
            shareFile.writeText(jsonString)
            latestBackupFile.writeText(jsonString)
            shareFile
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Exports all expenses directly to a user-selected Uri (e.g., Google Drive, Downloads, SD Card)
     * via Android Storage Access Framework without needing storage permissions.
     */
    fun exportToUri(uri: Uri, expenses: List<Expense>): Result<Int> {
        return try {
            val now = System.currentTimeMillis()
            val readableDate = SimpleDateFormat("MMM dd, yyyy 'at' hh:mm a", Locale.getDefault()).format(Date(now))
            val (jsonString, _, _) = serializeExpenses(expenses, isAutoBackup = false, now = now, readableDate = readableDate)

            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(jsonString.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return Result.failure(IllegalStateException("Could not open selected destination for writing."))

            // Also refresh latest local snapshot
            latestBackupFile.writeText(jsonString)
            Result.success(expenses.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Exports the ledger as CSV to a user-selected Uri so it can be opened in Excel or Sheets.
     * The file carries a UTF-8 byte order mark, which is what makes Excel read the rupee sign and
     * any accented merchant name correctly instead of showing mojibake.
     */
    fun exportCsvToUri(uri: Uri, expenses: List<Expense>): Result<Int> {
        return try {
            val csv = serializeExpensesCsv(expenses)

            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(UTF8_BOM)
                out.write(csv.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return Result.failure(IllegalStateException("Could not open selected destination for writing."))

            Result.success(expenses.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * One row per record with a header row. Fields are quoted only when they contain a comma,
     * a quote or a line break, per RFC 4180, so the file stays readable and still parses.
     */
    private fun serializeExpensesCsv(expenses: List<Expense>): String {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val timeFormat = SimpleDateFormat("HH:mm", Locale.US)
        val builder = StringBuilder()

        builder.append("Date,Time,Type,Category,Merchant,Amount,Payment Method,Source,Confidence,Notes,Raw Text")
        builder.append(CSV_LINE_END)

        for (expense in expenses.sortedByDescending { it.dateMillis }) {
            val date = Date(expense.dateMillis)
            builder.append(csvField(dateFormat.format(date))).append(',')
            builder.append(csvField(timeFormat.format(date))).append(',')
            builder.append(csvField(expense.type)).append(',')
            builder.append(csvField(expense.category)).append(',')
            builder.append(csvField(expense.merchant)).append(',')
            builder.append(String.format(Locale.US, "%.2f", expense.amount)).append(',')
            builder.append(csvField(expense.paymentMethod)).append(',')
            builder.append(csvField(expense.source)).append(',')
            builder.append(String.format(Locale.US, "%.2f", expense.confidence)).append(',')
            builder.append(csvField(expense.notes)).append(',')
            builder.append(csvField(expense.rawText ?: ""))
            builder.append(CSV_LINE_END)
        }

        return builder.toString()
    }

    private fun csvField(value: String): String {
        val needsQuoting = value.contains(',') || value.contains('"') ||
            value.contains('\n') || value.contains('\r')
        if (!needsQuoting) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }

    /**
     * Parses a JSON backup string into a list of Expense entities.
     */
    fun parseBackupJson(content: String): List<Expense>? {
        // A backup this app wrote is a few hundred KB at most. Anything larger is not one of ours.
        if (content.length > MAX_IMPORT_CHARS) return null
        return try {
            val root = JSONObject(content)
            val records = root.getJSONArray("records")
            if (records.length() > MAX_IMPORT_RECORDS) return null
            val list = mutableListOf<Expense>()
            val now = System.currentTimeMillis()

            for (i in 0 until records.length()) {
                val obj = records.getJSONObject(i)
                val dateMillis = obj.optLong("dateMillis", now)
                val createdAtMillis = obj.optLong("createdAtMillis", dateMillis)
                val rawText = obj.optString("rawText").take(MAX_TEXT_LENGTH).takeIf { it.isNotEmpty() }
                val rawId = obj.optString("id", "").ifBlank { UUID.randomUUID().toString() }
                val declaredType = obj.optString("type", "EXPENSE")

                // Every field is clamped or normalised: a backup file is untrusted input.
                val expense = Expense(
                    id = rawId,
                    amount = obj.optDouble("amount", 0.0).coerceIn(0.0, MAX_AMOUNT),
                    category = ExpenseCategory.fromString(
                        obj.optString("category", ExpenseCategory.FOOD_AND_DINING.displayName)
                    ).displayName,
                    merchant = obj.optString("merchant", "Unknown").take(MAX_TEXT_LENGTH),
                    type = if (declaredType.equals("INCOME", ignoreCase = true)) "INCOME" else "EXPENSE",
                    paymentMethod = obj.optString("paymentMethod", "Cash").take(MAX_TEXT_LENGTH),
                    source = obj.optString("source", "MANUAL").take(MAX_TEXT_LENGTH),
                    rawText = rawText,
                    confidence = obj.optDouble("confidence", 1.0).coerceIn(0.0, 1.0),
                    notes = obj.optString("notes", "").take(MAX_TEXT_LENGTH),
                    dateMillis = dateMillis.coerceIn(MIN_DATE_MILLIS, MAX_DATE_MILLIS),
                    createdAtMillis = createdAtMillis,
                    updatedAtMillis = now
                )
                list.add(expense)
            }
            list
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Imports expenses from an external backup file Uri selected on a new or existing phone.
     */
    fun importFromUri(uri: Uri): Result<List<Expense>> {
        return try {
            val content = context.contentResolver.openInputStream(uri)?.use { input ->
                input.bufferedReader(Charsets.UTF_8).readText()
            } ?: return Result.failure(IllegalStateException("Could not open selected backup file."))

            val parsed = parseBackupJson(content)
                ?: return Result.failure(IllegalArgumentException("The selected file is not a valid Expense Tracker JSON backup."))

            // Cache imported content as a local backup snapshot too
            latestBackupFile.writeText(content)
            Result.success(parsed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Reads and parses expenses from a specified local backup file (or latest backup by default).
     */
    fun loadBackup(fileName: String = LATEST_BACKUP_NAME): List<Expense>? {
        if (!isSafeBackupName(fileName)) return null
        val file = File(backupDir, fileName)
        if (!file.exists()) return null
        return try {
            parseBackupJson(file.readText())
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Returns the summary of the latest backup file, if one exists.
     */
    fun getLatestBackupSummary(): BackupFileSummary? {
        if (!latestBackupFile.exists()) return null
        return parseFileSummary(latestBackupFile)
    }

    /**
     * Returns all saved backups sorted with newest first.
     */
    fun getAllBackups(): List<BackupFileSummary> {
        val files = backupDir.listFiles { f -> f.name.endsWith(".json") && f.name != LATEST_BACKUP_NAME }
            ?: return emptyList()

        return files.mapNotNull { parseFileSummary(it) }
            .sortedByDescending { it.timestamp }
    }

    private fun parseFileSummary(file: File): BackupFileSummary? {
        return try {
            val content = file.readText()
            val root = JSONObject(content)
            val timestamp = root.optLong("timestamp", file.lastModified())
            val readableDate = root.optString(
                "formattedDate",
                SimpleDateFormat("MMM dd, yyyy 'at' hh:mm a", Locale.getDefault()).format(Date(timestamp))
            )
            val totalRecords = root.optInt("totalRecords", root.optJSONArray("records")?.length() ?: 0)
            val totalExpense = root.optDouble("totalExpense", 0.0)
            val totalIncome = root.optDouble("totalIncome", 0.0)
            val isAutoBackup = root.optBoolean("isAutoBackup", file.name.startsWith("auto_backup"))

            BackupFileSummary(
                fileName = file.name,
                filePath = file.absolutePath,
                timestamp = timestamp,
                formattedDate = readableDate,
                totalRecords = totalRecords,
                totalExpense = totalExpense,
                totalIncome = totalIncome,
                isAutoBackup = isAutoBackup
            )
        } catch (_: Exception) {
            null
        }
    }

    fun deleteBackup(fileName: String): Boolean {
        if (!isSafeBackupName(fileName)) return false
        val file = File(backupDir, fileName)
        return if (file.exists()) file.delete() else false
    }

    /**
     * Backup names are plain file names inside the backups directory. Rejecting separators and
     * ".." keeps a name that came from anywhere but the directory listing from escaping it.
     */
    private fun isSafeBackupName(fileName: String): Boolean {
        return fileName.isNotBlank() &&
            !fileName.contains('/') &&
            !fileName.contains('\\') &&
            !fileName.contains("..")
    }
}
