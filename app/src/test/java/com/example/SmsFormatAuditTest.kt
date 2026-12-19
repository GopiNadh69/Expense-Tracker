package com.example

import com.example.ml.BankSmsParser
import com.example.ml.NaiveBayesClassifier
import org.junit.Test

/**
 * Temporary diagnostic: runs real Indian bank and UPI message formats through the actual parser
 * and reports what it extracts, so the table can be read out of the CI log.
 */
class SmsFormatAuditTest {

    private data class Case(
        val id: String,
        val bank: String,
        val sms: String,
        val expectedAmount: Double?,
        val expectedType: String,
        val expectedMerchant: String?
    )

    private val cases = listOf(
        Case("HDFC-D1", "HDFC debit UPI", "Rs.450.00 debited from HDFC Bank A/c XX4102 on 24-10-26 to VPA swiggy@ybl (UPI Ref 412345678901). Avl Bal Rs.42100.00", 450.00, "EXPENSE", "swiggy"),
        Case("HDFC-C1", "HDFC credit", "Money Transfer: Rs.2,000.00 credited to your HDFC Bank A/c XX4102 on 24-10-26 from VPA rahul@okhdfcbank. Avl Bal Rs.44100.00", 2000.00, "INCOME", "rahul"),
        Case("HDFC-D2", "HDFC card spend", "HDFC Bank: Rs.1,299.00 spent on your HDFC Bank Credit Card ending 4412 at AMAZON on 24-10-26. Avl lmt Rs.85,000.00", 1299.00, "EXPENSE", "AMAZON"),
        Case("SBI-D1", "SBI debit", "Dear Customer, your A/c No. XXXXXXXX8902 has been debited by Rs.1,850.00 on 24-10-26 to BIGBASKET. Ref No 987654321. Avl Bal Rs.28,400.00", 1850.00, "EXPENSE", "BIGBASKET"),
        Case("SBI-C1", "SBI credit NEFT", "Dear Customer, A/c XXXXXXXX8902 credited by Rs.5,000.00 on 24-10-26 (NEFT: INFOSYS LTD). Avl Bal Rs.33,400.00", 5000.00, "INCOME", "INFOSYS"),
        Case("ICICI-D1", "ICICI debit bill", "ICICI Bank: Your account XX1209 has been debited with INR 699.00 on 24-Oct-26 towards JIO FIBER. Info: BBPS.", 699.00, "EXPENSE", "JIO FIBER"),
        Case("ICICI-C1", "ICICI credit UPI", "ICICI Bank: Your account XX1209 has been credited with INR 2,500.00 on 24-Oct-26 by UPI: rahul@okaxis.", 2500.00, "INCOME", "rahul"),
        Case("AXIS-D1", "Axis card spend", "Axis Bank: Rs.1,500.00 spent on your Credit Card ending 3190 at INDIAN OIL on 24-10-26. Avl limit Rs.85,000.00", 1500.00, "EXPENSE", "INDIAN OIL"),
        Case("AXIS-C1", "Axis credit", "Axis Bank: Your A/c XX5521 is credited with Rs.3,200.00 on 24-10-26. Ref: AXISN1234.", 3200.00, "INCOME", null),
        Case("KOTAK-D1", "Kotak card spend", "Kotak Bank: Card ending 9021 spent INR 2,499.00 at AMAZON.IN on 25-Oct-26. Avl lmt Rs.85,000.", 2499.00, "EXPENSE", "AMAZON"),
        Case("KOTAK-C1", "Kotak credit", "Kotak: Your A/c XX3311 credited with INR 1,000.00 on 24-Oct-26 (UPI Ref 556677).", 1000.00, "INCOME", null),
        Case("IDFC-D1", "IDFC First debit", "IDFC FIRST Bank: Rs.350.00 debited from your A/c XX7861 on 24-10-26 to VPA zomato@ybl. UPI Ref 6677889900.", 350.00, "EXPENSE", "zomato"),
        Case("IDFC-C1", "IDFC First credit", "IDFC FIRST Bank: Rs.1,200.00 credited to your A/c XX7861 on 24-10-26 by UPI: anita@okhdfcbank.", 1200.00, "INCOME", "anita"),
        Case("PHONPE-D1", "PhonePe payment", "PhonePe: You have paid Rs.280.00 to STARBUCKS via UPI. Txn ID 1234567890.", 280.00, "EXPENSE", "STARBUCKS"),
        Case("PHONPE-D2", "PhonePe bank alert", "Rs.1,250.00 debited from your account XX5521 to VPA merchant@ybl on PhonePe. Ref 9988776655.", 1250.00, "EXPENSE", "merchant"),
        Case("GPAY-D1", "Google Pay payment", "You have paid Rs.150.00 to ramesh@okaxis using Google Pay from your A/c XX4102.", 150.00, "EXPENSE", "ramesh"),
        Case("GPAY-D2", "Google Pay merchant", "Your Google Pay payment of Rs.99.00 to NETFLIX is successful.", 99.00, "EXPENSE", "NETFLIX"),
        Case("PAYTM-D1", "Paytm wallet", "Paytm: Rs.499.00 paid to ZOMATO via UPI from your Paytm Wallet. Ref 1234.", 499.00, "EXPENSE", "ZOMATO"),
        Case("PAYTM-C1", "Paytm wallet credit", "Rs.2,000.00 received from RAHUL SHARMA in your Paytm Wallet.", 2000.00, "INCOME", "RAHUL"),
        Case("EDGE-BAL1", "Balance before amount", "HDFC Bank: Avl Bal Rs.42,100.00. Rs.450.00 debited from A/c XX4102 to SWIGGY on 24-10-26.", 450.00, "EXPENSE", "SWIGGY"),
        Case("EDGE-LAKH", "Lakh grouping", "Rs.1,23,456.78 debited from your A/c XX4102 on 24-10-26 to VPA builder@ybl. Avl Bal Rs.1,00,000.00", 123456.78, "EXPENSE", "builder"),
        Case("EDGE-NOSYM", "No currency symbol", "Your A/c XX4102 debited by 500.00 on 24-10-26 to SWIGGY. Avl Bal 42,100.00", 500.00, "EXPENSE", "SWIGGY"),
        Case("EDGE-OTP", "OTP message", "123456 is your OTP for HDFC Bank Net Banking. Do not share it with anyone. Valid for 10 mins.", null, "EXPENSE", null),
        Case("EDGE-PROMO", "Promo with cashback", "Get 10% cashback on HDFC Bank Credit Card spends. T&C apply.", null, "EXPENSE", null),
        Case("EDGE-REFUND", "Refund credit", "Your A/c XX4102 has been credited with Rs.450.00 on 24-10-26 towards refund from SWIGGY. Avl Bal Rs.42,550.00", 450.00, "INCOME", "SWIGGY")
    )

