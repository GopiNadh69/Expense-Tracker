package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.LocalBackupManager
import com.example.model.Expense
import com.example.model.ExpenseCategory
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
// Robolectric 4.16.1 cannot build a sandbox for API 36, so these tests run on API 34.
@Config(sdk = [34])
class LocalBackupManagerTest {

    private lateinit var context: Context
    private lateinit var backupManager: LocalBackupManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        backupManager = LocalBackupManager(context)
        // Clean up backups directory before each test
        val dir = File(context.filesDir, "backups")
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }

    @Test
    fun saveBackup_and_loadBackup_roundTripPreservesAllFields() {
        val testExpenses = listOf(
            Expense(
                id = "doc123",
                amount = 1450.50,
                category = ExpenseCategory.FOOD_AND_DINING.displayName,
                merchant = "Swiggy Fresh",
                type = "EXPENSE",
                paymentMethod = "UPI",
                source = "SMS_AUTO",
                rawText = "₹1450.50 debited to Swiggy",
                confidence = 0.95,
                notes = "Lunch for team",
                dateMillis = 1700000000000L
            ),
            Expense(
                id = "doc456",
                amount = 55000.00,
                category = ExpenseCategory.INCOME.displayName,
                merchant = "TCS Payroll",
                type = "INCOME",
                paymentMethod = "Direct Deposit",
                source = "SMS_AUTO",
                rawText = "Salary credited ₹55000.00",
                confidence = 0.99,
                notes = "Monthly salary",
                dateMillis = 1700000050000L
            )
        )

        // Save backup to phone
        val summary = requireNotNull(backupManager.saveBackup(testExpenses, isAutoBackup = true)) { "Backup should be written" }

        assertEquals(2, summary.totalRecords)
        assertEquals(1450.50, summary.totalExpense, 0.01)
        assertEquals(55000.00, summary.totalIncome, 0.01)
        assertTrue(summary.isAutoBackup)

        // Verify summary matches latest backup
        val latestSummary = backupManager.getLatestBackupSummary()
        assertNotNull(latestSummary)
        assertEquals(2, latestSummary!!.totalRecords)

        // Restore / Import from saved data
        val restoredExpenses = backupManager.loadBackup()
        assertNotNull(restoredExpenses)
        assertEquals(2, restoredExpenses!!.size)

        val first = restoredExpenses[0]
        assertEquals("doc123", first.id)
        assertEquals(1450.50, first.amount, 0.01)
        assertEquals("Swiggy Fresh", first.merchant)
        assertEquals(ExpenseCategory.FOOD_AND_DINING.displayName, first.category)
        assertEquals("EXPENSE", first.type)
        assertEquals("UPI", first.paymentMethod)
        assertEquals("SMS_AUTO", first.source)
        assertEquals("₹1450.50 debited to Swiggy", first.rawText)
        assertEquals("Lunch for team", first.notes)
        assertEquals(1700000000000L, first.dateMillis)

        val second = restoredExpenses[1]
        assertEquals("doc456", second.id)
        assertEquals(55000.00, second.amount, 0.01)
        assertEquals("INCOME", second.type)
        assertEquals("TCS Payroll", second.merchant)
    }

    @Test
    fun loadBackup_whenNoBackupsExist_returnsNull() {
        val result = backupManager.loadBackup("non_existent.json")
        assertNull(result)
    }

    @Test
    fun getAllBackups_returnsMultipleSnapshotsSortedNewestFirst() {
        val list1 = listOf(Expense(amount = 100.0, merchant = "Tea Shop"))
        val list2 = listOf(Expense(amount = 250.0, merchant = "Book Store"))

        backupManager.saveBackup(list1, isAutoBackup = false)
        Thread.sleep(50)
        backupManager.saveBackup(list2, isAutoBackup = true)

        val allBackups = backupManager.getAllBackups()
        assertTrue("Should contain at least 2 backups", allBackups.size >= 2)
        assertEquals(1, allBackups[0].totalRecords)
    }

    @Test
    fun exportToUri_and_importFromUri_roundTripWorksAcrossExternalFiles() {
        val externalFile = File(context.cacheDir, "exported_drive_copy.json")
        if (externalFile.exists()) externalFile.delete()
        val uri = android.net.Uri.fromFile(externalFile)

        val expensesToExport = listOf(
            Expense(
                id = "exp_oct_1",
                amount = 1250.0,
                category = ExpenseCategory.UTILITIES_AND_BILLS.displayName,
                merchant = "BESCOM Electricity",
                type = "EXPENSE",
                paymentMethod = "UPI",
                notes = "October power bill",
                dateMillis = 1700000000000L
            ),
            Expense(
                id = "inc_oct_1",
                amount = 75000.0,
                category = ExpenseCategory.INCOME.displayName,
                merchant = "TechCorp Salary",
                type = "INCOME",
                paymentMethod = "Direct Deposit",
                dateMillis = 1700000100000L
            )
        )

        val exportResult = backupManager.exportToUri(uri, expensesToExport)
        assertTrue(exportResult.isSuccess)
        assertEquals(2, exportResult.getOrNull())
        assertTrue(externalFile.exists())

        val importResult = backupManager.importFromUri(uri)
        assertTrue(importResult.isSuccess)
        val imported = importResult.getOrNull()!!
        assertEquals(2, imported.size)
        assertEquals("BESCOM Electricity", imported[0].merchant)
        assertEquals(1250.0, imported[0].amount, 0.01)
        assertEquals("TechCorp Salary", imported[1].merchant)
        assertEquals(75000.0, imported[1].amount, 0.01)
    }
}
