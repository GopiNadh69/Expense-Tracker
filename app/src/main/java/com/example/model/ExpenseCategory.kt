package com.example.model

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalGroceryStore
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Paid
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.ui.theme.*

enum class ExpenseCategory(
    val displayName: String,
    val color: Color,
    val icon: ImageVector,
    val defaultKeywords: List<String>
) {
    FOOD_AND_DINING(
        displayName = "Food & Dining",
        color = CategoryFood,
        icon = Icons.Default.Fastfood,
        defaultKeywords = listOf(
            "restaurant", "starbucks", "cafe", "coffee", "mcdonalds", "burger", "pizza",
            "swiggy", "zomato", "doordash", "ubereats", "chipotle", "dunkin", "subway",
            "taco", "dining", "bar", "bakery", "bistro", "kfc", "dominos", "food"
        )
    ),
    GROCERIES(
        displayName = "Groceries",
        color = CategoryGroceries,
        icon = Icons.Default.LocalGroceryStore,
        defaultKeywords = listOf(
            "walmart", "supermarket", "grocery", "trader joe", "whole foods", "safeway",
            "kroger", "costco", "target", "aldi", "sprouts", "instacart", "provisions",
            "mart", "bigbasket", "blinkit", "zepto", "market", "farm", "produce"
        )
    ),
    SHOPPING(
        displayName = "Shopping",
        color = CategoryShopping,
        icon = Icons.Default.ShoppingBag,
        defaultKeywords = listOf(
            "amazon", "amzn", "ebay", "flipkart", "myntra", "zara", "nike", "adidas",
            "apple store", "h&m", "retail", "clothing", "apparel", "shoes", "electronics",
            "best buy", "mall", "boutique", "etsy", "shein", "fashion", "purchase"
        )
    ),
    TRANSPORTATION(
        displayName = "Transportation",
        color = CategoryTransport,
        icon = Icons.Default.TwoWheeler,
        defaultKeywords = listOf(
            "uber", "lyft", "ola", "gas", "fuel", "petrol", "diesel", "shell", "chevron",
            "exxon", "metro", "subway", "train", "flight", "airline", "delta", "toll",
            "parking", "transit", "bus", "cab", "taxi", "amtrak", "fastag"
        )
    ),
    UTILITIES_AND_BILLS(
        displayName = "Utilities & Bills",
        color = CategoryBills,
        icon = Icons.Default.ElectricBolt,
        defaultKeywords = listOf(
            "electricity", "power", "water", "bill", "utility", "internet", "wifi", "broadband",
            "verizon", "att", "tmobile", "coned", "airtel", "jio", "gas bill", "phone",
            "recharge", "postpaid", "electric", "energy", "sewer", "trash"
        )
    ),
    ENTERTAINMENT(
        displayName = "Entertainment",
        color = CategoryEntertainment,
        icon = Icons.Default.Movie,
        defaultKeywords = listOf(
            "netflix", "spotify", "hulu", "disney", "prime video", "cinema", "amc", "theatre",
            "steam", "playstation", "xbox", "youtube", "music", "concert", "ticket",
            "eventbrite", "gaming", "bookmyshow", "games", "subscribe"
        )
    ),
    HEALTH_AND_FITNESS(
        displayName = "Health & Fitness",
        color = CategoryHealth,
        icon = Icons.Default.FitnessCenter,
        defaultKeywords = listOf(
            "pharmacy", "cvs", "walgreens", "hospital", "clinic", "doctor", "dental",
            "medical", "medicine", "gym", "fitness", "workout", "crossfit", "optometry",
            "chemist", "apollo", "diagnostics", "therapy", "lab"
        )
    ),
    HOUSING_AND_RENT(
        displayName = "Housing & Rent",
        color = CategoryHousing,
        icon = Icons.Default.Home,
        defaultKeywords = listOf(
            "rent", "mortgage", "landlord", "lease", "apartment", "maintenance", "hoa",
            "property", "realty", "repair", "plumber", "renovation", "home depot"
        )
    ),
    MISCELLANEOUS(
        displayName = "Miscellaneous",
        color = CategoryOthers,
        icon = Icons.Default.Payments,
        defaultKeywords = listOf(
            "atm", "withdrawal", "fee", "transfer", "charge", "misc", "cash", "service",
            "donation", "gift", "personal", "general", "other", "vpa"
        )
    ),
    INCOME(
        displayName = "Salary & Income",
        color = CategoryIncome,
        icon = Icons.Default.Paid,
        defaultKeywords = listOf(
            "salary", "payroll", "dividend", "interest", "bonus", "credit", "deposited",
            "refund", "cashback", "reimbursement", "freelance", "stipend", "payment received"
        )
    );

    companion object {
        fun fromString(name: String): ExpenseCategory {
            return entries.firstOrNull {
                it.name.equals(name, ignoreCase = true) ||
                it.displayName.equals(name, ignoreCase = true)
            } ?: MISCELLANEOUS
        }
    }
}
