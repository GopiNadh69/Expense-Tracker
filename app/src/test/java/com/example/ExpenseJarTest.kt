package com.example

import androidx.compose.ui.graphics.Color
import com.example.model.ExpenseCategory
import com.example.ui.components.PieSliceData
import com.example.ui.components.generateJarBalls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpenseJarTest {

    @Test
    fun generateJarBalls_returnsEmptyForEmptyOrZeroSlices() {
        assertTrue(generateJarBalls(emptyList()).isEmpty())
        val zeroSlices = listOf(
            PieSliceData(ExpenseCategory.FOOD_AND_DINING, 0.0, 0f, Color.Red)
        )
        assertTrue(generateJarBalls(zeroSlices).isEmpty())
    }

    @Test
    fun generateJarBalls_guaranteesAtLeastOneBallPerCategoryAndMatchesTargetTotal() {
        val slices = listOf(
            PieSliceData(ExpenseCategory.HOUSING_AND_RENT, 8000.0, 0.80f, Color.Blue),
            PieSliceData(ExpenseCategory.FOOD_AND_DINING, 1800.0, 0.18f, Color.Green),
            PieSliceData(ExpenseCategory.HEALTH_AND_FITNESS, 200.0, 0.02f, Color.Red)
        )

        val balls = generateJarBalls(slices, targetTotalBalls = 22)

        assertEquals(22, balls.size)
        val countsByCategory = balls.groupingBy { it.category }.eachCount()
        assertTrue((countsByCategory[ExpenseCategory.HEALTH_AND_FITNESS] ?: 0) >= 1)
        assertTrue((countsByCategory[ExpenseCategory.HOUSING_AND_RENT] ?: 0) > (countsByCategory[ExpenseCategory.FOOD_AND_DINING] ?: 0))
        assertTrue((countsByCategory[ExpenseCategory.FOOD_AND_DINING] ?: 0) >= (countsByCategory[ExpenseCategory.HEALTH_AND_FITNESS] ?: 0))
    }
}
