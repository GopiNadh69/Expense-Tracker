package com.example.ml

import android.content.Context
import com.example.model.ExpenseCategory
import org.json.JSONObject
import java.io.File
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

data class TokenEvidence(
    val token: String,
    val probabilityInCategory: Double,
    val countInCategory: Int,
    val isTopFeature: Boolean = false
)

/**
 * The floor and cap the UI applies when it prints a confidence as a percentage. It lives here so
 * the model can return the probability it actually computed, while the screen still shows a
 * number that is not alarming to read.
 */
fun displayConfidence(probability: Double): Double = (probability * 100.0).coerceIn(45.0, 99.5) / 100.0

data class ClassificationExplanation(
    val predictedCategory: ExpenseCategory,
    val confidence: Double,
    val categoryProbabilities: Map<ExpenseCategory, Double>,
    val topTokens: List<TokenEvidence>,
    val priorProbability: Double,
    val rawLogScore: Double,
    val recognizedTokens: List<String>
)

/**
 * Multinomial Naive Bayes classifier for bank SMS.
 *
 * The seeded training data below is always the starting point. Counts learned from user
 * corrections are kept separately and mirrored to [stateFile] as JSON, so a correction made in
 * the app survives a restart. Pass null (the default) for a throwaway in-memory classifier, which
 * is what the tests use.
 */
class NaiveBayesClassifier(private val stateFile: File? = null) {

    private val stopWords = setOf(
        "a", "an", "the", "and", "or", "of", "to", "in", "for", "on", "with", "at",
        "by", "from", "is", "was", "are", "were", "been", "has", "have", "had", "do",
        "did", "your", "my", "our", "their", "this", "that", "it", "its", "acct",
        "account", "card", "ending", "ref", "no", "id", "txn", "txnid", "transaction",
        "dated", "via", "using", "balance", "avail", "available", "info", "dear",
        "customer", "bank", "alert", "notification", "otp", "thank", "you",
        // Receipt and payment boilerplate. A receipt prints these words on every purchase, so
        // they say nothing about what was bought. "payment" used to hand a grocery receipt to
        // Salary & Income on its own, because the income seeds carried "payment received".
        "payment", "method", "invoice", "receipt", "total", "subtotal", "tax", "gst",
        "sales", "date", "upi", "visa", "mastercard", "rupay"
    )

    private val categoryDocCounts = mutableMapOf<ExpenseCategory, Int>()
    private val wordCounts = mutableMapOf<ExpenseCategory, MutableMap<String, Int>>()
    private val totalWordsPerCategory = mutableMapOf<ExpenseCategory, Int>()
    private val vocabulary = mutableSetOf<String>()

    // Only what was learned from user corrections, which is what gets written to disk.
    private val learnedDocCounts = mutableMapOf<ExpenseCategory, Int>()
    private val learnedWordCounts = mutableMapOf<ExpenseCategory, MutableMap<String, Int>>()
    private val learnedTotalWords = mutableMapOf<ExpenseCategory, Int>()

    init {
        seedTrainingData()
        loadLearnedState()
    }

