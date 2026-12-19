package com.example.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.net.Uri
import com.example.model.ExpenseCategory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.regex.Pattern
import kotlin.coroutines.resume

data class ReceiptLineItem(
    val name: String,
    val price: Double
)

data class ParsedReceipt(
    val merchant: String,
    val totalAmount: Double,
    val date: Date,
    val taxAmount: Double? = null,
    val lineItems: List<ReceiptLineItem> = emptyList(),
    val rawOcrText: String,
    val predictedCategory: ExpenseCategory,
    val confidence: Double,
    val paymentMethod: String = "Card"
)

data class SampleReceiptPreset(
    val id: String,
    val title: String,
    val storeName: String,
    val category: ExpenseCategory,
    val amount: Double,
    val dateStr: String,
    val items: List<ReceiptLineItem>,
    val rawText: String
)

class ReceiptOcrParser(private val classifier: NaiveBayesClassifier) {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val amountRegex = Pattern.compile("""(?:USD|\$|EUR|GBP|Rs\.?|INR|₹)?\s*([0-9]{1,3}(?:,[0-9]{3})*(?:\.[0-9]{1,2})|[0-9]+\.[0-9]{2})""")
    private val dateRegexes = listOf(
        Pattern.compile("""\b(\d{1,2}[/-]\d{1,2}[/-]\d{2,4})\b"""),
        Pattern.compile("""\b(\d{4}[/-]\d{1,2}[/-]\d{1,2})\b"""),
        Pattern.compile("""\b((?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\s+\d{1,2},?\s+\d{4})\b""", Pattern.CASE_INSENSITIVE)
    )

