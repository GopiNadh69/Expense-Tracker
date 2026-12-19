package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.ExpenseRepository
import com.example.data.LocalBackupManager
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.SmsMessageLog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// Robolectric 4.16.1 cannot build a sandbox for API 36, so these tests run on API 34.
@Config(sdk = [34])
class LocalRoomRepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var repository: ExpenseRepository
    private lateinit var backupManager: LocalBackupManager

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = context.getSharedPreferences("test_prefs", Context.MODE_PRIVATE).apply {
            edit().clear().commit()
        }
        repository = ExpenseRepository(db.expenseDao(), db.smsLogDao(), prefs)
        backupManager = LocalBackupManager(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun insertObserveBackupClearAndRestore_worksStrictlyLocally() = runTest {
        val e1 = Expense(
            amount = 499.0,
            category = ExpenseCategory.FOOD_AND_DINING.displayName,
            merchant = "Zomato",
            type = "EXPENSE",
            paymentMethod = "UPI"
        )
        val e2 = Expense(
            amount = 45000.0,
            category = ExpenseCategory.INCOME.displayName,
            merchant = "Monthly Salary",
            type = "INCOME",
            paymentMethod = "Bank Transfer"
        )

        repository.addExpense(e1)
        repository.addExpense(e2)

        val current = repository.observeExpenses().first()
        assertEquals(2, current.size)

        // Backup to phone, clear all, verify empty, then restore
        val summary = requireNotNull(backupManager.saveBackup(current, isAutoBackup = true)) { "Backup should be written" }
        assertEquals(2, summary.totalRecords)

        val clearResult = repository.clearAllExpenses()
        assertEquals(2, clearResult.getOrNull())
        assertTrue(repository.observeExpenses().first().isEmpty())

        val loaded = backupManager.loadBackup(summary.fileName)
        assertNotNull(loaded)
        val restoreResult = repository.restoreExpenses(loaded!!)
        assertEquals(2, restoreResult.getOrNull())

        val afterRestore = repository.observeExpenses().first()
        assertEquals(2, afterRestore.size)
    }

    @Test
    fun seedSampleExpensesIfFirstLaunch_doesNotReseedAfterClear() = runTest {
        repository.seedSampleExpensesIfFirstLaunch()
        val seeded = repository.observeExpenses().first()
        assertEquals(7, seeded.size)

        repository.clearAllExpenses()
        assertTrue(repository.observeExpenses().first().isEmpty())

        // Calling seed again should NOT repopulate after first launch flag is set
        repository.seedSampleExpensesIfFirstLaunch()
        assertTrue(repository.observeExpenses().first().isEmpty())
    }

    @Test
    fun addAndObserveSmsLog_worksLocally() = runTest {
        val log = SmsMessageLog(
            sender = "HDFCBK",
            body = "₹320 debited to Swiggy",
            parsedAmount = 320.0,
            parsedMerchant = "Swiggy",
            predictedCategory = ExpenseCategory.FOOD_AND_DINING.displayName,
            confidence = 0.92
        )
        repository.addSmsLog(log)
        val logs = repository.observeSmsLogs().first()
        assertEquals(1, logs.size)
        assertEquals("HDFCBK", logs[0].sender)
    }
}