    private fun seedTrainingData() {
        ExpenseCategory.entries.forEach { category ->
            categoryDocCounts[category] = 1
            wordCounts[category] = mutableMapOf()
            totalWordsPerCategory[category] = 0

            category.defaultKeywords.forEach { kw ->
                trainSample(kw, category, repeat = 8)
            }
        }

        trainSample("Your card ending 4012 was charged ₹145.50 at STARBUCKS COFFEE on 12-Oct", ExpenseCategory.FOOD_AND_DINING)
        trainSample("Debited USD 32.80 for McDonald's drive thru burger fries", ExpenseCategory.FOOD_AND_DINING)
        trainSample("Paid ₹450 to SWIGGY for dinner delivery via UPI", ExpenseCategory.FOOD_AND_DINING)
        trainSample("Zomato order confirmed ₹620 debited from A/c XX8921", ExpenseCategory.FOOD_AND_DINING)
        trainSample("Doordash delivery charge $28.90 at Chipotle Mexican Grill", ExpenseCategory.FOOD_AND_DINING)
        trainSample("UberEats meal payment $19.45 confirmed", ExpenseCategory.FOOD_AND_DINING)
        trainSample("Dunkin Donuts purchase $8.50 paid with debit card", ExpenseCategory.FOOD_AND_DINING)
        trainSample("Subway restaurant meal sandwich $11.20", ExpenseCategory.FOOD_AND_DINING)
        trainSample("Domino's pizza online order paid ₹540.00", ExpenseCategory.FOOD_AND_DINING)

        trainSample("TRADER JOES store #412 purchase of $64.30 debited", ExpenseCategory.GROCERIES)
        trainSample("WALMART SUPERCENTER grocery purchase USD 88.50 on card", ExpenseCategory.GROCERIES)
        trainSample("WHOLE FOODS market organic produce and groceries $92.15", ExpenseCategory.GROCERIES)
        trainSample("KROGER grocery store order paid USD 54.00", ExpenseCategory.GROCERIES)
        trainSample("Costco wholesale warehouse bulk food and dairy $185.00", ExpenseCategory.GROCERIES)
        trainSample("Instacart grocery delivery order $48.20", ExpenseCategory.GROCERIES)
        trainSample("Blinkit 10 min grocery delivery ₹340 paid", ExpenseCategory.GROCERIES)
        trainSample("BigBasket supermarket provisions ₹1,450 debited", ExpenseCategory.GROCERIES)
        trainSample("Aldi market checkout fruits milk bread eggs $31.25", ExpenseCategory.GROCERIES)

        trainSample("AMAZON.COM debit $49.99 for electronic accessories order", ExpenseCategory.SHOPPING)
        trainSample("AMZN Mktp order payment confirmed USD 27.50", ExpenseCategory.SHOPPING)
        trainSample("NIKE online retail store sneakers purchase $120.00", ExpenseCategory.SHOPPING)
        trainSample("Apple Store retail purchase of accessories $79.00", ExpenseCategory.SHOPPING)
        trainSample("Zara clothing fashion apparel shopping $85.40", ExpenseCategory.SHOPPING)
        trainSample("Flipkart shopping order ₹2,199 debited", ExpenseCategory.SHOPPING)
        trainSample("Myntra fashion clothing apparel ₹1,499 paid", ExpenseCategory.SHOPPING)
        trainSample("Best Buy tech electronics headphones purchase $149.99", ExpenseCategory.SHOPPING)

        trainSample("Uber trip ride fare ₹350.00 debited to card ending 1102", ExpenseCategory.TRANSPORTATION)
        trainSample("Ola cab auto ride fare ₹180 payment successful", ExpenseCategory.TRANSPORTATION)
        trainSample("SHELL OIL gas station fuel petrol debit ₹2,450.00", ExpenseCategory.TRANSPORTATION)
        trainSample("Indian Oil petrol diesel refuel ₹2,500", ExpenseCategory.TRANSPORTATION)
        trainSample("Chevron fuel station diesel refuel $52.30", ExpenseCategory.TRANSPORTATION)
        trainSample("ExxonMobil gasoline pump auto fuel $38.90", ExpenseCategory.TRANSPORTATION)
        trainSample("IRCTC train railway ticket booking ₹850.00", ExpenseCategory.TRANSPORTATION)
        trainSample("Delta Airlines flight ticket booking $340.00", ExpenseCategory.TRANSPORTATION)
        trainSample("Fastag toll plaza deduction ₹85 debited", ExpenseCategory.TRANSPORTATION)

        trainSample("CONEDISON electricity electric utility bill autopay $115.40", ExpenseCategory.UTILITIES_AND_BILLS)
        trainSample("AT&T mobility wireless mobile phone bill paid $75.00", ExpenseCategory.UTILITIES_AND_BILLS)
        trainSample("Verizon wireless broadband internet bill payment $80.00", ExpenseCategory.UTILITIES_AND_BILLS)
        trainSample("City Water Department municipal utility bill $45.60", ExpenseCategory.UTILITIES_AND_BILLS)
        trainSample("Jio fiber broadband wifi monthly recharge ₹699", ExpenseCategory.UTILITIES_AND_BILLS)
        trainSample("Airtel prepaid mobile recharge ₹299 paid", ExpenseCategory.UTILITIES_AND_BILLS)
        trainSample("Bescom electricity power electric bill ₹1,200", ExpenseCategory.UTILITIES_AND_BILLS)

        trainSample("NETFLIX.COM monthly subscription streaming fee ₹649.00", ExpenseCategory.ENTERTAINMENT)
        trainSample("SPOTIFY music premium subscription ₹119.00", ExpenseCategory.ENTERTAINMENT)
        trainSample("BookMyShow cinema movie tickets PVR Inox ₹750.00", ExpenseCategory.ENTERTAINMENT)
        trainSample("PlayStation Network game digital purchase ₹3,999.00", ExpenseCategory.ENTERTAINMENT)
        trainSample("Steam video games digital download $24.99", ExpenseCategory.ENTERTAINMENT)

        trainSample("CVS PHARMACY prescription medication and vitamins $28.40", ExpenseCategory.HEALTH_AND_FITNESS)
        trainSample("Walgreens drug store health medicines $18.90", ExpenseCategory.HEALTH_AND_FITNESS)
        trainSample("Planet Fitness monthly gym club membership $25.00", ExpenseCategory.HEALTH_AND_FITNESS)
        trainSample("Apollo pharmacy medical diagnostics medicines ₹650", ExpenseCategory.HEALTH_AND_FITNESS)
        trainSample("Tata 1mg healthcare medicines doctor consultation ₹450", ExpenseCategory.HEALTH_AND_FITNESS)

        trainSample("Apartment monthly rent transfer to landlord ₹25,000.00", ExpenseCategory.HOUSING_AND_RENT)
        trainSample("Home mortgage loan EMI payment auto debit ₹35,000.00", ExpenseCategory.HOUSING_AND_RENT)
        trainSample("Residential society maintenance fee payment ₹3,500.00", ExpenseCategory.HOUSING_AND_RENT)

        trainSample("Salary credited to your account ₹65,000.00 from Payroll", ExpenseCategory.INCOME)
        trainSample("Direct deposit ACH employer salary payment received ₹50,000.00", ExpenseCategory.INCOME)
        trainSample("Dividend interest credit deposited ₹1,250", ExpenseCategory.INCOME)
        trainSample("Refund credited back to card ending 4012 ₹450.00", ExpenseCategory.INCOME)
    }

