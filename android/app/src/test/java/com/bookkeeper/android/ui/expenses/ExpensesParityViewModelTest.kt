package com.bookkeeper.android.ui.expenses

import com.bookkeeper.android.data.auth.AuthFamily
import com.bookkeeper.android.data.expenses.Expense
import com.bookkeeper.android.data.expenses.ExpenseCategory
import com.bookkeeper.android.data.expenses.ExpenseFilters
import com.bookkeeper.android.data.expenses.ExpensePage
import com.bookkeeper.android.data.expenses.ExpenseRepository
import com.bookkeeper.android.data.expenses.ExpenseSummary
import com.bookkeeper.android.data.expenses.NewExpense
import com.bookkeeper.android.ui.auth.MainDispatcherRule
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExpensesParityViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun leapDayMonthYearAndAllTimeUseInclusiveStartAndExclusiveEnd() {
        val leapDay = LocalDate.of(2028, 2, 29)
        val selection = LedgerFilterState(date = leapDay, categoryId = 31, query = "  dinner  ")

        assertEquals(ExpenseFilters(31, leapDay, LocalDate.of(2028, 3, 1), "dinner"), selection.toApiFilters())
        assertEquals(ExpenseFilters(31, LocalDate.of(2028, 2, 1), LocalDate.of(2028, 3, 1), "dinner"),
            selection.copy(period = ExpensePeriod.MONTH).toApiFilters())
        assertEquals(ExpenseFilters(31, LocalDate.of(2028, 1, 1), LocalDate.of(2029, 1, 1), "dinner"),
            selection.copy(period = ExpensePeriod.YEAR).toApiFilters())
        assertEquals(ExpenseFilters(categoryId = 31, query = "dinner"),
            selection.copy(period = ExpensePeriod.ALL).toApiFilters())
        assertEquals(ExpenseFilters(from = LocalDate.of(2026, 12, 31), toExclusive = LocalDate.of(2027, 1, 1)),
            LedgerFilterState(date = LocalDate.of(2026, 12, 31)).toApiFilters())
    }

    @Test
    fun searchImmediatelyClearsPreviousCursorAndDebouncesOneTrimmedRequest() = runTest {
        val repository = ParityExpenseRepository().apply {
            pageAction = { request ->
                if (request.filters.query.isEmpty()) parityPage(parityExpense(1, request.familyId), cursor = "old-more")
                else parityPage(parityExpense(9, request.familyId))
            }
        }
        val viewModel = ready(repository)
        assertEquals("old-more", viewModel.uiState.value.nextCursor)

        viewModel.updateSearch("  gr ")
        assertNull(viewModel.uiState.value.nextCursor)
        assertTrue(viewModel.uiState.value.expenses.isEmpty())
        assertEquals(0, viewModel.uiState.value.total)
        viewModel.loadMoreExpenses()
        runCurrent()
        advanceTimeBy(100)
        viewModel.updateSearch("  groceries  ")
        runCurrent()
        advanceTimeBy(149)
        runCurrent()
        assertEquals(1, repository.pages.size)
        assertTrue(viewModel.uiState.value.isLoadingExpenses)

        advanceTimeBy(1)
        runCurrent()

        assertEquals(2, repository.pages.size)
        assertNull(repository.pages.last().cursor)
        assertEquals("groceries", repository.pages.last().filters.query)
        assertEquals("  groceries  ", viewModel.uiState.value.filters.query)
        assertEquals(listOf(9L), viewModel.uiState.value.expenses.map { it.id })
        assertFalse(viewModel.uiState.value.isLoadingExpenses)
    }

    @Test
    fun lateSearchPageCannotReplaceCurrentQueryRowsTotalsOrCursor() = runTest {
        val oldPage = CompletableDeferred<ExpensePage>()
        val repository = ParityExpenseRepository().apply {
            pageAction = { request ->
                when (request.filters.query) {
                    "older" -> withContext(NonCancellable) { oldPage.await() }
                    "newer" -> parityPage(parityExpense(9, request.familyId), cursor = "new-more", total = 2)
                    else -> parityPage(parityExpense(1, request.familyId))
                }
            }
        }
        val viewModel = ready(repository)
        viewModel.updateSearch("older")
        runCurrent()
        advanceTimeBy(150)
        runCurrent()
        assertEquals("older", repository.pages.last().filters.query)
        viewModel.updateSearch("newer")
        runCurrent()
        advanceTimeBy(150)
        runCurrent()
        oldPage.complete(parityPage(parityExpense(2, PARITY_HOME.id), cursor = "old-more", total = 99))
        runCurrent()

        assertEquals("newer", viewModel.uiState.value.filters.query)
        assertEquals(listOf(9L), viewModel.uiState.value.expenses.map { it.id })
        assertEquals("new-more", viewModel.uiState.value.nextCursor)
        assertEquals(2, viewModel.uiState.value.total)
        assertFalse(viewModel.uiState.value.isLoadingExpenses)
    }

    @Test
    fun loadMoreRetainsTheExactAppliedCategoryDateAndSearchFilters() = runTest {
        val repository = ParityExpenseRepository().apply {
            pageAction = { request ->
                if (request.cursor == null) parityPage(parityExpense(3, request.familyId), cursor = "next", total = 2)
                else parityPage(parityExpense(2, request.familyId), total = 2)
            }
        }
        val viewModel = ready(repository)
        repository.pages.clear()
        viewModel.filterCategory(31)
        viewModel.filterPeriod(ExpensePeriod.MONTH)
        viewModel.filterDate(LocalDate.of(2026, 10, 14))
        viewModel.updateSearch("  dinner  ")
        runCurrent()
        advanceTimeBy(150)
        runCurrent()

        viewModel.loadMoreExpenses()
        viewModel.loadMoreExpenses()
        runCurrent()

        val expected = ExpenseFilters(31, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1), "dinner")
        assertEquals(listOf(
            ParityPageRequest(PARITY_HOME.id, null, expected),
            ParityPageRequest(PARITY_HOME.id, "next", expected),
        ), repository.pages)
        assertEquals(listOf(3L, 2L), viewModel.uiState.value.expenses.map { it.id })
        assertNull(viewModel.uiState.value.nextCursor)
        assertEquals(listOf(2026, 2024), viewModel.uiState.value.years)
    }

    @Test
    fun dashboardUsesFilteredServerAggregatesAndCategoryOnlyCurrentPlusPreviousSixMonthTrends() = runTest {
        val filtered = listOf(paritySummary("Filtered aggregate", "25000.50"))
        val trends = listOf(paritySummary("Trend aggregate", "40000.75"))
        val repository = ParityExpenseRepository().apply {
            summaryAction = { request -> if (request.filters.query == "dinner") filtered else trends }
        }
        val viewModel = ready(repository)
        viewModel.filterPeriod(ExpensePeriod.YEAR)
        viewModel.filterDate(LocalDate.of(2025, 11, 5))
        viewModel.filterCategory(31)
        viewModel.updateSearch("  dinner  ")
        runCurrent()
        advanceTimeBy(150)
        runCurrent()

        viewModel.setDashboardActive(true)
        runCurrent()

        assertEquals(setOf(
            ParitySummaryRequest(PARITY_HOME.id, ExpenseFilters(31, LocalDate.of(2025, 1, 1), LocalDate.of(2026, 1, 1), "dinner")),
            ParitySummaryRequest(PARITY_HOME.id, ExpenseFilters(31, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 11, 1))),
        ), repository.summaries.toSet())
        assertEquals(filtered, viewModel.uiState.value.filteredSummary)
        assertEquals(trends, viewModel.uiState.value.trendSummary)
        assertEquals(BigDecimal("1.00"), viewModel.uiState.value.expenses.single().amount)
        assertEquals(BigDecimal("25000.50"), viewModel.uiState.value.filteredSummary.single().amount)
        assertFalse(viewModel.uiState.value.isLoadingSummary)
        assertNull(viewModel.uiState.value.summaryError)
    }

    @Test
    fun lateSummaryFromOldSearchCannotOverwriteCurrentDashboard() = runTest {
        val oldSummary = CompletableDeferred<List<ExpenseSummary>>()
        val repository = ParityExpenseRepository().apply {
            summaryAction = { request ->
                if (request.filters.query == "older") withContext(NonCancellable) { oldSummary.await() }
                else listOf(paritySummary(request.filters.query.ifEmpty { "Trend" }, "5.00"))
            }
        }
        val viewModel = ready(repository)
        viewModel.setDashboardActive(true)
        runCurrent()
        viewModel.updateSearch("older")
        runCurrent()
        advanceTimeBy(150)
        runCurrent()
        viewModel.updateSearch("newer")
        runCurrent()
        advanceTimeBy(150)
        runCurrent()
        oldSummary.complete(listOf(paritySummary("Older private result", "900.00")))
        runCurrent()

        assertEquals("newer", viewModel.uiState.value.filteredSummary.single().categoryName)
        assertEquals("Trend", viewModel.uiState.value.trendSummary.single().categoryName)
        assertFalse(viewModel.uiState.value.isLoadingSummary)
        assertNull(viewModel.uiState.value.summaryError)
    }

    @Test
    fun familyChangeClearsSummariesAndRejectsLateResultsFromPreviousFamily() = runTest {
        val oldSummary = CompletableDeferred<List<ExpenseSummary>>()
        val workSummary = listOf(paritySummary("Work family", "20.00"))
        val repository = ParityExpenseRepository().apply {
            summaryAction = { request ->
                if (request.familyId == PARITY_HOME.id) withContext(NonCancellable) { oldSummary.await() }
                else workSummary
            }
        }
        val viewModel = ready(repository)
        viewModel.setDashboardActive(true)
        runCurrent()
        assertTrue(viewModel.uiState.value.isLoadingSummary)

        viewModel.selectFamily(PARITY_WORK)
        assertTrue(viewModel.uiState.value.filteredSummary.isEmpty())
        assertTrue(viewModel.uiState.value.trendSummary.isEmpty())
        runCurrent()
        viewModel.setDashboardActive(true)
        runCurrent()
        oldSummary.complete(listOf(paritySummary("Home private result", "900.00")))
        runCurrent()

        assertEquals(PARITY_WORK, viewModel.uiState.value.selectedFamily)
        assertEquals(workSummary, viewModel.uiState.value.filteredSummary)
        assertEquals(workSummary, viewModel.uiState.value.trendSummary)
        assertFalse(viewModel.uiState.value.isLoadingSummary)
    }

    @Test
    fun resetCancelsBothInFlightSummaryReadsAndClearsAlreadyLoadedPrivateData() = runTest {
        var cancelledReads = 0
        val repository = ParityExpenseRepository().apply {
            summaryAction = { listOf(paritySummary("Private family", "20.00")) }
        }
        val viewModel = ready(repository)
        viewModel.setDashboardActive(true)
        runCurrent()
        assertFalse(viewModel.uiState.value.filteredSummary.isEmpty())
        repository.summaryAction = {
            try {
                awaitCancellation()
            } finally {
                cancelledReads++
            }
        }
        viewModel.refreshDashboard()
        runCurrent()

        viewModel.reset()
        runCurrent()

        assertEquals(2, cancelledReads)
        assertNull(viewModel.uiState.value.selectedFamily)
        assertTrue(viewModel.uiState.value.families.isEmpty())
        assertTrue(viewModel.uiState.value.expenses.isEmpty())
        assertTrue(viewModel.uiState.value.filteredSummary.isEmpty())
        assertTrue(viewModel.uiState.value.trendSummary.isEmpty())
        assertFalse(viewModel.uiState.value.isLoadingSummary)
    }

    @Test
    fun lateSummaryFromPreviousSessionCannotEnterNewSessionForSameFamily() = runTest {
        val oldSummary = CompletableDeferred<List<ExpenseSummary>>()
        val newSummary = listOf(paritySummary("New signed in session", "30.00"))
        val repository = ParityExpenseRepository().apply {
            summaryAction = { withContext(NonCancellable) { oldSummary.await() } }
        }
        val viewModel = ready(repository)
        viewModel.setDashboardActive(true)
        runCurrent()
        viewModel.reset()
        repository.summaryAction = { newSummary }
        viewModel.startSession(listOf(PARITY_HOME, PARITY_WORK))
        runCurrent()
        viewModel.selectFamily(PARITY_HOME)
        runCurrent()
        viewModel.setDashboardActive(true)
        runCurrent()
        oldSummary.complete(listOf(paritySummary("Previous session private result", "900.00")))
        runCurrent()

        assertEquals(PARITY_HOME, viewModel.uiState.value.selectedFamily)
        assertEquals(newSummary, viewModel.uiState.value.filteredSummary)
        assertEquals(newSummary, viewModel.uiState.value.trendSummary)
        assertFalse(viewModel.uiState.value.isLoadingSummary)
    }

    private fun TestScope.ready(repository: ParityExpenseRepository): ExpensesViewModel =
        ExpensesViewModel(repository, today = { PARITY_TODAY }).also {
            it.startSession(listOf(PARITY_HOME, PARITY_WORK))
            runCurrent()
            it.selectFamily(PARITY_HOME)
            runCurrent()
        }
}

