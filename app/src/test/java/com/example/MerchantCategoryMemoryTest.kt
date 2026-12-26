package com.example

import com.example.data.MerchantCategoryMemory
import com.example.model.ExpenseCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The store behind "I have already told you what this shop is".
 *
 * A correction is kept by merchant name, so the next message from the same shop does not need the
 * same correction again. The names the parser invents for a message with no payee must never become
 * a rule: "Unknown Merchant" would then cover every message without a merchant in it.
 */
class MerchantCategoryMemoryTest {

    private fun memory(): MerchantCategoryMemory = MerchantCategoryMemory()

    @Test
    fun aCorrectionIsRememberedForThatMerchant() {
        val store = memory()
        assertTrue(store.remember("EXAMPLE BAKERY", ExpenseCategory.FOOD_AND_DINING))
        assertEquals(ExpenseCategory.FOOD_AND_DINING, store.categoryFor("EXAMPLE BAKERY"))
    }

    @Test
    fun theSameMerchantWrittenDifferently_isTheSameMerchant() {
        val store = memory()
        store.remember("Example Bakery.", ExpenseCategory.FOOD_AND_DINING)
        assertEquals(ExpenseCategory.FOOD_AND_DINING, store.categoryFor("  EXAMPLE   BAKERY "))
        assertEquals(ExpenseCategory.FOOD_AND_DINING, store.categoryFor("example-bakery"))
    }

    @Test
    fun theSameShopThroughTwoBanks_isOneMerchant() {
        val store = memory()
        store.remember("examplebakery@upi", ExpenseCategory.FOOD_AND_DINING)
        assertEquals(ExpenseCategory.FOOD_AND_DINING, store.categoryFor("examplebakery@examplebank"))
    }

    @Test
    fun anotherMerchantIsNotAffected() {
        val store = memory()
        store.remember("EXAMPLE BAKERY", ExpenseCategory.FOOD_AND_DINING)
        assertNull(store.categoryFor("SECOND BAKERY"))
    }

    @Test
    fun rememberingTheSameCategoryTwice_changesNothing() {
        val store = memory()
        assertTrue(store.remember("EXAMPLE BAKERY", ExpenseCategory.FOOD_AND_DINING))
        assertFalse(store.remember("EXAMPLE BAKERY", ExpenseCategory.FOOD_AND_DINING))
    }

    @Test
    fun forgettingTakesTheRuleBack() {
        val store = memory()
        store.remember("EXAMPLE BAKERY", ExpenseCategory.FOOD_AND_DINING)
        assertTrue(store.forget("EXAMPLE BAKERY"))
        assertNull(store.categoryFor("EXAMPLE BAKERY"))
        assertFalse("Nothing left to forget", store.forget("EXAMPLE BAKERY"))
    }

    @Test
    fun theParsersOwnPlaceholders_areNeverRules() {
        val store = memory()
        assertFalse(store.remember("Unknown Merchant", ExpenseCategory.MISCELLANEOUS))
        assertFalse(store.remember("Direct Deposit", ExpenseCategory.INCOME))
        assertFalse(store.remember("", ExpenseCategory.FOOD_AND_DINING))
        assertFalse(store.remember(null, ExpenseCategory.FOOD_AND_DINING))
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun aRuleSurvivesARestart() {
        val file = File.createTempFile("merchant_categories", ".json")
        try {
            MerchantCategoryMemory(file).remember("EXAMPLE BAKERY", ExpenseCategory.FOOD_AND_DINING)
            val afterRestart = MerchantCategoryMemory(file)
            assertEquals(ExpenseCategory.FOOD_AND_DINING, afterRestart.categoryFor("EXAMPLE BAKERY"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun everyRuleIsListedForTheScreen() {
        val store = memory()
        store.remember("EXAMPLE BAKERY", ExpenseCategory.FOOD_AND_DINING)
        store.remember("BESCOM", ExpenseCategory.UTILITIES_AND_BILLS)
        assertEquals(
            mapOf(
                "example bakery" to ExpenseCategory.FOOD_AND_DINING,
                "bescom" to ExpenseCategory.UTILITIES_AND_BILLS
            ),
            store.all()
        )
    }
}
