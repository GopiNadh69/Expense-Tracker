package com.example

import com.example.ml.CategoryVocabulary
import com.example.model.ExpenseCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The words that decide a category on their own, in the shapes Indian bank messages and UPI payees
 * write them.
 *
 * The cases that used to end up in Miscellaneous are the point: a UPI handle glues the shop's name
 * into one word ("examplebakery@upi"), and the model reads whole words, so nothing in the
 * message said bakery. The cases at the bottom are the words that must not fire: "autopay" is not
 * an auto ride, "parent" is not rent, and "annual service fee" is not a service of any kind.
 */
class CategoryVocabularyTest {

    private fun categoryOf(text: String?): ExpenseCategory? = CategoryVocabulary.lookup(text)?.category

    @Test
    fun aBakeryInAUpiHandle_isFood() {
        assertEquals(ExpenseCategory.FOOD_AND_DINING, categoryOf("to VPA examplebakery@upi"))
        assertEquals(ExpenseCategory.FOOD_AND_DINING, categoryOf("to VPA examplebakery@examplebank"))
        assertEquals(ExpenseCategory.FOOD_AND_DINING, categoryOf("at EXAMPLE BAKERY on 26-12-26"))
    }

    @Test
    fun cakesAndSweets_areFood() {
        assertEquals(ExpenseCategory.FOOD_AND_DINING, categoryOf("debited to CAKE SHOP"))
        assertEquals(ExpenseCategory.FOOD_AND_DINING, categoryOf("debited to VPA examplesweets@upi"))
        assertEquals(ExpenseCategory.FOOD_AND_DINING, categoryOf("paid to a cake shop"))
    }

    @Test
    fun cafesRestaurantsAndDeliveryApps_areFood() {
        assertEquals(ExpenseCategory.FOOD_AND_DINING, categoryOf("debited at CAFE COFFEE DAY"))
        assertEquals(ExpenseCategory.FOOD_AND_DINING, categoryOf("debited to EXAMPLE RESTAURANT"))
        assertEquals(ExpenseCategory.FOOD_AND_DINING, categoryOf("debited to VPA swiggy@upi"))
        assertEquals(ExpenseCategory.FOOD_AND_DINING, categoryOf("debited to VPA zomato@upi"))
    }

    @Test
    fun aGroceryShop_isGroceriesNotShopping() {
        assertEquals(ExpenseCategory.GROCERIES, categoryOf("paid to Example Kirana Store"))
        assertEquals(ExpenseCategory.GROCERIES, categoryOf("debited at MORE SUPERMARKET"))
        assertEquals(ExpenseCategory.GROCERIES, categoryOf("debited to VPA jiomart@upi"))
        assertEquals(ExpenseCategory.GROCERIES, categoryOf("debited to BIGBASKET"))
    }

    @Test
    fun transportAndUtilityWords_areRead() {
        assertEquals(ExpenseCategory.TRANSPORTATION, categoryOf("debited to APSRTC bus ticket"))
        assertEquals(ExpenseCategory.TRANSPORTATION, categoryOf("debited to VPA rapido@upi"))
        assertEquals(ExpenseCategory.TRANSPORTATION, categoryOf("debited at INDIAN OIL petrol pump"))
        assertEquals(ExpenseCategory.UTILITIES_AND_BILLS, categoryOf("debited towards BESCOM electricity bill"))
        assertEquals(ExpenseCategory.UTILITIES_AND_BILLS, categoryOf("debited to Jio recharge"))
        assertEquals(ExpenseCategory.UTILITIES_AND_BILLS, categoryOf("debited for ACT FIBERNET broadband"))
    }

    @Test
    fun theLongerWordWins() {
        // "jiomart" is a grocery shop, not "jio" the phone bill.
        assertEquals(ExpenseCategory.GROCERIES, categoryOf("debited to JIOMART"))
        // "swiggy instamart" is a grocery delivery, not a restaurant.
        assertEquals(ExpenseCategory.GROCERIES, categoryOf("debited to SWIGGY INSTAMART"))
    }

    @Test
    fun wordsThatMeanNothing_doNotFire() {
        assertNull(categoryOf("Rs.250.00 debited to VPA autopay@upi"))
        assertNull(categoryOf("paid from your parent account"))
        assertNull(categoryOf("annual service fee charged"))
        assertNull(categoryOf("debited to VPA friend@upi"))
        assertNull(categoryOf("transferred to A/c XX8812 via IMPS"))
        assertNull(categoryOf("debited to INDIAN BANK savings account"))
        assertNull(categoryOf("a busy day at the branch"))
        assertNull(categoryOf(""))
        assertNull(categoryOf(null))
    }
}
