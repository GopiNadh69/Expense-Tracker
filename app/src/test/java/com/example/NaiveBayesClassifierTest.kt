package com.example

import com.example.ml.BankSmsParser
import com.example.ml.NaiveBayesClassifier
import com.example.model.ExpenseCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NaiveBayesClassifierTest {

    private val classifier = NaiveBayesClassifier()
    private val parser = BankSmsParser(classifier)

    @Test
    fun classify_starbucksSms_predictsFoodAndDining() {
        val sms = "Your card ending 4412 was charged $14.25 at STARBUCKS COFFEE on 24-Oct"
        val explanation = classifier.classify(sms)
        assertEquals(ExpenseCategory.FOOD_AND_DINING, explanation.predictedCategory)
        assertTrue("Confidence should be >= 0.50", explanation.confidence >= 0.50)
    }

    @Test
    fun classify_wholeFoodsSms_predictsGroceries() {
        val sms = "Debit of $84.50 at WHOLE FOODS MARKET from Checking A/c *8902"
        val explanation = classifier.classify(sms)
        assertEquals(ExpenseCategory.GROCERIES, explanation.predictedCategory)
    }

    @Test
    fun classify_shellFuelSms_predictsTransportation() {
        val sms = "Charged $45.00 at SHELL OIL fuel petrol station"
        val explanation = classifier.classify(sms)
        assertEquals(ExpenseCategory.TRANSPORTATION, explanation.predictedCategory)
    }

    @Test
    fun classify_netflixSms_predictsEntertainment() {
        val sms = "Card was charged $19.99 for NETFLIX.COM monthly subscription"
        val explanation = classifier.classify(sms)
        assertEquals(ExpenseCategory.ENTERTAINMENT, explanation.predictedCategory)
    }

    @Test
    fun parseBankSms_extractsAmountAndMerchant() {
        val sms = "Chase: You made a $14.25 transaction at STARBUCKS #102 on card ending 4412."
        val parsed = parser.parse(sms)

        assertNotNull(parsed.amount)
        assertEquals(14.25, parsed.amount!!, 0.01)
        assertNotNull(parsed.merchant)
        assertTrue(parsed.merchant!!.contains("STARBUCKS", ignoreCase = true))
        assertEquals("EXPENSE", parsed.type)
        assertEquals("4412", parsed.accountMask)
        assertEquals(ExpenseCategory.FOOD_AND_DINING, parsed.predictedCategory)
    }

    @Test
    fun parseBankSms_salaryCredit_extractsIncome() {
        val sms = "Direct Deposit of $3,500.00 from ACME CORP PAYROLL has been credited to your account."
        val parsed = parser.parse(sms)

        assertNotNull(parsed.amount)
        assertEquals(3500.00, parsed.amount!!, 0.01)
        assertEquals("INCOME", parsed.type)
        assertEquals(ExpenseCategory.INCOME, parsed.predictedCategory)
    }

    @Test
    fun parseBankSms_indianRupeeSms_extractsAmountAndMerchant() {
        val sms = "₹450.00 debited from HDFC Bank A/c **4102 on 24-OCT to SWIGGY. Avl bal: ₹42,100."
        val parsed = parser.parse(sms)

        assertNotNull(parsed.amount)
        assertEquals(450.00, parsed.amount!!, 0.01)
        assertNotNull(parsed.merchant)
        assertTrue(parsed.merchant!!.contains("SWIGGY", ignoreCase = true))
        assertEquals("EXPENSE", parsed.type)
        assertEquals("4102", parsed.accountMask)
        assertEquals(ExpenseCategory.FOOD_AND_DINING, parsed.predictedCategory)
    }

    @Test
    fun parseBankSms_indianSalaryCredit_extractsIncome() {
        val sms = "Salary of ₹65,000.00 from INFOSYS TECHNOLOGIES has been credited to your A/c **9910."
        val parsed = parser.parse(sms)

        assertNotNull(parsed.amount)
        assertEquals(65000.00, parsed.amount!!, 0.01)
        assertEquals("INCOME", parsed.type)
        assertEquals(ExpenseCategory.INCOME, parsed.predictedCategory)
    }
}