private data class ParityPageRequest(val familyId: Long, val cursor: String?, val filters: ExpenseFilters)
private data class ParitySummaryRequest(val familyId: Long, val filters: ExpenseFilters)

private class ParityExpenseRepository : ExpenseRepository {
    val pages = mutableListOf<ParityPageRequest>()
    val summaries = mutableListOf<ParitySummaryRequest>()
    var pageAction: suspend (ParityPageRequest) -> ExpensePage = { parityPage(parityExpense(1, it.familyId)) }
    var summaryAction: suspend (ParitySummaryRequest) -> List<ExpenseSummary> = { emptyList() }

    override suspend fun getFamilies() = listOf(PARITY_HOME, PARITY_WORK)

    override suspend fun getExpenses(familyId: Long, cursor: String?, filters: ExpenseFilters): ExpensePage {
        val request = ParityPageRequest(familyId, cursor, filters)
        pages += request
        return pageAction(request)
    }

    override suspend fun getExpenseSummary(familyId: Long, filters: ExpenseFilters): List<ExpenseSummary> {
        val request = ParitySummaryRequest(familyId, filters)
        summaries += request
        return summaryAction(request)
    }

    override suspend fun getExpense(familyId: Long, id: Long): Expense = error("Not used in these tests")
    override suspend fun updateExpense(familyId: Long, id: Long, input: NewExpense, version: Long): Expense = error("Not used in these tests")
    override suspend fun deleteExpense(familyId: Long, id: Long): Unit = error("Not used in these tests")
    override suspend fun updateCategoryColor(familyId: Long, id: Long, color: String): ExpenseCategory = error("Not used in these tests")
    override suspend fun deleteCategory(familyId: Long, id: Long): Unit = error("Not used in these tests")
    override suspend fun getCategories(familyId: Long) = listOf(ExpenseCategory(31, familyId, "Food"))
    override suspend fun createCategory(familyId: Long, name: String, color: String): ExpenseCategory =
        throw AssertionError("Parity read tests must not create categories.")
    override suspend fun createExpense(familyId: Long, input: NewExpense, idempotencyKey: String): Expense =
        throw AssertionError("Parity read tests must not create expenses.")
}

private fun parityExpense(id: Long, familyId: Long) = Expense(
    id, familyId, "Groceries", BigDecimal("1.00"), PARITY_TODAY, 31, "Food", null,
)

private fun parityPage(expense: Expense, cursor: String? = null, total: Int = 1) = ExpensePage(
    listOf(expense), cursor, total, BigDecimal(total), years = listOf(2026, 2024),
)

private fun paritySummary(name: String, amount: String) = ExpenseSummary(
    LocalDate.of(2026, 10, 1), 31, name, "#6b7280", BigDecimal(amount),
)

private val PARITY_TODAY = LocalDate.of(2026, 10, 29)
private val PARITY_HOME = AuthFamily(4, "Our home", "owner")
private val PARITY_WORK = AuthFamily(7, "Shared flat", "member")
