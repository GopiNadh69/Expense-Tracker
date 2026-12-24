package com.example

import com.example.ml.SmsBalanceParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Reading the balance out of a bank message. Which account it belongs to, and which figure the
 * dashboard shows, is covered by AccountsTest.
 *
 * Every message below is invented for the test. No real bank message, account fragment or balance
 * appears here.
 */
class BalanceTest {

    // ---- Reading the balance out of a message -------------------------------------------------

    @Test
    fun aBalanceAfterTheAmountIsRead() {
        assertEquals(
            42100.00,
            SmsBalanceParser.read(
                "Rs.450.00 debited from A/c XX0000 to VPA sample@ybl on 05-01-26. Avl Bal Rs.42,100.00"
            )!!,
            0.01
        )
    }

    @Test
    fun theSpelledOutFormsAreRead() {
        assertEquals(
            28400.00,
            SmsBalanceParser.read(
                "Dear Customer, your A/c XX0000 is debited by Rs.1,850.00 on 05-01-26. Available Balance: INR 28,400.00"
            )!!,
            0.01
        )
        assertEquals(
            12345.67,
            SmsBalanceParser.read(
                "Sample Bank: A/c XX0000 debited INR 699.00 towards SAMPLE BILL. Bal: ₹12,345.67"
            )!!,
            0.01
        )
        assertEquals(
            5000.00,
            SmsBalanceParser.read(
                "An amount of Rs.7/- is credited in your A/c XXXX0000 on 05-01-2026. At present A/c Balance is Rs.5,000.00 -SAMPLEBANK"
            )!!,
            0.01
        )
    }

    @Test
    fun aSpendingLimitIsNotABalance() {
        assertNull(
            SmsBalanceParser.read(
                "Your card ending 0000 was charged Rs.649.00 at SAMPLE STORE. Avl lmt ₹85,000.00"
            )
        )
    }

    @Test
    fun aMessageWithNoBalanceSaysSo() {
        assertNull(SmsBalanceParser.read("Rs.280.00 paid to sample@ybl via UPI. Ref no 000000000009."))
        assertNull(SmsBalanceParser.read("Salary of Rs.65,000.00 credited to your A/c **0000."))
    }

    @Test
    fun aStatedZeroIsARealFigure() {
        assertEquals(0.0, SmsBalanceParser.read("Your account balance is Rs.0.00 after the transfer.")!!, 0.01)
    }
}
