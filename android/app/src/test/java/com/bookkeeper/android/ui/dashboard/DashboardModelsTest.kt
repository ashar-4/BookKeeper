package com.bookkeeper.android.ui.dashboard

import com.bookkeeper.android.data.expenses.ExpenseSummary
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardModelsTest {
    @Test fun emptySummaryHasZeroMetricsAndNoComparisonOrChartRows() {
        val result = buildDashboardModels(emptyList(), emptyList(), TODAY)

        assertMoney("0", result.total)
        assertMoney("0", result.comparison.currentMonth)
        assertMoney("0", result.comparison.previousMonth)
        assertMoney("0", result.comparison.sixMonthAverage)
        assertNull(result.comparison.changePercent)
        assertTrue(result.categories.isEmpty())
        assertTrue(result.monthly.isEmpty())
        assertTrue(result.topCategories.isEmpty())
    }

    @Test fun decimalAmountsStayExactAcrossCategoryAndMonthAggregation() {
        val rows = listOf(
            row("2026-10-01", "0.10", 1, "Food"),
            row("2026-10-02", "0.20", 1, "Food"),
            row("2026-10-03", "0.10", 2, "Transport"),
        )
        val result = buildDashboardModels(rows, rows, TODAY)

        assertMoney("0.40", result.total)
        assertMoney("0.30", result.categories.first().amount)
        assertEquals(75, result.categories.first().percentage)
        assertEquals(25, result.categories.last().percentage)
        assertMoney("0.40", result.monthly.single().amount)
        assertMoney("0.40", result.comparison.currentMonth)
    }

    @Test fun comparisonUsesTrendSummaryWhileChartsUseTheFilteredSummary() {
        val filtered = listOf(row("2026-01-01", "17.25", 1, "Food"))
        val trends = listOf(
            row("2026-04-01", "60"), row("2026-05-01", "120"),
            row("2026-06-01", "180"), row("2026-07-01", "240"),
            row("2026-08-01", "300"), row("2026-09-01", "200"),
            row("2026-10-01", "301"),
            // Neither an older month nor a future month belongs in the six-month average.
            row("2026-03-01", "9000"), row("2026-11-01", "8000"),
        )
        val result = buildDashboardModels(filtered, trends, TODAY)

        assertMoney("17.25", result.total)
        assertEquals(YearMonth.of(2026, 1), result.monthly.single().month)
        assertMoney("301", result.comparison.currentMonth)
        assertMoney("200", result.comparison.previousMonth)
        assertMoney("51", result.comparison.changePercent!!)
        assertMoney("183.33", result.comparison.sixMonthAverage)
    }

    @Test fun previousSixFullMonthsIncludeZeroSpendingMonthsAndCrossTheYearBoundary() {
        val rows = listOf(
            row("2026-07-01", "60"), row("2026-12-01", "120"),
            row("2027-01-01", "90"), row("2026-06-01", "6000"),
        )
        val result = buildDashboardModels(rows, rows, LocalDate.of(2027, 1, 2))

        assertMoney("90", result.comparison.currentMonth)
        assertMoney("120", result.comparison.previousMonth)
        assertMoney("-25", result.comparison.changePercent!!)
        assertMoney("30.00", result.comparison.sixMonthAverage)
    }

    @Test fun missingPreviousMonthProducesNoPercentageInsteadOfInfinity() {
        val rows = listOf(row("2026-10-01", "100"))
        val result = buildDashboardModels(rows, rows, TODAY)

        assertNull(result.comparison.changePercent)
        assertMoney("0.00", result.comparison.sixMonthAverage)
    }

    @Test fun percentageTiesMatchTheWebRoundingForDecreases() {
        val rows = listOf(row("2026-09-01", "200"), row("2026-10-01", "99"))
        val result = buildDashboardModels(rows, rows, TODAY)

        assertMoney("-50", result.comparison.changePercent!!)
    }

    @Test fun categoryIdentityKeepsUncategorizedAndDistinctSameNameCategoriesSeparate() {
        val rows = listOf(
            row("2026-10-01", "10", 1, "Same", "#ff0000"),
            row("2026-10-01", "20", 2, "Same", "#00ff00"),
            row("2026-10-01", "30", null, null),
            row("2026-10-01", "40", 3, "Uncategorized"),
        )
        val result = buildDashboardModels(rows, rows, TODAY)

        assertEquals(4, result.categories.size)
        assertEquals(listOf(3L, null, 2L, 1L), result.categories.map { it.categoryId })
        assertNull(result.categories.single { it.categoryId == null }.name)
        assertEquals("#00ff00", result.categories.single { it.categoryId == 2L }.color)
    }

    @Test fun monthlyChartKeepsTheLastTwelvePopulatedMonthsInChronologicalOrder() {
        val start = YearMonth.of(2025, 1)
        val rows = (0L..13L).reversed().map { offset ->
            row(start.plusMonths(offset * 2).atDay(1).toString(), "10")
        }
        val result = buildDashboardModels(rows, rows, TODAY)

        assertEquals(12, result.monthly.size)
        assertEquals(start.plusMonths(4), result.monthly.first().month)
        assertEquals(start.plusMonths(26), result.monthly.last().month)
        assertEquals(result.monthly.map { it.month }.sorted(), result.monthly.map { it.month })
        // Total and category breakdown still include the full selection.
        assertMoney("140", result.total)
        assertMoney("140", result.categories.single().amount)
    }

    @Test fun topCategoriesUsesFiveLargestTotalsAndPercentagesUseTheEntireSelection() {
        val rows = (1L..7L).map { id -> row("2026-10-01", id.toString(), id, "Category $id") }
        val result = buildDashboardModels(rows, rows, TODAY)

        assertEquals(listOf(7L, 6L, 5L, 4L, 3L), result.topCategories.map { it.categoryId })
        assertMoney("28", result.total)
        assertEquals(25, result.topCategories.first().percentage)
        assertEquals(7, result.categories.size)
    }

    private fun row(
        date: String,
        amount: String,
        categoryId: Long? = null,
        name: String? = null,
        color: String? = null,
    ) = ExpenseSummary(LocalDate.parse(date), categoryId, name, color, BigDecimal(amount))

    private fun assertMoney(expected: String, actual: BigDecimal) {
        assertEquals("Expected $expected, received $actual", 0, BigDecimal(expected).compareTo(actual))
    }

    private companion object {
        val TODAY: LocalDate = LocalDate.of(2026, 10, 29)
    }
}