    /**
     * Runs ML Kit OCR on a Bitmap image and extracts structured receipt data.
     */
    suspend fun parseBitmap(bitmap: Bitmap): ParsedReceipt? {
        return try {
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            suspendCancellableCoroutine { continuation ->
                recognizer.process(inputImage)
                    .addOnSuccessListener { visionText ->
                        val result = parseExtractedText(visionText.text)
                        if (continuation.isActive) continuation.resume(result)
                    }
                    .addOnFailureListener {
                        // A failed scan returns nothing. Inventing a sample receipt here made a
                        // failed scan look like a real purchase the user could save.
                        if (continuation.isActive) continuation.resume(null)
                    }
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Runs ML Kit OCR on a file Uri and extracts structured receipt data.
     */
    suspend fun parseImageUri(context: Context, uri: Uri): ParsedReceipt? {
        return try {
            // Decoding the picked image is I/O and must not run on the calling thread.
            val inputImage = withContext(Dispatchers.IO) { InputImage.fromFilePath(context, uri) }
            suspendCancellableCoroutine { continuation ->
                recognizer.process(inputImage)
                    .addOnSuccessListener { visionText ->
                        val result = parseExtractedText(visionText.text)
                        if (continuation.isActive) continuation.resume(result)
                    }
                    .addOnFailureListener {
                        if (continuation.isActive) continuation.resume(null)
                    }
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Parses raw OCR string output into structured fields.
     */
    fun parseExtractedText(rawText: String): ParsedReceipt {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }

        // 1. Merchant Detection: First 3 non-generic lines
        var merchant = "Store Purchase"
        val ignoredHeaders = setOf(
            "receipt", "welcome", "tax invoice", "store", "cash receipt", "sale receipt",
            "customer copy", "merchant copy", "original", "thank you", "order", "invoice"
        )
        for (line in lines.take(5)) {
            val lower = line.lowercase()
            if (line.length in 3..40 && ignoredHeaders.none { lower.contains(it) } && !line.matches(Regex("""^[\d\s\W]+$"""))) {
                merchant = line.replace(Regex("""[^a-zA-Z0-9\s&'\.]"""), "").trim()
                if (merchant.length >= 3) break
            }
        }

        // 2. Date Detection
        var parsedDate = Date()
        for (line in lines) {
            for (pattern in dateRegexes) {
                val m = pattern.matcher(line)
                if (m.find()) {
                    val dateStr = m.group(1)
                    val parsed = tryParseDate(dateStr)
                    if (parsed != null) {
                        parsedDate = parsed
                        break
                    }
                }
            }
        }

        // 3. Amount Detection: Look for lines with TOTAL, AMOUNT, DUE, BALANCE, SUBTOTAL
        var detectedTotal = 0.0
        var detectedTax: Double? = null
        val lineItems = mutableListOf<ReceiptLineItem>()

        val totalKeywords = listOf("grand total", "total due", "balance due", "amount due", "total", "balance", "net amount")
        val taxKeywords = listOf("tax", "vat", "gst", "sales tax")

        for (line in lines) {
            val lower = line.lowercase()

            // Check Tax
            if (taxKeywords.any { lower.contains(it) }) {
                val m = amountRegex.matcher(line)
                if (m.find()) {
                    val amt = m.group(1)?.replace(",", "")?.toDoubleOrNull()
                    if (amt != null && amt > 0 && amt < 500) {
                        detectedTax = amt
                    }
                }
            }

            // Check Total
            if (totalKeywords.any { lower.contains(it) }) {
                val m = amountRegex.matcher(line)
                while (m.find()) {
                    val amt = m.group(1)?.replace(",", "")?.toDoubleOrNull()
                    if (amt != null && amt > detectedTotal) {
                        detectedTotal = amt
                    }
                }
            }

            // Extract Line Item candidates: line has text followed by amount
            val lineItemMatcher = Pattern.compile("""^([A-Za-z0-9\s&'\.\-]{3,35})\s+[\$€£Rs\.]?\s*(\d+\.\d{2})$""").matcher(line)
            if (lineItemMatcher.find()) {
                val itemName = lineItemMatcher.group(1)?.trim() ?: ""
                val itemPrice = lineItemMatcher.group(2)?.toDoubleOrNull() ?: 0.0
                if (itemName.length >= 3 &&
                    !totalKeywords.any { itemName.lowercase().contains(it) } &&
                    !taxKeywords.any { itemName.lowercase().contains(it) }
                ) {
                    lineItems.add(ReceiptLineItem(itemName, itemPrice))
                }
            }
        }

        // If no explicit total found, fallback to max amount found in the entire receipt
        if (detectedTotal == 0.0) {
            val allAmounts = mutableListOf<Double>()
            for (line in lines) {
                val m = amountRegex.matcher(line)
                while (m.find()) {
                    m.group(1)?.replace(",", "")?.toDoubleOrNull()?.let { allAmounts.add(it) }
                }
            }
            detectedTotal = allAmounts.maxOrNull() ?: 0.0
        }

        // 4. Run Naive Bayes classifier on the merchant and text body
        val textForClassification = "$merchant ${lineItems.joinToString(" ") { it.name }} $rawText"
        val explanation = classifier.classify(textForClassification)

        return ParsedReceipt(
            merchant = merchant,
            totalAmount = detectedTotal,
            date = parsedDate,
            taxAmount = detectedTax,
            lineItems = lineItems,
            rawOcrText = rawText,
            predictedCategory = explanation.predictedCategory,
            confidence = explanation.confidence,
            paymentMethod = if (rawText.contains("visa", true) || rawText.contains("mastercard", true) || rawText.contains("amex", true) || rawText.contains("card", true)) "Credit Card" else "Card"
        )
    }

    private fun tryParseDate(str: String?): Date? {
        if (str == null) return null
        // dd/MM first: this app is built for India, where 05/12/2026 is 5 December, not 12 May.
        // Parsing is strict, so an impossible date such as 31/02/2026 yields no date at all
        // instead of silently rolling over into March.
        val formats = listOf("dd/MM/yyyy", "dd-MM-yyyy", "yyyy-MM-dd", "yyyy/MM/dd", "MMM dd, yyyy")
        for (fmt in formats) {
            try {
                val formatter = SimpleDateFormat(fmt, Locale.US).apply { isLenient = false }
                return formatter.parse(str)
            } catch (_: Exception) {
                // Not this format. Try the next one, and give up with no date if none fit.
            }
        }
        return null
    }

    /**
     * Generates a realistic receipt bitmap for sample testing.
     */
    fun createSampleReceiptBitmap(preset: SampleReceiptPreset): Bitmap {
        val width = 480
        val height = 640
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Light parchment background
        canvas.drawColor(AndroidColor.rgb(252, 252, 250))

        val paint = Paint().apply {
            color = AndroidColor.rgb(30, 41, 59)
            textSize = 22f
            isAntiAlias = true
        }

        val headerPaint = Paint().apply {
            color = AndroidColor.rgb(15, 23, 42)
            textSize = 28f
            isFakeBoldText = true
            isAntiAlias = true
        }

        val subtitlePaint = Paint().apply {
            color = AndroidColor.rgb(100, 116, 139)
            textSize = 18f
            isAntiAlias = true
        }

        var y = 50f
        // Store Title
        canvas.drawText(preset.storeName.uppercase(), 40f, y, headerPaint)
        y += 32f
        canvas.drawText("Tax Invoice & Sales Receipt", 40f, y, subtitlePaint)
        y += 26f
        canvas.drawText("Date: ${preset.dateStr}  #4012", 40f, y, subtitlePaint)
        y += 24f

        // Separator line
        paint.strokeWidth = 2f
        canvas.drawLine(40f, y, 440f, y, paint)
        y += 30f

        // Items
        for (item in preset.items) {
            canvas.drawText(item.name, 40f, y, paint)
            val priceStr = "₹${String.format(Locale.US, "%.2f", item.price)}"
            val priceWidth = paint.measureText(priceStr)
            canvas.drawText(priceStr, 440f - priceWidth, y, paint)
            y += 32f
        }

        y += 10f
        canvas.drawLine(40f, y, 440f, y, paint)
        y += 36f

        // Total
        headerPaint.textSize = 26f
        canvas.drawText("TOTAL", 40f, y, headerPaint)
        val totalStr = "₹${String.format(Locale.US, "%.2f", preset.amount)}"
        val totalWidth = headerPaint.measureText(totalStr)
        canvas.drawText(totalStr, 440f - totalWidth, y, headerPaint)
        y += 40f

        canvas.drawText("Payment Method: UPI / VISA **** 4892", 40f, y, subtitlePaint)
        y += 26f
        canvas.drawText("THANK YOU FOR SHOPPING!", 40f, y, subtitlePaint)

        return bitmap
    }

    companion object {
        val SAMPLE_PRESETS = listOf(
            SampleReceiptPreset(
                id = "big_basket",
                title = "BigBasket Supermarket",
                storeName = "BigBasket Fresh Mart",
                category = ExpenseCategory.GROCERIES,
                amount = 1485.00,
                dateStr = "10/24/2026",
                items = listOf(
                    ReceiptLineItem("Organic Apples 1kg", 180.00),
                    ReceiptLineItem("Fresh Milk 2L", 130.00),
                    ReceiptLineItem("Greek Yogurt 400g", 125.00),
                    ReceiptLineItem("Atta Flour 5kg", 260.00),
                    ReceiptLineItem("Farm Fresh Eggs 12pk", 110.00),
                    ReceiptLineItem("Basmati Rice 2kg", 280.00),
                    ReceiptLineItem("Sunflower Cooking Oil 1L", 400.00)
                ),
                rawText = """
                    BIGBASKET FRESH MART
                    Tax Invoice & Sales Receipt
                    Date: 10/24/2026  #4012
                    ---------------------------------
                    Organic Apples 1kg          ₹180.00
                    Fresh Milk 2L               ₹130.00
                    Greek Yogurt 400g           ₹125.00
                    Atta Flour 5kg              ₹260.00
                    Farm Fresh Eggs 12pk        ₹110.00
                    Basmati Rice 2kg            ₹280.00
                    Sunflower Cooking Oil 1L    ₹400.00
                    ---------------------------------
                    SUBTOTAL                   ₹1485.00
                    GST (0.00%)                   ₹0.00
                    TOTAL                      ₹1485.00
                    Payment Method: UPI / VISA **** 4892
                    THANK YOU FOR SHOPPING!
                """.trimIndent()
            ),
            SampleReceiptPreset(
                id = "starbucks",
                title = "Starbucks Cafe",
                storeName = "Starbucks Coffee",
                category = ExpenseCategory.FOOD_AND_DINING,
                amount = 690.00,
                dateStr = "10/25/2026",
                items = listOf(
                    ReceiptLineItem("Caffe Latte Tall", 295.00),
                    ReceiptLineItem("Iced Caramel Macchiato", 395.00)
                ),
                rawText = """
                    STARBUCKS COFFEE
                    Store #10428 - Indiranagar
                    Date: 10/25/2026 08:34 AM
                    ---------------------------------
                    Caffe Latte Tall            ₹295.00
                    Iced Caramel Macchiato      ₹395.00
                    ---------------------------------
                    TOTAL                       ₹690.00
                    Card: UPI / GPay
                    Order #883 - Thank You!
                """.trimIndent()
            ),
            SampleReceiptPreset(
                id = "reliance_digital",
                title = "Reliance Retail Store",
                storeName = "Reliance Digital #201",
                category = ExpenseCategory.SHOPPING,
                amount = 2499.00,
                dateStr = "10/23/2026",
                items = listOf(
                    ReceiptLineItem("Wireless Optical Mouse", 799.00),
                    ReceiptLineItem("USB-C Fast Charging Cable", 499.00),
                    ReceiptLineItem("Laptop Stand Aluminum", 1201.00)
                ),
                rawText = """
                    RELIANCE DIGITAL #201
                    Customer Receipt
                    Date: 10/23/2026
                    ---------------------------------
                    Wireless Optical Mouse       ₹799.00
                    USB-C Fast Charging Cable    ₹499.00
                    Laptop Stand Aluminum       ₹1201.00
                    ---------------------------------
                    TOTAL                       ₹2499.00
                    HDFC CREDIT: ************9012
                    APPROVED - AUTH #042911
                """.trimIndent()
            ),
            SampleReceiptPreset(
                id = "indian_oil",
                title = "Indian Oil Petrol Station",
                storeName = "Indian Oil Auto Fuel",
                category = ExpenseCategory.TRANSPORTATION,
                amount = 2500.00,
                dateStr = "10/22/2026",
                items = listOf(
                    ReceiptLineItem("XP95 Petrol 24.3 Litres", 2400.00),
                    ReceiptLineItem("Windshield Washer Fluid", 100.00)
                ),
                rawText = """
                    INDIAN OIL AUTO FUEL
                    Pump #04 Fuel Station
                    Date: 10/22/2026 05:12 PM
                    ---------------------------------
                    XP95 Petrol 24.3 Litres     ₹2400.00
                    Windshield Washer Fluid      ₹100.00
                    ---------------------------------
                    TOTAL                       ₹2500.00
                    Debit Card Purchase - PIN Verified
                    Drive Safe - Have a Good Day!
                """.trimIndent()
            )
        )
    }
}
