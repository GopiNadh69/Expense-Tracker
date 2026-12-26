package com.example.ml

import com.example.data.MerchantCategoryMemory
import com.example.model.ExpenseCategory

/**
 * Where the category on a message came from, so a screen can say it instead of showing a number
 * that only makes sense for one of the three.
 */
enum class CategorySource {
    /** The Naive Bayes answer, with the confidence that belongs to it. */
    MODEL,

    /** A word in [CategoryVocabulary] named the shop or the bill. */
    MERCHANT_WORDS,

    /** The merchant is one the user has already put in a category himself. */
    YOUR_CORRECTION
}

/**
 * Words that name what was bought, in the forms Indian bank messages and UPI payees actually write
 * them.
 *
 * The model reads whole words, so it cannot see "bakery" inside a UPI handle like
 * "examplebakery@upi", and a message that carries only a handle and the word "VPA" came out as
 * Miscellaneous. A word in this list is stronger evidence than the model's guess, so it decides the
 * category on its own.
 *
 * Two matching rules, both deliberate:
 *  - A word of five letters or more also matches at the start or the end of a longer word, which is
 *    how a glued payee name is read: "examplebakery" ends with "bakery", "swiggyorders" starts
 *    with "swiggy". Shorter words match the whole word only, so "rent" does not fire on "parent"
 *    and "bus" does not fire on "busy".
 *  - A phrase has to appear as whole words next to each other ("indian oil", "act fibernet"), which
 *    keeps "indian" from matching every message that names a bank.
 *
 * The list holds only words that mean one thing. "Bill", "power", "gas", "service", "charge" and
 * "transfer" are left out on purpose: they appear in messages of every category and would take
 * over from the model rather than help it. Longest word first, so "jiomart" is groceries and not
 * "jio", and "more supermarket" is groceries and not "market".
 */
object CategoryVocabulary {

    data class Match(val category: ExpenseCategory, val word: String)

