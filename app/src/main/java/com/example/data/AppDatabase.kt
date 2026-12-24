package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.migration.Migration
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.model.Expense
import com.example.model.SmsMessageLog

@Database(
    entities = [Expense::class, SmsMessageLog::class],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun expenseDao(): ExpenseDao
    abstract fun smsLogDao(): SmsLogDao

    companion object {
        /**
         * The link between a bank message and the ledger row it wrote, plus the direction that
         * row was given. Version 1 had neither, so a correction had no row to find.
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sms_logs ADD COLUMN expenseId TEXT")
                db.execSQL("ALTER TABLE sms_logs ADD COLUMN parsedType TEXT NOT NULL DEFAULT 'EXPENSE'")
            }
        }

        /**
         * Where each message ended up. Rows written before this have an empty value, which the
         * diagnostics view says plainly instead of guessing a route for them.
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sms_logs ADD COLUMN routing TEXT NOT NULL DEFAULT ''")
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "expense_tracker_local.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
                INSTANCE = instance
                instance
            }
        }
    }
}
