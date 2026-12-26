package com.example

import com.example.data.MerchantCategoryMemory
import com.example.ml.BankSmsParser
import com.example.ml.CategorySource
import com.example.ml.NaiveBayesClassifier
import com.example.model.ExpenseCategory
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Where a real message's category comes from, in the order the parser decides it: the user's own
 * correction for the merchant, then a word that names what was bought, then the model.
 *
 * The messages below are the ones that were landing in Miscellaneous: a UPI alert that carries a
 * handle and the word "VPA", with the shop's name glued into the handle where no whole word can
 * find it. Values are invented; none of them is from a real message.
 */
class BankSmsCategoryTest {

    private val parser = BankSmsParser(NaiveBayesClassifier())

    private fun parserWith(memory: MerchantCategoryMemory) =
        BankSmsParser(NaiveBayesClassifier(), memory)

    @Test
    fun aUpiPaymentToABakery_isFoodAndDining() {
        val parsed = parser.parse(
            "Dear Customer, Your A/c XXXXX1234 has been debited with Rs.250.00 on 26-12-2026 " +
                "to VPA examplebakery@upi (UPI Ref No 000000000001). " +
                "Available Balance is Rs.1,000.00. -EXAMPLEBK"
        )
        assertEquals(ExpenseCategory.FOOD_AND_DINING, parsed.predictedCategory)
        assertEquals(CategorySource.MERCHANT_WORDS, parsed.categorySource)
        assertEquals(250.0, parsed.amount ?: 0.0, 0.01)
        assertEquals("EXPENSE", parsed.type)
    }

    @Test
    fun aUpiPaymentToAGroceryShop_isGroceries() {
        val parsed = parser.parse("Rs.500.00 debited to VPA examplekirana@upi on 26-12-26.")
        assertEquals(ExpenseCategory.GROCERIES, parsed.predictedCategory)
        assertEquals(CategorySource.MERCHANT_WORDS, parsed.categorySource)
    }

    @Test
    fun theUsersOwnCorrection_winsOverTheWordsAndTheModel() {
        val memory = MerchantCategoryMemory()
        // The merchant as the parser reads it off the message, which is what a correction stores.
        memory.remember("examplebakery@upi", ExpenseCategory.SHOPPING)
        val parsed = parserWith(memory).parse(
            "Rs.250.00 debited to VPA examplebakery@upi on 26-12-26. Avl Bal Rs.1,000.00"
        )
        assertEquals(ExpenseCategory.SHOPPING, parsed.predictedCategory)
        assertEquals(CategorySource.YOUR_CORRECTION, parsed.categorySource)
    }

    @Test
    fun aMessageWithNothingRecognisable_isLeftToTheModel() {
        val parsed = parser.parse("Rs.100.00 debited to VPA qwerty@upi on 26-12-26.")
        assertEquals(ExpenseCategory.MISCELLANEOUS, parsed.predictedCategory)
        assertEquals(CategorySource.MODEL, parsed.categorySource)
    }

    @Test
    fun moneyThatArrivedIsIncome_whateverTheShopWas() {
        val parsed = parser.parse(
            "Rs.450.00 credited to your A/c XX0001 on 26-12-26 from VPA examplebakery@upi"
        )
        assertEquals("INCOME", parsed.type)
        assertEquals(ExpenseCategory.INCOME, parsed.predictedCategory)
    }

    /**
     * "Credit card" is the card, not a credit. The two words used to be read as a credit and a
     * restaurant spend on a credit card came back as Salary & Income.
     */
    @Test
    fun aSpendOnACreditCard_isNotIncome() {
        val parsed = parser.parse(
            "Your HDFC Bank Credit Card ending 0000 has been charged Rs.1,000.50 at DOMINOS PIZZA " +
                "on 14-11-26."
        )
        assertEquals("EXPENSE", parsed.type)
        assertEquals(ExpenseCategory.FOOD_AND_DINING, parsed.predictedCategory)
    }

    @Test
    fun aDebitWordedAsSentToAHandle_isStillASpend() {
        val parsed = parser.parse("Sent Rs.120.00 from Kotak Bank A/c X0001 to VPA examplebakers@upi")
        assertEquals("EXPENSE", parsed.type)
        assertEquals(ExpenseCategory.FOOD_AND_DINING, parsed.predictedCategory)
    }
}