    private val WORDS: List<Pair<String, ExpenseCategory>> = listOf(
        // Food and dining.
        "bakery" to ExpenseCategory.FOOD_AND_DINING,
        "bakeries" to ExpenseCategory.FOOD_AND_DINING,
        "bakers" to ExpenseCategory.FOOD_AND_DINING,
        "cake" to ExpenseCategory.FOOD_AND_DINING,
        "cakes" to ExpenseCategory.FOOD_AND_DINING,
        "sweet" to ExpenseCategory.FOOD_AND_DINING,
        "sweets" to ExpenseCategory.FOOD_AND_DINING,
        "mithai" to ExpenseCategory.FOOD_AND_DINING,
        "namkeen" to ExpenseCategory.FOOD_AND_DINING,
        "restaurant" to ExpenseCategory.FOOD_AND_DINING,
        "restaurants" to ExpenseCategory.FOOD_AND_DINING,
        "cafe" to ExpenseCategory.FOOD_AND_DINING,
        "coffee" to ExpenseCategory.FOOD_AND_DINING,
        "tea" to ExpenseCategory.FOOD_AND_DINING,
        "tea stall" to ExpenseCategory.FOOD_AND_DINING,
        "tiffin" to ExpenseCategory.FOOD_AND_DINING,
        "tiffins" to ExpenseCategory.FOOD_AND_DINING,
        "meals" to ExpenseCategory.FOOD_AND_DINING,
        "canteen" to ExpenseCategory.FOOD_AND_DINING,
        "caterers" to ExpenseCategory.FOOD_AND_DINING,
        "catering" to ExpenseCategory.FOOD_AND_DINING,
        "dhaba" to ExpenseCategory.FOOD_AND_DINING,
        "biryani" to ExpenseCategory.FOOD_AND_DINING,
        "juice" to ExpenseCategory.FOOD_AND_DINING,
        "ice cream" to ExpenseCategory.FOOD_AND_DINING,
        "icecream" to ExpenseCategory.FOOD_AND_DINING,
        "chaat" to ExpenseCategory.FOOD_AND_DINING,
        "pizza" to ExpenseCategory.FOOD_AND_DINING,
        "pizza hut" to ExpenseCategory.FOOD_AND_DINING,
        "pizzahut" to ExpenseCategory.FOOD_AND_DINING,
        "burger" to ExpenseCategory.FOOD_AND_DINING,
        "burger king" to ExpenseCategory.FOOD_AND_DINING,
        "burgerking" to ExpenseCategory.FOOD_AND_DINING,
        "dominos" to ExpenseCategory.FOOD_AND_DINING,
        "kfc" to ExpenseCategory.FOOD_AND_DINING,
        "mcdonalds" to ExpenseCategory.FOOD_AND_DINING,
        "dunkin" to ExpenseCategory.FOOD_AND_DINING,
        "swiggy" to ExpenseCategory.FOOD_AND_DINING,
        "zomato" to ExpenseCategory.FOOD_AND_DINING,
        "eatsure" to ExpenseCategory.FOOD_AND_DINING,
        "eatfit" to ExpenseCategory.FOOD_AND_DINING,
        "box8" to ExpenseCategory.FOOD_AND_DINING,
        "faasos" to ExpenseCategory.FOOD_AND_DINING,
        "behrouz" to ExpenseCategory.FOOD_AND_DINING,
        "freshmenu" to ExpenseCategory.FOOD_AND_DINING,
        "ovenstory" to ExpenseCategory.FOOD_AND_DINING,
        "food court" to ExpenseCategory.FOOD_AND_DINING,

        // Groceries.
        "bigbasket" to ExpenseCategory.GROCERIES,
        "blinkit" to ExpenseCategory.GROCERIES,
        "zepto" to ExpenseCategory.GROCERIES,
        "instamart" to ExpenseCategory.GROCERIES,
        "jiomart" to ExpenseCategory.GROCERIES,
        "dmart" to ExpenseCategory.GROCERIES,
        "reliance fresh" to ExpenseCategory.GROCERIES,
        "more supermarket" to ExpenseCategory.GROCERIES,
        "spencers" to ExpenseCategory.GROCERIES,
        "ratnadeep" to ExpenseCategory.GROCERIES,
        "heritage fresh" to ExpenseCategory.GROCERIES,
        "kirana" to ExpenseCategory.GROCERIES,
        "kiranas" to ExpenseCategory.GROCERIES,
        "provision" to ExpenseCategory.GROCERIES,
        "provisions" to ExpenseCategory.GROCERIES,
        "grocery" to ExpenseCategory.GROCERIES,
        "groceries" to ExpenseCategory.GROCERIES,
        "supermarket" to ExpenseCategory.GROCERIES,
        "super market" to ExpenseCategory.GROCERIES,
        "vegetables" to ExpenseCategory.GROCERIES,
        "veggies" to ExpenseCategory.GROCERIES,
        "fruits" to ExpenseCategory.GROCERIES,
        "fruit" to ExpenseCategory.GROCERIES,
        "milk" to ExpenseCategory.GROCERIES,
        "dairy" to ExpenseCategory.GROCERIES,
        "curd" to ExpenseCategory.GROCERIES,
        "eggs" to ExpenseCategory.GROCERIES,
        "general stores" to ExpenseCategory.GROCERIES,
        "daily needs" to ExpenseCategory.GROCERIES,

        // Utilities and bills.
        "electricity" to ExpenseCategory.UTILITIES_AND_BILLS,
        "electric" to ExpenseCategory.UTILITIES_AND_BILLS,
        "bescom" to ExpenseCategory.UTILITIES_AND_BILLS,
        "apspdcl" to ExpenseCategory.UTILITIES_AND_BILLS,
        "tsspdcl" to ExpenseCategory.UTILITIES_AND_BILLS,
        "apspcl" to ExpenseCategory.UTILITIES_AND_BILLS,
        "discom" to ExpenseCategory.UTILITIES_AND_BILLS,
        "spdcl" to ExpenseCategory.UTILITIES_AND_BILLS,
        "broadband" to ExpenseCategory.UTILITIES_AND_BILLS,
        "fiber" to ExpenseCategory.UTILITIES_AND_BILLS,
        "fibre" to ExpenseCategory.UTILITIES_AND_BILLS,
        "wifi" to ExpenseCategory.UTILITIES_AND_BILLS,
        "recharge" to ExpenseCategory.UTILITIES_AND_BILLS,
        "postpaid" to ExpenseCategory.UTILITIES_AND_BILLS,
        "prepaid" to ExpenseCategory.UTILITIES_AND_BILLS,
        "dth" to ExpenseCategory.UTILITIES_AND_BILLS,
        "tatasky" to ExpenseCategory.UTILITIES_AND_BILLS,
        "tata sky" to ExpenseCategory.UTILITIES_AND_BILLS,
        "dishtv" to ExpenseCategory.UTILITIES_AND_BILLS,
        "dish tv" to ExpenseCategory.UTILITIES_AND_BILLS,
        "sundirect" to ExpenseCategory.UTILITIES_AND_BILLS,
        "sun direct" to ExpenseCategory.UTILITIES_AND_BILLS,
        "airtel" to ExpenseCategory.UTILITIES_AND_BILLS,
        "jio" to ExpenseCategory.UTILITIES_AND_BILLS,
        "bsnl" to ExpenseCategory.UTILITIES_AND_BILLS,
        "vodafone" to ExpenseCategory.UTILITIES_AND_BILLS,
        "act fibernet" to ExpenseCategory.UTILITIES_AND_BILLS,
        "hathway" to ExpenseCategory.UTILITIES_AND_BILLS,
        "lpg" to ExpenseCategory.UTILITIES_AND_BILLS,
        "cylinder" to ExpenseCategory.UTILITIES_AND_BILLS,
        "indane" to ExpenseCategory.UTILITIES_AND_BILLS,
        "bharatgas" to ExpenseCategory.UTILITIES_AND_BILLS,
        "bharat gas" to ExpenseCategory.UTILITIES_AND_BILLS,
        "hp gas" to ExpenseCategory.UTILITIES_AND_BILLS,
        "water bill" to ExpenseCategory.UTILITIES_AND_BILLS,
        "gas booking" to ExpenseCategory.UTILITIES_AND_BILLS,

        // Transport.
        "ola" to ExpenseCategory.TRANSPORTATION,
        "uber" to ExpenseCategory.TRANSPORTATION,
        "rapido" to ExpenseCategory.TRANSPORTATION,
        "rickshaw" to ExpenseCategory.TRANSPORTATION,
        "autorickshaw" to ExpenseCategory.TRANSPORTATION,
        "auto rickshaw" to ExpenseCategory.TRANSPORTATION,
        "bus" to ExpenseCategory.TRANSPORTATION,
        "apsrtc" to ExpenseCategory.TRANSPORTATION,
        "tsrtc" to ExpenseCategory.TRANSPORTATION,
        "ksrtc" to ExpenseCategory.TRANSPORTATION,
        "msrtc" to ExpenseCategory.TRANSPORTATION,
        "irctc" to ExpenseCategory.TRANSPORTATION,
        "railway" to ExpenseCategory.TRANSPORTATION,
        "metro" to ExpenseCategory.TRANSPORTATION,
        "petrol" to ExpenseCategory.TRANSPORTATION,
        "diesel" to ExpenseCategory.TRANSPORTATION,
        "fuel" to ExpenseCategory.TRANSPORTATION,
        "hpcl" to ExpenseCategory.TRANSPORTATION,
        "bpcl" to ExpenseCategory.TRANSPORTATION,
        "iocl" to ExpenseCategory.TRANSPORTATION,
        "indian oil" to ExpenseCategory.TRANSPORTATION,
        "bharat petroleum" to ExpenseCategory.TRANSPORTATION,
        "hindustan petroleum" to ExpenseCategory.TRANSPORTATION,
        "parking" to ExpenseCategory.TRANSPORTATION,
        "toll" to ExpenseCategory.TRANSPORTATION,
        "fastag" to ExpenseCategory.TRANSPORTATION,
        "cab" to ExpenseCategory.TRANSPORTATION,
        "taxi" to ExpenseCategory.TRANSPORTATION,
        "bike" to ExpenseCategory.TRANSPORTATION,
        "scooter" to ExpenseCategory.TRANSPORTATION,
        "flight" to ExpenseCategory.TRANSPORTATION,
        "airlines" to ExpenseCategory.TRANSPORTATION,
        "indigo" to ExpenseCategory.TRANSPORTATION,
        "spicejet" to ExpenseCategory.TRANSPORTATION,
        "vistara" to ExpenseCategory.TRANSPORTATION,

        // Health.
        "pharmacy" to ExpenseCategory.HEALTH_AND_FITNESS,
        "medicals" to ExpenseCategory.HEALTH_AND_FITNESS,
        "medical" to ExpenseCategory.HEALTH_AND_FITNESS,
        "hospital" to ExpenseCategory.HEALTH_AND_FITNESS,
        "clinic" to ExpenseCategory.HEALTH_AND_FITNESS,
        "diagnostics" to ExpenseCategory.HEALTH_AND_FITNESS,
        "diagnostic" to ExpenseCategory.HEALTH_AND_FITNESS,
        "labs" to ExpenseCategory.HEALTH_AND_FITNESS,
        "medplus" to ExpenseCategory.HEALTH_AND_FITNESS,
        "wellness forever" to ExpenseCategory.HEALTH_AND_FITNESS,
        "1mg" to ExpenseCategory.HEALTH_AND_FITNESS,
        "pharmeasy" to ExpenseCategory.HEALTH_AND_FITNESS,
        "netmeds" to ExpenseCategory.HEALTH_AND_FITNESS,
        "chemist" to ExpenseCategory.HEALTH_AND_FITNESS,
        "medicine" to ExpenseCategory.HEALTH_AND_FITNESS,
        "medicines" to ExpenseCategory.HEALTH_AND_FITNESS,
        "dental" to ExpenseCategory.HEALTH_AND_FITNESS,
        "doctor" to ExpenseCategory.HEALTH_AND_FITNESS,
        "nursing home" to ExpenseCategory.HEALTH_AND_FITNESS,
        "optical" to ExpenseCategory.HEALTH_AND_FITNESS,

        // Shopping.
        "flipkart" to ExpenseCategory.SHOPPING,
        "myntra" to ExpenseCategory.SHOPPING,
        "meesho" to ExpenseCategory.SHOPPING,
        "ajio" to ExpenseCategory.SHOPPING,
        "nykaa" to ExpenseCategory.SHOPPING,
        "croma" to ExpenseCategory.SHOPPING,
        "reliance digital" to ExpenseCategory.SHOPPING,
        "vijay sales" to ExpenseCategory.SHOPPING,
        "decathlon" to ExpenseCategory.SHOPPING,
        "pantaloons" to ExpenseCategory.SHOPPING,
        "tanishq" to ExpenseCategory.SHOPPING,
        "kalyan jewellers" to ExpenseCategory.SHOPPING,
        "amazon" to ExpenseCategory.SHOPPING,
        "amzn" to ExpenseCategory.SHOPPING,
        "tatacliq" to ExpenseCategory.SHOPPING,
        "tata cliq" to ExpenseCategory.SHOPPING,

        // Entertainment.
        "netflix" to ExpenseCategory.ENTERTAINMENT,
        "spotify" to ExpenseCategory.ENTERTAINMENT,
        "prime video" to ExpenseCategory.ENTERTAINMENT,
        "hotstar" to ExpenseCategory.ENTERTAINMENT,
        "sonyliv" to ExpenseCategory.ENTERTAINMENT,
        "zee5" to ExpenseCategory.ENTERTAINMENT,
        "bookmyshow" to ExpenseCategory.ENTERTAINMENT,
        "pvr" to ExpenseCategory.ENTERTAINMENT,
        "inox" to ExpenseCategory.ENTERTAINMENT,
        "cinema" to ExpenseCategory.ENTERTAINMENT,
        "youtube" to ExpenseCategory.ENTERTAINMENT,
        "playstation" to ExpenseCategory.ENTERTAINMENT,
        "google play" to ExpenseCategory.ENTERTAINMENT,

        // Housing.
        "rent" to ExpenseCategory.HOUSING_AND_RENT,
        "landlord" to ExpenseCategory.HOUSING_AND_RENT,
        "maintenance" to ExpenseCategory.HOUSING_AND_RENT,
        "society" to ExpenseCategory.HOUSING_AND_RENT,
        "apartment" to ExpenseCategory.HOUSING_AND_RENT,
        "mortgage" to ExpenseCategory.HOUSING_AND_RENT,
        "realty" to ExpenseCategory.HOUSING_AND_RENT,
        "house rent" to ExpenseCategory.HOUSING_AND_RENT
    )
        .map { (word, category) -> word.lowercase() to category }
        .sortedByDescending { it.first.length }

