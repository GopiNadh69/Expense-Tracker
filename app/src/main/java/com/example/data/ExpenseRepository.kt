package com.example.data

import android.content.Context
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.SmsMessageLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class ExpenseRepository(
    private val expenseDao: ExpenseDao,
    private val smsLogDao: SmsLogDao
) {

    constructor(context: Context) : this(
        expenseDao = AppDatabase.getInstance(context.applicationContext).expenseDao(),
        smsLogDao = AppDatabase.getInstance(context.applicationContext).smsLogDao()
    )

    fun observeExpenses(): Flow<List<Expense>> = expenseDao.observeAllExpenses()

    suspend fun addExpense(expense: Expense): Result<String> {
        return try {
            val now = System.currentTimeMillis()
            val id = expense.id.ifBlank { UUID.randomUUID().toString() }
            val record = expense.copy(
                id = id,
                createdAtMillis = if (expense.createdAtMillis > 0) expense.createdAtMillis else now,
                updatedAtMillis = now
            )
            expenseDao.insertExpense(record)
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateExpense(expense: Expense): Result<Unit> {
        return try {
            require(expense.id.isNotBlank()) { "Expense ID must not be blank for update" }
            expenseDao.updateExpense(expense.copy(updatedAtMillis = System.currentTimeMillis()))
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteExpense(expenseId: String): Result<Unit> {
        return try {
            expenseDao.deleteExpenseById(expenseId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun clearAllExpenses(): Result<Int> {
        return try {
            val deletedCount = expenseDao.deleteAllExpenses()
            Result.success(deletedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun restoreExpenses(expenses: List<Expense>): Result<Int> {
        return try {
            if (expenses.isEmpty()) {
                return Result.success(0)
            }
            val now = System.currentTimeMillis()
            val normalized = expenses.map { exp ->
                exp.copy(
                    id = exp.id.ifBlank { UUID.randomUUID().toString() },
                    updatedAtMillis = now
                )
            }
            expenseDao.insertExpenses(normalized)
            Result.success(normalized.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun observeSmsLogs(): Flow<List<SmsMessageLog>> = smsLogDao.observeAllSmsLogs()

    suspend fun addSmsLog(log: SmsMessageLog): Result<String> {
        return try {
            val id = log.id.ifBlank { UUID.randomUUID().toString() }
            smsLogDao.insertSmsLog(log.copy(id = id))
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** The row already kept for this message body, or null when it has never been seen. */
    suspend fun findSmsLogByBody(body: String): SmsMessageLog? {
        return try {
            smsLogDao.findByBody(body)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    suspend fun linkSmsLog(logId: String, expenseId: String?): Result<Unit> {
        return try {
            smsLogDao.setExpenseLink(logId, expenseId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Corrects the ledger row a bank message produced. The amount, the category and the direction
     * are written in one update, so a row can never sit in Spent carrying an income amount, and
     * the totals move in the same step.
     */
    suspend fun updateSmsEntry(
        log: SmsMessageLog,
        amount: Double,
        category: ExpenseCategory,
        type: String
    ): Result<Unit> {
        return try {
            if (amount <= 0.0) {
                return Result.failure(IllegalArgumentException("An amount has to be more than zero."))
            }
            val expenseId = log.expenseId
                ?: return Result.failure(IllegalStateException("This message has no ledger entry to change."))
            val existing = expenseDao.getExpenseById(expenseId)
                ?: return Result.failure(IllegalStateException("The ledger entry for this message is gone."))

            expenseDao.updateExpense(
                existing.copy(
                    amount = amount,
                    category = category.displayName,
                    type = type,
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
            // The history row shows what the ledger now holds, not what the SMS first said.
            smsLogDao.updateParsed(log.id, amount, category.displayName, type)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Removes the ledger row a bank message produced. The message itself stays in the history
     * with no ledger row attached, so nothing the app has seen disappears from the list.
     */
    suspend fun deleteSmsEntry(log: SmsMessageLog): Result<Unit> {
        return try {
            val expenseId = log.expenseId
            if (expenseId != null) {
                expenseDao.deleteExpenseById(expenseId)
            }
            smsLogDao.setExpenseLink(log.id, null)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun markSmsProcessed(logId: String): Result<Unit> {
        return try {
            smsLogDao.markProcessed(logId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