    private fun trainSample(
        text: String,
        category: ExpenseCategory,
        repeat: Int = 1,
        record: Boolean = false
    ) {
        val tokens = tokenize(text)
        repeat(repeat) {
            categoryDocCounts[category] = (categoryDocCounts[category] ?: 0) + 1
            if (record) {
                learnedDocCounts[category] = (learnedDocCounts[category] ?: 0) + 1
            }
            val catWordMap = wordCounts.getOrPut(category) { mutableMapOf() }
            val learnedWordMap = if (record) learnedWordCounts.getOrPut(category) { mutableMapOf() } else null
            for (token in tokens) {
                catWordMap[token] = (catWordMap[token] ?: 0) + 1
                totalWordsPerCategory[category] = (totalWordsPerCategory[category] ?: 0) + 1
                vocabulary.add(token)
                if (learnedWordMap != null) {
                    learnedWordMap[token] = (learnedWordMap[token] ?: 0) + 1
                    learnedTotalWords[category] = (learnedTotalWords[category] ?: 0) + 1
                }
            }
        }
    }

    fun train(text: String, category: ExpenseCategory) {
        trainSample(text, category, repeat = 3, record = true)
        saveLearnedState()
    }

    /**
     * Replays the corrections saved on a previous run on top of the seeded training data.
     * A missing or unreadable file leaves the classifier exactly as seeded.
     */
    private fun loadLearnedState() {
        val file = stateFile ?: return
        if (!file.exists()) return
        try {
            val root = JSONObject(file.readText())
            val docCounts = root.optJSONObject(KEY_DOC_COUNTS) ?: return
            val totalWords = root.optJSONObject(KEY_TOTAL_WORDS)
            val wordCountsJson = root.optJSONObject(KEY_WORD_COUNTS)

            for (category in ExpenseCategory.entries) {
                val learnedDocs = docCounts.optInt(category.name, 0)
                if (learnedDocs > 0) {
                    learnedDocCounts[category] = learnedDocs
                    categoryDocCounts[category] = (categoryDocCounts[category] ?: 0) + learnedDocs
                }

                val learnedWords = totalWords?.optInt(category.name, 0) ?: 0
                if (learnedWords > 0) {
                    learnedTotalWords[category] = learnedWords
                    totalWordsPerCategory[category] = (totalWordsPerCategory[category] ?: 0) + learnedWords
                }

                val categoryWords = wordCountsJson?.optJSONObject(category.name)
                if (categoryWords != null) {
                    val catWordMap = wordCounts.getOrPut(category) { mutableMapOf() }
                    val learnedWordMap = learnedWordCounts.getOrPut(category) { mutableMapOf() }
                    val tokens = categoryWords.keys()
                    while (tokens.hasNext()) {
                        val token = tokens.next()
                        val count = categoryWords.optInt(token, 0)
                        if (count > 0) {
                            learnedWordMap[token] = count
                            catWordMap[token] = (catWordMap[token] ?: 0) + count
                            vocabulary.add(token)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // A corrupt state file simply falls back to the seeded training data.
        }
    }

    private fun saveLearnedState() {
        val file = stateFile ?: return
        try {
            val docCounts = JSONObject()
            learnedDocCounts.forEach { (category, count) -> docCounts.put(category.name, count) }

            val totalWords = JSONObject()
            learnedTotalWords.forEach { (category, count) -> totalWords.put(category.name, count) }

            val wordCountsJson = JSONObject()
            learnedWordCounts.forEach { (category, counts) ->
                val categoryWords = JSONObject()
                counts.forEach { (token, count) -> categoryWords.put(token, count) }
                wordCountsJson.put(category.name, categoryWords)
            }

            val root = JSONObject()
            root.put(KEY_DOC_COUNTS, docCounts)
            root.put(KEY_TOTAL_WORDS, totalWords)
            root.put(KEY_WORD_COUNTS, wordCountsJson)

            file.parentFile?.mkdirs()
            file.writeText(root.toString())
        } catch (_: Exception) {
            // Saving is best effort: the in-memory model keeps working if the write fails.
        }
    }

    fun tokenize(text: String): List<String> {
        // "Credit card" and "debit card" name a payment instrument, not a movement of money. The
        // word "credit" in them was handing a card spend at a restaurant to Salary & Income, so
        // the pair is dropped before the words are counted - the same two phrases the direction
        // step in [BankSmsParser] ignores for the same reason.
        val clean = text.lowercase()
            .replace("credit card", "  ")
            .replace("debit card", "  ")
            .replace(Regex("[^a-z0-9\\s]"), " ")
        return clean.split(Regex("\\s+"))
            .filter { it.length >= 2 }
            .filter { it !in stopWords }
            // Amounts and dates are noise: "00" and "2026" appear on every receipt and in every
            // SMS whatever the category, and they used to outweigh the words that do carry signal.
            .filter { !it.matches(Regex("^\\d+$")) }
    }

    fun classify(text: String): ClassificationExplanation {
        val tokens = tokenize(text)
        val totalDocs = categoryDocCounts.values.sum().toDouble()
        val vocabSize = max(vocabulary.size, 1).toDouble()

        val logScores = mutableMapOf<ExpenseCategory, Double>()
        val candidateCategories = ExpenseCategory.entries.toList()

        for (category in candidateCategories) {
            val docCount = categoryDocCounts[category] ?: 1
            val prior = docCount.toDouble() / max(totalDocs, 1.0)
            var logProb = ln(prior)

            val catWords = wordCounts[category] ?: emptyMap()
            val totalCatWords = (totalWordsPerCategory[category] ?: 0).toDouble()

            for (token in tokens) {
                val tokenCount = (catWords[token] ?: 0).toDouble()
                val smoothedLikelihood = (tokenCount + 1.0) / (totalCatWords + vocabSize)
                logProb += ln(smoothedLikelihood)
            }

            logScores[category] = logProb
        }

        val maxLog = logScores.values.maxOrNull() ?: 0.0
        val expScores = logScores.mapValues { exp(it.value - maxLog) }
        val sumExp = expScores.values.sum()
        val normalizedProbabilities = expScores.mapValues { it.value / sumExp }

        val bestEntry = normalizedProbabilities.entries.maxByOrNull { it.value }
        val bestCategory = bestEntry?.key ?: ExpenseCategory.MISCELLANEOUS
        val bestConfidence = bestEntry?.value ?: 0.5

        val catWords = wordCounts[bestCategory] ?: emptyMap()
        val totalCatWords = (totalWordsPerCategory[bestCategory] ?: 0).toDouble()

        val topTokens = tokens.distinct().map { token ->
            val count = catWords[token] ?: 0
            val prob = (count + 1.0) / (totalCatWords + vocabSize)
            TokenEvidence(
                token = token,
                probabilityInCategory = prob,
                countInCategory = count,
                isTopFeature = count > 0
            )
        }.sortedByDescending { it.probabilityInCategory }

        val prior = (categoryDocCounts[bestCategory] ?: 1).toDouble() / max(totalDocs, 1.0)

        return ClassificationExplanation(
            predictedCategory = bestCategory,
            confidence = bestConfidence,
            categoryProbabilities = normalizedProbabilities,
            topTokens = topTokens.take(5),
            priorProbability = prior,
            rawLogScore = logScores[bestCategory] ?: 0.0,
            recognizedTokens = tokens
        )
    }

    companion object {
        private const val STATE_FILE_NAME = "naive_bayes_state.json"
        private const val KEY_DOC_COUNTS = "docCounts"
        private const val KEY_TOTAL_WORDS = "totalWords"
        private const val KEY_WORD_COUNTS = "wordCounts"

        @Volatile
        private var INSTANCE: NaiveBayesClassifier? = null

        /**
         * The one classifier shared by the SMS receiver and the UI, so a category correction made
         * in the app also applies to automatic detection. Learned counts live in
         * filesDir/naive_bayes_state.json and are replayed on the next launch.
         */
        fun getInstance(context: Context): NaiveBayesClassifier {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: NaiveBayesClassifier(
                    File(context.applicationContext.filesDir, STATE_FILE_NAME)
                ).also { INSTANCE = it }
            }
        }
    }
}