    /** The category a word in the message names, or null when no word does. */
    fun lookup(text: String?): Match? {
        if (text.isNullOrBlank()) return null
        val tokens = tokensOf(text)
        if (tokens.isEmpty()) return null

        for ((word, category) in WORDS) {
            val matched = if (word.contains(' ')) {
                containsPhrase(tokens, word.split(' '))
            } else {
                tokens.any { token ->
                    token == word ||
                        (word.length >= 5 && (token.startsWith(word) || token.endsWith(word)))
                }
            }
            if (matched) return Match(category, word)
        }
        return null
    }

    private fun tokensOf(text: String): List<String> =
        text.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    private fun containsPhrase(tokens: List<String>, phrase: List<String>): Boolean {
        if (phrase.size > tokens.size) return false
        for (start in 0..(tokens.size - phrase.size)) {
            var same = true
            for (offset in phrase.indices) {
                if (tokens[start + offset] != phrase[offset]) {
                    same = false
                    break
                }
            }
            if (same) return true
        }
        return false
    }
}

/**
 * The category for a message, and where it came from.
 *
 * The user's own correction wins over everything: he has already looked at this merchant and said
 * what it is. A word from [CategoryVocabulary] comes next, because it names the shop rather than
 * guessing from the wording. The model is the fallback, and stays the answer for anything the two
 * cannot place.
 */
object MerchantCategorizer {

    data class Answer(val category: ExpenseCategory, val source: CategorySource)

    fun decide(
        text: String,
        merchant: String?,
        explanation: ClassificationExplanation,
        memory: MerchantCategoryMemory?
    ): Answer {
        memory?.categoryFor(merchant)?.let { return Answer(it, CategorySource.YOUR_CORRECTION) }
        CategoryVocabulary.lookup(merchant)?.let { return Answer(it.category, CategorySource.MERCHANT_WORDS) }
        CategoryVocabulary.lookup(text)?.let { return Answer(it.category, CategorySource.MERCHANT_WORDS) }
        return Answer(explanation.predictedCategory, CategorySource.MODEL)
    }
}
