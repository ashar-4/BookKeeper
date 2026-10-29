package com.bookkeeper.android.ui.auth

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.MutableState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.espresso.Espresso.pressBackUnconditionally
import com.bookkeeper.android.data.auth.AuthFamily
import com.bookkeeper.android.data.auth.AuthRepository
import com.bookkeeper.android.data.auth.AuthSession
import com.bookkeeper.android.data.auth.AuthUser
import com.bookkeeper.android.data.expenses.Expense
import com.bookkeeper.android.data.expenses.ExpenseCategory
import com.bookkeeper.android.data.expenses.ExpenseFailure
import com.bookkeeper.android.data.expenses.ExpenseFailureReason
import com.bookkeeper.android.data.expenses.ExpenseFilters
import com.bookkeeper.android.data.expenses.ExpensePage
import com.bookkeeper.android.data.expenses.ExpenseRepository
import com.bookkeeper.android.data.expenses.ExpenseSummary
import com.bookkeeper.android.data.expenses.NewExpense
import com.bookkeeper.android.ui.categories.CategoriesViewModel
import com.bookkeeper.android.ui.expenses.ExpensesViewModel
import com.bookkeeper.android.ui.expenses.ExpensePeriod
import com.bookkeeper.android.ui.navigation.BookKeeperDeepLink
import com.bookkeeper.android.ui.navigation.BookKeeperDestination
import com.bookkeeper.android.ui.theme.BookKeeperTheme
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BookKeeperNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun selectingAndSwitchingFamiliesShowsOnlyTheirExpenses() {
        val repository = FakeExpenses()
        val auth = AuthViewModel(FakeAuth())
        val expenses = ExpensesViewModel(repository)
        startApp(auth, expenses)

        compose.onNodeWithTag("family_1").performScrollTo().performClick()
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag("expense_101"))
        compose.onNodeWithText("Shared groceries").assertIsDisplayed()
        compose.onNodeWithTag("expenses_back").performClick()
        compose.onNodeWithTag("family_2").performScrollTo().performClick()
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag("expense_102"))
        compose.onNodeWithText("Other family taxi").assertIsDisplayed()
        compose.onNodeWithText("Shared groceries").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(1L, 2L), repository.requestedFamilies) }
    }

    @Test
    fun latestFamiliesLoadEvenWhenSignInSnapshotHadNone() {
        val auth = AuthViewModel(FakeAuth(initialFamilies = emptyList()))
        val expenses = ExpensesViewModel(FakeExpenses())
        startApp(auth, expenses)

        compose.onNodeWithTag("family_1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("family_2").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun expiredExpenseSessionReturnsToSignInAndClearsFamilyData() {
        val repository = FakeExpenses().apply { expired = true }
        val auth = AuthViewModel(FakeAuth())
        val expenses = ExpensesViewModel(repository)
        startApp(auth, expenses)

        compose.onNodeWithTag("family_1").performScrollTo().performClick()

        compose.onNodeWithTag("sign_in_screen").assertIsDisplayed()
        compose.onNodeWithText("Your session has expired. Please sign in again.").assertIsDisplayed()
        compose.runOnIdle {
            assertNull(auth.uiState.value.session)
            assertNull(expenses.uiState.value.selectedFamily)
            assertTrue(expenses.uiState.value.expenses.isEmpty())
            assertTrue(expenses.uiState.value.families.isEmpty())
        }
    }

    @Test
    fun chartsShowFullSummaryTotalsRatherThanTheLoadedExpensePage() {
        val repository = FakeExpenses()
        val auth = AuthViewModel(FakeAuth())
        val expenses = ExpensesViewModel(repository)
        startApp(auth, expenses)
        compose.onNodeWithTag("family_1").performScrollTo().performClick()

        navigateTo("nav_charts")
        compose.waitUntil(timeoutMillis = 10_000) { expenses.uiState.value.filteredSummary.isNotEmpty() && !expenses.uiState.value.isLoadingSummary }
        compose.onNodeWithTag("dashboard").performScrollToNode(hasTestTag("dashboard_comparison"))
        compose.onNode(hasText("₹400.00") and hasAnyAncestor(hasTestTag("dashboard_comparison"))).assertIsDisplayed()
        compose.onNodeWithText("₹12.34").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(BigDecimal("12.34"), expenses.uiState.value.totalAmount)
            assertEquals(BigDecimal("400.00"), expenses.uiState.value.filteredSummary.fold(BigDecimal.ZERO) { total, row -> total + row.amount })
            assertEquals(2, repository.requestedSummaries.size)
            assertTrue(repository.requestedSummaries.all { it.familyId == 1L })
        }

        navigateTo("nav_expenses")
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag("expense_101"))
        compose.onNodeWithText("Shared groceries").assertIsDisplayed()
        compose.onNodeWithTag("dashboard").assertDoesNotExist()
    }

    @Test
    fun categoryFilterIsSharedByChartsAndLedgerAndClearResetsBothQueries() {
        val repository = FakeExpenses()
        val auth = AuthViewModel(FakeAuth())
        val expenses = ExpensesViewModel(repository)
        startApp(auth, expenses)
        compose.onNodeWithTag("family_1").performScrollTo().performClick()
        navigateTo("nav_charts")
        chooseGroceriesFilter()

        compose.waitUntil(timeoutMillis = 10_000) { expenses.uiState.value.filters.categoryId == 7L && !expenses.uiState.value.isLoadingSummary }
        compose.runOnIdle {
            assertTrue(expenses.uiState.value.filteredSummary.all { it.categoryId == 7L })
            assertTrue(repository.requestedSummaries.takeLast(2).all { it.filters.categoryId == 7L })
            assertEquals(7L, repository.requestedPages.last().filters.categoryId)
        }
        navigateTo("nav_expenses")
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag("filter_category"))
        compose.onNodeWithTag("filter_category").assertIsDisplayed()
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag("filter_clear"))
        compose.onNodeWithTag("filter_clear").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { expenses.uiState.value.filters.categoryId == null && !expenses.uiState.value.isLoadingExpenses }
        compose.runOnIdle { assertEquals(ExpenseFilters(), repository.requestedPages.last().filters) }

        navigateTo("nav_charts")
        compose.waitUntil(timeoutMillis = 10_000) { !expenses.uiState.value.isLoadingSummary && expenses.uiState.value.filteredSummary.size == 3 }
        compose.runOnIdle {
            assertEquals(ExpensePeriod.ALL, expenses.uiState.value.filters.period)
            assertTrue(repository.requestedSummaries.takeLast(2).all { it.filters.categoryId == null })
            assertTrue(repository.requestedSummaries.takeLast(2).any { it.filters == ExpenseFilters() })
        }
    }

    @Test
    fun switchingFamilyDiscardsItsChartsAndFiltersBeforeLoadingTheNextFamily() {
        val repository = FakeExpenses()
        val auth = AuthViewModel(FakeAuth())
        val expenses = ExpensesViewModel(repository)
        startApp(auth, expenses)
        compose.onNodeWithTag("family_1").performScrollTo().performClick()
        navigateTo("nav_charts")
        chooseGroceriesFilter()
        compose.waitUntil(timeoutMillis = 10_000) { !expenses.uiState.value.isLoadingSummary && expenses.uiState.value.filters.categoryId == 7L }

        compose.onNodeWithTag("expenses_back").performClick()
        compose.onNodeWithTag("dashboard").assertDoesNotExist()
        compose.onNodeWithTag("family_2").performScrollTo().performClick()
        compose.onNodeWithTag("expenses_list").assertIsDisplayed()
        compose.runOnIdle {
            assertNull(expenses.uiState.value.filters.categoryId)
            assertEquals(ExpensePeriod.DAY, expenses.uiState.value.filters.period)
            assertTrue(expenses.uiState.value.filteredSummary.isEmpty())
        }
        navigateTo("nav_charts")
        compose.waitUntil(timeoutMillis = 10_000) { !expenses.uiState.value.isLoadingSummary && expenses.uiState.value.filteredSummary.isNotEmpty() }
        compose.onNodeWithTag("dashboard").performScrollToNode(hasTestTag("dashboard_comparison"))
        compose.onNode(hasText("₹40.00") and hasAnyAncestor(hasTestTag("dashboard_comparison"))).assertIsDisplayed()
        compose.onNodeWithText("₹400.00").assertDoesNotExist()
        compose.runOnIdle {
            assertTrue(expenses.uiState.value.filteredSummary.all { it.categoryId == 27L })
            assertTrue(repository.requestedSummaries.takeLast(2).all { it.familyId == 2L })
        }
    }

    @Test
    fun pendingFamilyChartLinkWaitsForSignInThenOpensAnAuthorizedFamily() {
        val repository = FakeExpenses()
        val auth = AuthViewModel(FakeAuth())
        val expenses = ExpensesViewModel(repository)
        var handled = 0
        startApp(auth, expenses, BookKeeperDeepLink(2, BookKeeperDestination.CHARTS), signInImmediately = false) { handled++ }
        compose.onNodeWithTag("sign_in_screen").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(repository.requestedPages.isEmpty())
            assertTrue(repository.requestedSummaries.isEmpty())
            assertEquals(0, handled)
        }

        signIn(auth)
        compose.waitUntil(timeoutMillis = 10_000) { expenses.uiState.value.selectedFamily?.id == 2L && expenses.uiState.value.filteredSummary.isNotEmpty() }
        compose.onNodeWithTag("dashboard").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1, handled)
            assertTrue(repository.requestedPages.all { it.familyId == 2L })
            assertTrue(repository.requestedSummaries.all { it.familyId == 2L })
        }
    }

    @Test
    fun unauthorizedFamilyLinkReturnsToFamiliesWithoutRequestingItsData() {
        val repository = FakeExpenses()
        val auth = AuthViewModel(FakeAuth())
        val expenses = ExpensesViewModel(repository)
        var handled = 0
        startApp(auth, expenses, BookKeeperDeepLink(999, BookKeeperDestination.CHARTS)) { handled++ }

        compose.waitUntil(timeoutMillis = 10_000) { handled == 1 }
        compose.onNodeWithTag("account_screen").assertIsDisplayed()
        compose.onNodeWithTag("families_error").assertIsDisplayed()
        compose.onNodeWithTag("dashboard").assertDoesNotExist()
        compose.runOnIdle {
            assertNull(expenses.uiState.value.selectedFamily)
            assertTrue(repository.requestedPages.isEmpty())
            assertTrue(repository.requestedSummaries.isEmpty())
        }
    }

    @Test
    fun crossFamilyChartLinkWaitsForAnExpenseSaveThenOpensAfterConfirmation() {
        val saveGate = CompletableDeferred<Unit>()
        val repository = FakeExpenses().apply { pendingCreate = saveGate }
        val auth = AuthViewModel(FakeAuth())
        val expenses = ExpensesViewModel(repository)
        val pendingLink = mutableStateOf<BookKeeperDeepLink?>(null)
        var handled = 0
        startApp(auth, expenses, pendingLink = pendingLink) { handled++ }
        startPendingSave(expenses)

        compose.runOnIdle { pendingLink.value = BookKeeperDeepLink(2, BookKeeperDestination.CHARTS) }
        compose.waitForIdle()
        compose.onNodeWithTag("nav_charts").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(1L, expenses.uiState.value.selectedFamily?.id)
            assertTrue(expenses.uiState.value.form?.isSaving == true)
            assertEquals(0, handled)
            assertTrue(repository.requestedPages.none { it.familyId == 2L })
            saveGate.complete(Unit)
        }

        compose.waitUntil(timeoutMillis = 10_000) { expenses.uiState.value.selectedFamily?.id == 2L && expenses.uiState.value.filteredSummary.isNotEmpty() }
        compose.onNodeWithTag("dashboard").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1, handled)
            assertNull(pendingLink.value)
            assertEquals(listOf(1L), repository.createdFamilies)
            assertTrue(repository.requestedSummaries.all { it.familyId == 2L })
        }
    }

    @Test
    fun unauthorizedFamilyLinkIsNotConsumedUntilTheExpenseSaveFinishes() {
        val saveGate = CompletableDeferred<Unit>()
        val repository = FakeExpenses().apply { pendingCreate = saveGate }
        val auth = AuthViewModel(FakeAuth())
        val expenses = ExpensesViewModel(repository)
        val pendingLink = mutableStateOf<BookKeeperDeepLink?>(null)
        var handled = 0
        startApp(auth, expenses, pendingLink = pendingLink) { handled++ }
        startPendingSave(expenses)

        compose.runOnIdle { pendingLink.value = BookKeeperDeepLink(999, BookKeeperDestination.CHARTS) }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(1L, expenses.uiState.value.selectedFamily?.id)
            assertTrue(expenses.uiState.value.form?.isSaving == true)
            assertEquals(0, handled)
            assertEquals(999L, pendingLink.value?.familyId)
            saveGate.complete(Unit)
        }

        compose.waitUntil(timeoutMillis = 10_000) { handled == 1 }
        compose.onNodeWithTag("account_screen").assertIsDisplayed()
        compose.onNodeWithTag("families_error").assertIsDisplayed()
        compose.runOnIdle {
            assertNull(expenses.uiState.value.selectedFamily)
            assertNull(pendingLink.value)
            assertEquals(listOf(1L), repository.createdFamilies)
            assertTrue(repository.requestedPages.all { it.familyId == 1L })
            assertTrue(repository.requestedSummaries.isEmpty())
        }
    }

    @Test
    fun hardwareBackFromAddExpenseClosesTheFormAndReturnsToTheLedger() {
        val repository = FakeExpenses()
        val auth = AuthViewModel(FakeAuth())
        val expenses = ExpensesViewModel(repository)
        startApp(auth, expenses)
        compose.onNodeWithTag("family_1").performScrollTo().performClick()
        navigateTo("nav_add")
        compose.onNodeWithTag("expense_form").assertIsDisplayed()

        pressBackUnconditionally()
        compose.waitForIdle()

        compose.waitUntil(timeoutMillis = 10_000) { expenses.uiState.value.form == null }
        compose.onNodeWithTag("expenses_list").assertIsDisplayed()
        compose.onNodeWithTag("account_screen").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1L, expenses.uiState.value.selectedFamily?.id)
            assertTrue(repository.createdFamilies.isEmpty())
        }
    }

    @Test
    fun hardwareBackDoesNotDismissUnconfirmedSave() {
        val saveGate = CompletableDeferred<Unit>()
        val repository = FakeExpenses().apply { pendingCreate = saveGate }
        val auth = AuthViewModel(FakeAuth())
        val expenses = ExpensesViewModel(repository)
        startApp(auth, expenses)
        startPendingSave(expenses)

        pressBackUnconditionally()
        compose.waitForIdle()

        compose.onNodeWithTag("expense_form").assertIsDisplayed()
        compose.onNodeWithTag("nav_expenses").assertIsNotEnabled()
        compose.onNodeWithTag("account_screen").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1L, expenses.uiState.value.selectedFamily?.id)
            assertTrue(expenses.uiState.value.form?.isSaving == true)
            assertEquals("Pending save fixture", expenses.uiState.value.form?.description)
            saveGate.complete(Unit)
        }

        compose.waitUntil(timeoutMillis = 10_000) { expenses.uiState.value.form == null }
        compose.onNodeWithTag("expenses_list").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1L, expenses.uiState.value.selectedFamily?.id)
            assertEquals(listOf(1L), repository.createdFamilies)
        }
    }

    @Test
    fun deletingACategoryInManagementClearsTheSharedFilterAndExpensePicker() {
        val repository = FakeExpenses()
        val auth = AuthViewModel(FakeAuth())
        val expenses = ExpensesViewModel(repository)
        val categories = CategoriesViewModel(repository)
        startApp(auth, expenses, categories = categories)
        compose.onNodeWithTag("family_1").performScrollTo().performClick()
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag("filter_category"))
        compose.onNodeWithTag("filter_category").performClick()
        compose.onNode(hasText("Groceries") and hasAnyAncestor(isPopup())).performClick()
        compose.waitUntil(timeoutMillis = 10_000) { expenses.uiState.value.filters.categoryId == 7L && !expenses.uiState.value.isLoadingExpenses }

        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag("manage_categories"))
        navigateTo("manage_categories")
        compose.onNodeWithTag("categories_screen").performScrollToNode(hasTestTag("category_delete_7"))
        compose.onNodeWithTag("category_delete_7").performClick()
        compose.onNodeWithTag("categories_confirm_delete").performClick()
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 10_000) {
            !expenses.uiState.value.isLoadingCategories && expenses.uiState.value.categories.map { it.id } == listOf(8L) &&
                expenses.uiState.value.filters.categoryId == null
        }
        compose.runOnIdle {
            assertEquals(listOf(1L to 7L), repository.deletedCategories)
            assertEquals(listOf(8L), categories.uiState.value.categories.map { it.id })
        }

        compose.onNodeWithTag("categories_screen").performScrollToNode(hasTestTag("categories_back"))
        navigateTo("categories_back")
        compose.onNodeWithTag("expenses_list").assertIsDisplayed()
        navigateTo("nav_add")
        compose.waitUntil(timeoutMillis = 10_000) { !expenses.uiState.value.isLoadingCategories }
        compose.runOnIdle {
            assertNull(expenses.uiState.value.form?.categoryId)
            assertTrue(expenses.uiState.value.categories.none { it.id == 7L })
        }
        compose.onNodeWithTag("expense_category").performScrollTo().performClick()
        compose.onNode(hasText("Transport") and hasAnyAncestor(isPopup())).assertIsDisplayed()
        compose.onNode(hasText("Groceries") and hasAnyAncestor(isPopup())).assertDoesNotExist()
    }

    @Test
    fun expiredCategoryManagementSessionReturnsToSignInAndClearsAllPrivateData() {
        val repository = FakeExpenses()
        val auth = AuthViewModel(FakeAuth())
        val expenses = ExpensesViewModel(repository)
        val categories = CategoriesViewModel(repository)
        startApp(auth, expenses, categories = categories)
        compose.onNodeWithTag("family_1").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 10_000) { !expenses.uiState.value.isLoadingCategories && expenses.uiState.value.categories.isNotEmpty() }
        compose.runOnIdle { repository.categorySessionExpired = true }

        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag("manage_categories"))
        navigateTo("manage_categories")
        compose.waitUntil(timeoutMillis = 10_000) { auth.uiState.value.session == null }
        compose.onNodeWithTag("sign_in_screen").assertIsDisplayed()
        compose.onNodeWithTag("categories_screen").assertDoesNotExist()
        compose.runOnIdle {
            assertNull(expenses.uiState.value.selectedFamily)
            assertTrue(expenses.uiState.value.expenses.isEmpty())
            assertTrue(expenses.uiState.value.categories.isEmpty())
            assertTrue(expenses.uiState.value.families.isEmpty())
            assertNull(categories.uiState.value.familyId)
            assertTrue(categories.uiState.value.categories.isEmpty())
            assertEquals("", categories.uiState.value.draftName)
        }
    }

    private fun navigateTo(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        // Navigation effects start summary reads on the next Compose frame. Complete
        // the transition before polling repository state on the software emulator.
        compose.waitForIdle()
    }

    private fun startPendingSave(expenses: ExpensesViewModel) {
        compose.onNodeWithTag("family_1").performScrollTo().performClick()
        navigateTo("nav_add")
        compose.runOnIdle {
            expenses.updateDescription("Pending save fixture")
            expenses.updateAmount("25.00")
            expenses.saveExpense()
        }
        compose.waitUntil(timeoutMillis = 10_000) { expenses.uiState.value.form?.isSaving == true }
    }

    private fun chooseGroceriesFilter() {
        compose.onNodeWithTag("dashboard").performScrollToNode(hasTestTag("filter_category"))
        compose.onNodeWithTag("filter_category").performClick()
        compose.onNode(hasText("Groceries") and hasAnyAncestor(isPopup())).performClick()
    }

    private fun startApp(
        auth: AuthViewModel,
        expenses: ExpensesViewModel,
        deepLink: BookKeeperDeepLink? = null,
        signInImmediately: Boolean = true,
        pendingLink: MutableState<BookKeeperDeepLink?> = mutableStateOf(deepLink),
        categories: CategoriesViewModel? = null,
        onHandled: () -> Unit = {},
    ) {
        compose.setContent {
            BookKeeperTheme {
                BookKeeperApp(auth, expenses, pendingDeepLink = pendingLink.value, categoriesViewModel = categories, onDeepLinkHandled = {
                    pendingLink.value = null
                    onHandled()
                })
            }
        }
        if (signInImmediately) signIn(auth)
    }

    private fun signIn(auth: AuthViewModel) {
        compose.runOnIdle {
            auth.updateEmail("member@example.test")
            auth.updatePassword("fixture-password")
            auth.signIn()
        }
    }

    private class FakeAuth(private val initialFamilies: List<AuthFamily> = FAMILIES) : AuthRepository {
        override suspend fun signIn(email: String, password: String) =
            AuthSession(AuthUser(7, email), initialFamilies)
        override suspend fun signOut() = Unit
    }

    private class FakeExpenses : ExpenseRepository {
        var expired = false
        var categorySessionExpired = false
        val categoriesByFamily = mutableMapOf(
            1L to mutableListOf(ExpenseCategory(7, 1, "Groceries"), ExpenseCategory(8, 1, "Transport")),
            2L to mutableListOf(ExpenseCategory(27, 2, "Other family bills")),
        )
        val deletedCategories = mutableListOf<Pair<Long, Long>>()
        val requestedFamilies = mutableListOf<Long>()
        val requestedPages = mutableListOf<ReadRequest>()
        val requestedSummaries = mutableListOf<ReadRequest>()
        val createdFamilies = mutableListOf<Long>()
        var pendingCreate: CompletableDeferred<Unit>? = null
        override suspend fun getFamilies() = FAMILIES
        override suspend fun getExpense(familyId: Long, id: Long): Expense = error("Not used in these tests")
        override suspend fun updateExpense(familyId: Long, id: Long, input: NewExpense, version: Long): Expense = error("Not used in these tests")
        override suspend fun deleteExpense(familyId: Long, id: Long): Unit = error("Not used in these tests")
        override suspend fun updateCategoryColor(familyId: Long, id: Long, color: String): ExpenseCategory {
            val categories = categoriesByFamily.getValue(familyId)
            val updated = categories.single { it.id == id }.copy(color = color)
            categories.removeAll { it.id == id }
            categories += updated
            return updated
        }
        override suspend fun deleteCategory(familyId: Long, id: Long) {
            deletedCategories += familyId to id
            categoriesByFamily.getValue(familyId).removeAll { it.id == id }
        }
        override suspend fun getCategories(familyId: Long): List<ExpenseCategory> {
            if (categorySessionExpired) throw ExpenseFailure(ExpenseFailureReason.UNAUTHENTICATED)
            return categoriesByFamily[familyId]?.toList().orEmpty()
        }
        override suspend fun createCategory(familyId: Long, name: String, color: String): ExpenseCategory {
            val id = (categoriesByFamily.values.flatten().maxOfOrNull { it.id } ?: 0L) + 1
            val created = ExpenseCategory(id, familyId, name, color)
            categoriesByFamily.getOrPut(familyId) { mutableListOf() } += created
            return created
        }
        override suspend fun getExpenses(familyId: Long, cursor: String?, filters: ExpenseFilters): ExpensePage {
            requestedFamilies += familyId
            requestedPages += ReadRequest(familyId, filters)
            if (expired) throw ExpenseFailure(ExpenseFailureReason.UNAUTHENTICATED)
            val item = Expense(
                id = 100 + familyId,
                familyId = familyId,
                description = if (familyId == 1L) "Shared groceries" else "Other family taxi",
                amount = BigDecimal("12.34"), date = TODAY,
                categoryId = null, categoryName = null, notes = null,
            )
            return ExpensePage(listOf(item), null, 1, item.amount)
        }
        override suspend fun getExpenseSummary(familyId: Long, filters: ExpenseFilters): List<ExpenseSummary> {
            requestedSummaries += ReadRequest(familyId, filters)
            if (expired) throw ExpenseFailure(ExpenseFailureReason.UNAUTHENTICATED)
            val rows = if (familyId == 1L) listOf(
                ExpenseSummary(TODAY, 7, "Groceries", "#22c55e", BigDecimal("300.00")),
                ExpenseSummary(TODAY.minusMonths(1), 7, "Groceries", "#22c55e", BigDecimal("200.00")),
                ExpenseSummary(TODAY, 8, "Transport", "#6366f1", BigDecimal("100.00")),
            ) else listOf(
                ExpenseSummary(TODAY, 27, "Other family bills", "#6366f1", BigDecimal("40.00")),
                ExpenseSummary(TODAY.minusMonths(1), 27, "Other family bills", "#6366f1", BigDecimal("10.00")),
            )
            val from = filters.from
            val to = filters.toExclusive
            return rows.filter { row ->
                (filters.categoryId == null || row.categoryId == filters.categoryId) &&
                    (from == null || !row.date.isBefore(from)) &&
                    (to == null || row.date.isBefore(to))
            }
        }
        override suspend fun createExpense(familyId: Long, input: NewExpense, idempotencyKey: String): Expense {
            val gate = checkNotNull(pendingCreate) { "Unexpected expense creation in navigation tests" }
            createdFamilies += familyId
            gate.await()
            return Expense(
                id = 900 + familyId, familyId = familyId, description = input.description,
                amount = input.amount, date = input.date, categoryId = input.categoryId,
                categoryName = null, notes = input.notes,
            )
        }
    }

    private data class ReadRequest(val familyId: Long, val filters: ExpenseFilters)

    companion object {
        private val TODAY = LocalDate.now()
        private val FAMILIES = listOf(AuthFamily(1, "Our family", "owner"), AuthFamily(2, "Other family", "member"))
    }
}
