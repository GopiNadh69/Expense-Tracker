package com.example.model

import androidx.compose.ui.graphics.Color

/**
 * One slice of the dashboard donut: a category, what it cost, its share of the period, and the
 * colour to draw it in. It lives in the model package so the view model can build slices without
 * reaching into the UI layer.
 */
data class PieSliceData(
    val category: ExpenseCategory,
    val amount: Double,
    val percentage: Float,
    val color: Color
)
