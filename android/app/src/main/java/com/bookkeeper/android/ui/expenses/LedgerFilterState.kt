package com.bookkeeper.android.ui.expenses

import com.bookkeeper.android.data.expenses.ExpenseFilters
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ExpensePeriod { ALL, DAY, MONTH, YEAR }

/** Date boundaries match the web: start inclusive, end exclusive. */
data class LedgerFilterState(
    val period: ExpensePeriod = ExpensePeriod.DAY,
    val date: LocalDate = LocalDate.now(),
    val categoryId: Long? = null,
    val query: String = "",
) {
    fun toApiFilters(): ExpenseFilters {
        val start = when (period) {
            ExpensePeriod.ALL -> null
            ExpensePeriod.DAY -> date
            ExpensePeriod.MONTH -> date.withDayOfMonth(1)
            ExpensePeriod.YEAR -> date.withDayOfYear(1)
        }
        val end = when (period) {
            ExpensePeriod.ALL -> null
            ExpensePeriod.DAY -> start!!.plusDays(1)
            ExpensePeriod.MONTH -> start!!.plusMonths(1)
            ExpensePeriod.YEAR -> start!!.plusYears(1)
        }
        return ExpenseFilters(categoryId, start, end, query.trim())
    }

    val label: String get() = when (period) {
        ExpensePeriod.ALL -> ""
        ExpensePeriod.DAY -> date.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()))
        ExpensePeriod.MONTH -> date.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault()))
        ExpensePeriod.YEAR -> date.year.toString()
    }
}
