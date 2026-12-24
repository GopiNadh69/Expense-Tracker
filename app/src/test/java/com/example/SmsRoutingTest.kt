package com.example

import com.example.data.BankAccount
import com.example.data.SmsRouting
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What the diagnostics view prints for each place a message can end up.
 *
 * The accounts below are invented. The point of these tests is that nothing is left to a guess:
 * every code the receiver can write has words of its own.
 */
class SmsRoutingTest {

    private val kotak = BankAccount(id = "a", label = "Kotak ••0001", lastFour = "0001")

    @Test
    fun anAppliedMessageNamesTheAccountItMoved() {
        assertEquals("Kotak ••0001", SmsRouting.label(SmsRouting.account("a"), listOf(kotak)))
    }

    @Test
    fun anAccountThatHasBeenRemovedIsSaidRatherThanShownAsAnId() {
        assertEquals(
            "an account that has been removed",
            SmsRouting.label(SmsRouting.account("gone"), listOf(kotak))
        )
    }

    @Test
    fun everyReasonAMessageWasNotUsedHasItsOwnWords() {
        val accounts = listOf(kotak)
        assertEquals("Waiting to be assigned", SmsRouting.label(SmsRouting.WAITING, accounts))
        assertEquals("Not a bank message", SmsRouting.label(SmsRouting.NOT_BANK, accounts))
        assertEquals("Dropped: no amount in the message", SmsRouting.label(SmsRouting.NO_AMOUNT, accounts))
        assertEquals("Dropped: the sender is not a bank", SmsRouting.label(SmsRouting.UNKNOWN_SENDER, accounts))
        assertEquals("Dropped: already recorded once", SmsRouting.label(SmsRouting.DUPLICATE, accounts))
        assertEquals(
            "Dropped: the ledger row could not be written",
            SmsRouting.label(SmsRouting.LEDGER_FAILED, accounts)
        )
        assertEquals("Recorded before this view existed", SmsRouting.label(SmsRouting.NOT_KEPT, accounts))
    }
}