    @Test
    fun printParseTable() {
        val parser = BankSmsParser(NaiveBayesClassifier())
        val report = StringBuilder()
        report.appendLine()
        report.appendLine("SMS_PARSE_AUDIT_BEGIN")
        cases.forEach { case ->
            val parsed = parser.parse(case.sms)
            val amountOk = case.expectedAmount != null && parsed.amount != null &&
                Math.abs(parsed.amount - case.expectedAmount) < 0.01
            val typeOk = parsed.type == case.expectedType
            val merchantOk = case.expectedMerchant == null ||
                parsed.merchant?.contains(case.expectedMerchant, ignoreCase = true) == true
            report.appendLine(
                "CASE " + case.id + " | " + case.bank +
                    " | expAmt=" + case.expectedAmount + " gotAmt=" + parsed.amount + " amountOK=" + amountOk +
                    " | expType=" + case.expectedType + " gotType=" + parsed.type + " typeOK=" + typeOk +
                    " | expMerchant=" + case.expectedMerchant + " gotMerchant=" + parsed.merchant + " merchantOK=" + merchantOk +
                    " | category=" + parsed.predictedCategory.displayName +
                    " | sms=" + case.sms
            )
        }
        report.appendLine("SMS_PARSE_AUDIT_END")
        throw AssertionError(report.toString())
    }
}
