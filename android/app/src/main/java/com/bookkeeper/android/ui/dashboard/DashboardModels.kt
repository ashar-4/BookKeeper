package com.bookkeeper.android.ui.dashboard

import com.bookkeeper.android.data.expenses.ExpenseSummary
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

data class SpendingComparison(
    val currentMonth: BigDecimal,
    val previousMonth: BigDecimal,
    val changePercent: BigDecimal?,
    val sixMonthAverage: BigDecimal,
)

data class CategorySpending(
    val categoryId: Long?,
    val name: String?,
    val color: String?,
    val amount: BigDecimal,
    val percentage: Int,
)

data class MonthlySpending(val month: YearMonth, val amount: BigDecimal)

data class DashboardModels(
    val total: BigDecimal,
    val comparison: SpendingComparison,
    val categories: List<CategorySpending>,
    val monthly: List<MonthlySpending>,
) {
    val topCategories: List<CategorySpending> get() = categories.take(5)
}

/** Uses complete summary responses, never the currently loaded expense page. */
fun buildDashboardModels(
    filteredSummary: List<ExpenseSummary>,
    trendSummary: List<ExpenseSummary>,
    today: LocalDate,
): DashboardModels {
    val trendMonths = trendSummary.groupBy { YearMonth.from(it.date) }
        .mapValues { (_, rows) -> rows.sumAmounts() }
    val current = YearMonth.from(today)
    val currentAmount = trendMonths[current] ?: BigDecimal.ZERO
    val previousAmount = trendMonths[current.minusMonths(1)] ?: BigDecimal.ZERO
    val previousSixMonths = (1L..6L).fold(BigDecimal.ZERO) { total, offset ->
        total + (trendMonths[current.minusMonths(offset)] ?: BigDecimal.ZERO)
    }
    val total = filteredSummary.sumAmounts()
    val categories = filteredSummary.groupBy { it.categoryId }.map { (id, rows) ->
        val amount = rows.sumAmounts()
        CategorySpending(
            categoryId = id,
            name = if (id == null) null else rows.firstNotNullOfOrNull { it.categoryName },
            color = if (id == null) null else rows.firstNotNullOfOrNull { it.categoryColor },
            amount = amount,
            percentage = if (total.signum() == 0) 0 else
                amount.multiply(HUNDRED).divide(total, 0, RoundingMode.HALF_UP).toInt(),
        )
    }.sortedWith(compareByDescending<CategorySpending> { it.amount }.thenBy { it.name.orEmpty() }.thenBy { it.categoryId })
    val monthly = filteredSummary.groupBy { YearMonth.from(it.date) }
        .map { (month, rows) -> MonthlySpending(month, rows.sumAmounts()) }
        .sortedBy { it.month }
        .takeLast(12)
    return DashboardModels(
        total = total,
        comparison = SpendingComparison(
            currentMonth = currentAmount,
            previousMonth = previousAmount,
            changePercent = if (previousAmount.signum() == 0) null else
                // Match the web's Math.round (ties move toward positive infinity)
                // without converting financial values to binary floating point.
                (currentAmount - previousAmount).multiply(HUNDRED)
                    .add(previousAmount.divide(BigDecimal(2)))
                    .divide(previousAmount, 0, RoundingMode.FLOOR),
            sixMonthAverage = previousSixMonths.divide(BigDecimal(6), 2, RoundingMode.HALF_UP),
        ),
        categories = categories,
        monthly = monthly,
    )
}

private fun List<ExpenseSummary>.sumAmounts(): BigDecimal = fold(BigDecimal.ZERO) { total, row -> total + row.amount }
private val HUNDRED = BigDecimal(100)
