package com.bookkeeper.android.ui.expenses

import com.bookkeeper.android.data.auth.AuthFamily
import com.bookkeeper.android.data.expenses.Expense
import com.bookkeeper.android.data.expenses.ExpenseCategory
import com.bookkeeper.android.data.expenses.ExpenseFailure
import com.bookkeeper.android.data.expenses.ExpenseFailureReason
import com.bookkeeper.android.data.expenses.ExpenseFilters
import com.bookkeeper.android.data.expenses.ExpensePage
import com.bookkeeper.android.data.expenses.ExpenseRepository
import com.bookkeeper.android.data.expenses.ExpenseSummary
import com.bookkeeper.android.data.expenses.NewExpense
import com.bookkeeper.android.ui.auth.MainDispatcherRule
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.TestScope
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
class ExpensesViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    @Test fun fetchesFamiliesCreatedOnWebsiteAndDoesNotCreateOneAutomatically() = runTest {
        val repository = FakeExpenseRepository()
        val viewModel = ExpensesViewModel(repository)
        viewModel.startSession(emptyList())
        assertTrue(viewModel.uiState.value.isLoadingFamilies)
        runCurrent()
        assertEquals(FAMILIES, viewModel.uiState.value.families)
        assertNull(viewModel.uiState.value.selectedFamily)
        assertTrue(repository.pages.isEmpty())
        assertTrue(repository.creates.isEmpty())
    }

    @Test fun repeatedSessionStartRetainsSelectionAndUnsubmittedFormAcrossActivityRecreation() = runTest {
        val repository = FakeExpenseRepository()
        val viewModel = ready(repository)
        viewModel.openAddExpense()
        viewModel.updateDescription("Groceries")

        viewModel.startSession(emptyList())
        runCurrent()

        assertEquals(HOME, viewModel.uiState.value.selectedFamily)
        assertEquals("Groceries", viewModel.uiState.value.form?.description)
        assertEquals(1, repository.familyCalls)
    }

    @Test fun changingFamilyImmediatelyClearsPreviousDataAndIgnoresLateUncooperativeResponse() = runTest {
        val oldResponse = CompletableDeferred<ExpensePage>()
        val repository = FakeExpenseRepository().apply {
            pageAction = { familyId, _ ->
                if (familyId == HOME.id) withContext(NonCancellable) { oldResponse.await() }
                else page(expense(52, WORK.id))
            }
        }
        val viewModel = ExpensesViewModel(repository)
        viewModel.startSession(FAMILIES)
        runCurrent()
        viewModel.selectFamily(HOME)
        runCurrent()
        viewModel.selectFamily(WORK)
        assertTrue(viewModel.uiState.value.expenses.isEmpty())
        assertTrue(viewModel.uiState.value.categories.isEmpty())
        runCurrent()
        oldResponse.complete(page(expense(41, HOME.id)))
        runCurrent()

        assertEquals(WORK, viewModel.uiState.value.selectedFamily)
        assertEquals(listOf(52L), viewModel.uiState.value.expenses.map { it.id })
        assertTrue(viewModel.uiState.value.categories.all { it.familyId == WORK.id })
    }

    @Test fun resetIgnoresLateFamilyFetchFromPreviousUser() = runTest {
        val response = CompletableDeferred<List<AuthFamily>>()
        val repository = FakeExpenseRepository().apply {
            familiesAction = { withContext(NonCancellable) { response.await() } }
        }
        val viewModel = ExpensesViewModel(repository)
        viewModel.startSession(FAMILIES)
        runCurrent()
        viewModel.reset()
        repository.familiesAction = { emptyList() }
        viewModel.startSession(emptyList())
        runCurrent()
        response.complete(FAMILIES)
        runCurrent()

        assertEquals(ExpenseUiState(hasLoadedFamilies = true), viewModel.uiState.value)
    }

    @Test fun resetClearsPrivateDataAndIgnoresLateSaveSuccess() = runTest {
        val response = CompletableDeferred<Expense>()
        val repository = FakeExpenseRepository().apply {
            createAction = { _, _, _ -> withContext(NonCancellable) { response.await() } }
        }
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.saveExpense()
        runCurrent()
        viewModel.reset()
        response.complete(expense(88, HOME.id))
        runCurrent()

        assertEquals(ExpenseUiState(), viewModel.uiState.value)
        // The session's initial page and the date/category duplicate preflight both completed.
        assertEquals(2, repository.pages.size)
        assertEquals(ExpenseFilters(categoryId = 31, from = TODAY, toExclusive = TODAY.plusDays(1)), repository.pageFilters.last())
    }

    @Test fun paginationDeduplicatesRowsAndPreservesLoadedDataOnRefreshFailure() = runTest {
        val repository = FakeExpenseRepository().apply {
            pageAction = { familyId, cursor ->
                if (cursor == null) page(expense(3, familyId), expense(2, familyId), cursor = "page-two", total = 3)
                else page(expense(2, familyId), expense(1, familyId), total = 3)
            }
        }
        val viewModel = ready(repository)
        viewModel.loadMoreExpenses()
        viewModel.loadMoreExpenses()
        runCurrent()
        assertEquals(listOf(3L, 2L, 1L), viewModel.uiState.value.expenses.map { it.id })
        assertEquals(listOf(HOME.id to null, HOME.id to "page-two"), repository.pages)
        assertNull(viewModel.uiState.value.nextCursor)
        assertEquals(3, viewModel.uiState.value.total)

        repository.pageAction = { _, _ -> throw ExpenseFailure(ExpenseFailureReason.NETWORK) }
        viewModel.refreshExpenses()
        runCurrent()
        assertEquals(listOf(3L, 2L, 1L), viewModel.uiState.value.expenses.map { it.id })
        assertEquals(ExpenseUiError.NETWORK, viewModel.uiState.value.expenseError)
        assertFalse(viewModel.uiState.value.isLoadingExpenses)
    }

    @Test fun refreshSupersedesLateLoadMoreResponseWithinSameFamily() = runTest {
        val moreResponse = CompletableDeferred<ExpensePage>()
        val repository = FakeExpenseRepository().apply {
            pageAction = { familyId, cursor ->
                if (cursor != null) withContext(NonCancellable) { moreResponse.await() }
                else page(expense(3, familyId), cursor = "next")
            }
        }
        val viewModel = ready(repository)
        viewModel.loadMoreExpenses()
        runCurrent()
        repository.pageAction = { familyId, _ -> page(expense(9, familyId)) }
        viewModel.refreshExpenses()
        runCurrent()
        moreResponse.complete(page(expense(1, HOME.id)))
        runCurrent()

        assertEquals(listOf(9L), viewModel.uiState.value.expenses.map { it.id })
        assertNull(viewModel.uiState.value.nextCursor)
        assertFalse(viewModel.uiState.value.isLoadingMore)
    }

    @Test fun forbiddenResponseClearsFamilyPrivateDataAndMembership() = runTest {
        val repository = FakeExpenseRepository()
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        repository.pageAction = { _, _ -> throw ExpenseFailure(ExpenseFailureReason.FORBIDDEN) }
        viewModel.refreshExpenses()
        runCurrent()

        assertNull(viewModel.uiState.value.selectedFamily)
        assertTrue(viewModel.uiState.value.expenses.isEmpty())
        assertTrue(viewModel.uiState.value.categories.isEmpty())
        assertNull(viewModel.uiState.value.form)
        assertEquals(listOf(WORK), viewModel.uiState.value.families)
        assertEquals(ExpenseUiError.ACCESS_LOST, viewModel.uiState.value.familiesError)
    }

    @Test fun unauthorizedSaveExpiresSessionAndClearsAllPrivateData() = runTest {
        val repository = FakeExpenseRepository().apply {
            createAction = { _, _, _ -> throw ExpenseFailure(ExpenseFailureReason.UNAUTHENTICATED) }
        }
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.saveExpense()
        runCurrent()
        assertEquals(ExpenseUiState(sessionExpired = true), viewModel.uiState.value)
    }

    @Test fun refreshFamiliesRevokesSelectionIfMembershipRemoved() = runTest {
        val repository = FakeExpenseRepository()
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        repository.familiesAction = { listOf(WORK) }
        viewModel.refreshFamilies()
        runCurrent()
        assertNull(viewModel.uiState.value.selectedFamily)
        assertTrue(viewModel.uiState.value.expenses.isEmpty())
        assertNull(viewModel.uiState.value.form)
        assertEquals(ExpenseUiError.ACCESS_LOST, viewModel.uiState.value.familiesError)
    }

    @Test fun invalidAmountsAndDatesNeverCallCreate() = runTest {
        val repository = FakeExpenseRepository()
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        for (invalid in listOf("", "0", "-2", "1.001", "NaN", "Infinity", "1e2", "10000000000.01", "1,000")) {
            viewModel.updateAmount(invalid)
            viewModel.saveExpense()
            assertEquals(invalid, ExpenseUiError.AMOUNT_INVALID, viewModel.uiState.value.form?.error)
        }
        viewModel.updateAmount("12.50")
        for (invalid in listOf("2026-02-29", "2026-13-01", "2026-1-01", "2026-01-01T00:00:00Z", " 2026-01-01")) {
            viewModel.updateDate(invalid)
            viewModel.saveExpense()
            assertEquals(invalid, ExpenseUiError.DATE_INVALID, viewModel.uiState.value.form?.error)
        }
        runCurrent()
        assertTrue(repository.creates.isEmpty())
    }

    @Test fun descriptionAndNotesLimitsAreValidatedLocally() = runTest {
        val repository = FakeExpenseRepository()
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.updateDescription("   ")
        viewModel.saveExpense()
        assertEquals(ExpenseUiError.DESCRIPTION_REQUIRED, viewModel.uiState.value.form?.error)
        viewModel.updateDescription("x".repeat(1001))
        viewModel.saveExpense()
        assertEquals(ExpenseUiError.DESCRIPTION_TOO_LONG, viewModel.uiState.value.form?.error)
        viewModel.updateDescription("x".repeat(1000))
        viewModel.updateNotes("x".repeat(4001))
        viewModel.saveExpense()
        assertEquals(ExpenseUiError.NOTES_TOO_LONG, viewModel.uiState.value.form?.error)
        runCurrent()
        assertTrue(repository.creates.isEmpty())
    }

    @Test fun acceptsBoundaryAmountTextLengthsAndValidLeapDay() = runTest {
        val repository = FakeExpenseRepository()
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.updateDescription("x".repeat(1000))
        viewModel.updateNotes("x".repeat(4000))
        viewModel.updateAmount("10000000000")
        viewModel.updateDate("2028-02-29")
        viewModel.saveExpense()
        runCurrent()

        val input = repository.creates.single().input
        assertEquals(BigDecimal("10000000000"), input.amount)
        assertEquals(LocalDate.of(2028, 2, 29), input.date)
        assertEquals(1000, input.description.length)
        assertEquals(4000, input.notes!!.length)
    }

    @Test fun successfulSaveUsesExactDecimalAndLocalDateAndRefreshesFirstPage() = runTest {
        val repository = FakeExpenseRepository()
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        assertEquals("2026-10-29", viewModel.uiState.value.form?.date)
        viewModel.updateDescription("  Weekly groceries  ")
        viewModel.selectCategory(31)
        viewModel.updateNotes("  Keep note spacing  ")
        viewModel.saveExpense()
        runCurrent()

        val request = repository.creates.single()
        assertEquals(HOME.id, request.familyId)
        assertEquals(NewExpense("Weekly groceries", BigDecimal("12.50"), TODAY, 31, "  Keep note spacing  "), request.input)
        assertTrue(request.key.isNotBlank())
        assertNull(viewModel.uiState.value.form)
        assertEquals(ExpenseUiNotice.EXPENSE_SAVED, viewModel.uiState.value.notice)
        assertEquals(listOf(HOME.id to null, HOME.id to null, HOME.id to null), repository.pages)
        assertEquals(ExpenseFilters(categoryId = 31, from = TODAY, toExclusive = TODAY.plusDays(1)), repository.pageFilters[1])
    }

    @Test fun doubleTapCannotEnqueueTwoWritesAndFieldsNavigationAreFrozenWhileSaving() = runTest {
        val response = CompletableDeferred<Expense>()
        val repository = FakeExpenseRepository().apply { createAction = { _, _, _ -> response.await() } }
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.saveExpense()
        viewModel.saveExpense()
        viewModel.updateAmount("900")
        viewModel.closeAddExpense()
        viewModel.backToFamilies()
        viewModel.selectFamily(WORK)
        runCurrent()

        assertEquals(1, repository.creates.size)
        assertTrue(viewModel.uiState.value.form!!.isSaving)
        assertEquals("12.50", viewModel.uiState.value.form?.amount)
        assertEquals(HOME, viewModel.uiState.value.selectedFamily)
        response.complete(expense(88, HOME.id))
        runCurrent()
    }

    @Test fun ambiguousSaveRetriesReuseSameImmutablePayloadAndIdempotencyKey() = runTest {
        for (reason in listOf(ExpenseFailureReason.NETWORK, ExpenseFailureReason.SERVER, ExpenseFailureReason.INVALID_RESPONSE)) {
            val repository = FakeExpenseRepository().apply {
                createAction = { _, _, _ -> throw ExpenseFailure(reason) }
            }
            val viewModel = ready(repository)
            fillValidForm(viewModel)
            viewModel.saveExpense()
            runCurrent()
            assertTrue(viewModel.uiState.value.form!!.uncertainOutcome)
            assertEquals(ExpenseUiError.SAVE_UNCERTAIN, viewModel.uiState.value.form?.error)

            viewModel.updateDescription("Different expense")
            viewModel.updateAmount("900")
            viewModel.selectCategory(null)
            viewModel.closeAddExpense()
            viewModel.backToFamilies()
            viewModel.selectFamily(WORK)
            repository.createAction = { familyId, _, _ -> expense(88, familyId) }
            viewModel.saveExpense()
            runCurrent()

            assertEquals(repository.creates[0], repository.creates[1])
            assertEquals(HOME, viewModel.uiState.value.selectedFamily)
            assertNull(viewModel.uiState.value.form)
            assertEquals(ExpenseUiNotice.EXPENSE_SAVED, viewModel.uiState.value.notice)
        }
    }

    @Test fun activeSaveCancellationAlsoRetainsKeyForSafeRetry() = runTest {
        val repository = FakeExpenseRepository().apply {
            createAction = { _, _, _ -> throw CancellationException("transport canceled") }
        }
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.saveExpense()
        runCurrent()
        assertTrue(viewModel.uiState.value.form!!.uncertainOutcome)
        repository.createAction = { familyId, _, _ -> expense(88, familyId) }
        viewModel.saveExpense()
        runCurrent()
        assertEquals(repository.creates[0], repository.creates[1])
        assertNull(viewModel.uiState.value.form)
    }

    @Test fun definitiveValidationFailureUnlocksFieldsAndNewAttemptGetsNewKey() = runTest {
        val repository = FakeExpenseRepository().apply {
            createAction = { _, _, _ -> throw ExpenseFailure(ExpenseFailureReason.VALIDATION) }
        }
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.saveExpense()
        runCurrent()
        assertFalse(viewModel.uiState.value.form!!.uncertainOutcome)
        assertEquals(ExpenseUiError.VALIDATION, viewModel.uiState.value.form?.error)
        viewModel.updateAmount("18.00")
        repository.createAction = { familyId, _, _ -> expense(88, familyId) }
        viewModel.saveExpense()
        runCurrent()
        assertTrue(repository.creates[0].key != repository.creates[1].key)
        assertEquals(BigDecimal("18.00"), repository.creates[1].input.amount)
    }

    @Test fun confirmedSaveRemainsSuccessfulIfSubsequentReadFails() = runTest {
        val repository = FakeExpenseRepository()
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        repository.createAction = { familyId, _, _ ->
            // The duplicate lookup succeeds; only the read after the confirmed POST fails.
            repository.pageAction = { _, _ -> throw ExpenseFailure(ExpenseFailureReason.NETWORK) }
            expense(88, familyId)
        }
        viewModel.saveExpense()
        runCurrent()

        assertNull(viewModel.uiState.value.form)
        assertEquals(ExpenseUiNotice.EXPENSE_SAVED, viewModel.uiState.value.notice)
        assertEquals(ExpenseUiError.NETWORK, viewModel.uiState.value.expenseError)
        assertFalse(viewModel.uiState.value.expenses.isEmpty())
    }

    @Test fun categoriesFromAnotherFamilyCannotEnterFormAndCategoryFailureAllowsUncategorized() = runTest {
        val repository = FakeExpenseRepository().apply {
            categoryAction = { listOf(ExpenseCategory(99, WORK.id, "Foreign")) }
        }
        val viewModel = ready(repository)
        assertTrue(viewModel.uiState.value.categories.isEmpty())
        assertEquals(ExpenseUiError.INVALID_RESPONSE, viewModel.uiState.value.categoryError)
        fillValidForm(viewModel)
        // Saving without a category is valid; use a different amount from the existing row.
        viewModel.updateAmount("18.00")
        viewModel.selectCategory(99)
        assertNull(viewModel.uiState.value.form?.categoryId)
        viewModel.saveExpense()
        runCurrent()
        assertNull(repository.creates.single().input.categoryId)
        assertEquals(ExpenseUiNotice.EXPENSE_SAVED, viewModel.uiState.value.notice)
    }

    @Test fun rejectsExpensePageFromWrongFamilyWithoutDisplayingIt() = runTest {
        val repository = FakeExpenseRepository().apply { pageAction = { _, _ -> page(expense(99, WORK.id)) } }
        val viewModel = ready(repository)
        assertTrue(viewModel.uiState.value.expenses.isEmpty())
        assertEquals(ExpenseUiError.INVALID_RESPONSE, viewModel.uiState.value.expenseError)
    }

    @Test fun openingFormAndRefreshingCategoriesLoadsWebChangesWithoutLosingDraft() = runTest {
        val repository = FakeExpenseRepository()
        val viewModel = ready(repository)
        val webCategory = ExpenseCategory(44, HOME.id, "Travel")
        repository.categoryAction = { listOf(webCategory) }
        fillValidForm(viewModel)
        viewModel.updateNotes("Keep this draft")
        runCurrent()

        assertEquals(listOf(webCategory), viewModel.uiState.value.categories)
        assertEquals(2, repository.categoryCalls.size)
        viewModel.selectCategory(webCategory.id)
        repository.categoryAction = { listOf(webCategory, ExpenseCategory(45, HOME.id, "Bills")) }
        viewModel.refreshCategories()
        runCurrent()

        assertEquals("Groceries", viewModel.uiState.value.form?.description)
        assertEquals("12.50", viewModel.uiState.value.form?.amount)
        assertEquals("Keep this draft", viewModel.uiState.value.form?.notes)
        assertEquals(webCategory.id, viewModel.uiState.value.form?.categoryId)
        assertEquals(2, viewModel.uiState.value.categories.size)
    }

    @Test fun categoryNameIsValidatedBeforeAnyWrite() = runTest {
        val repository = FakeExpenseRepository()
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.updateCategoryName("   ")
        viewModel.createCategory()
        assertEquals(ExpenseUiError.CATEGORY_NAME_REQUIRED, viewModel.uiState.value.categoryCreationError)
        viewModel.updateCategoryName("x".repeat(1001))
        viewModel.createCategory()
        assertEquals(ExpenseUiError.CATEGORY_NAME_TOO_LONG, viewModel.uiState.value.categoryCreationError)
        runCurrent()
        assertTrue(repository.categoryCreates.isEmpty())
    }

    @Test fun categoryNameLengthLimitAppliesAfterTrimming() = runTest {
        val repository = FakeExpenseRepository()
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        val name = "x".repeat(1000)
        viewModel.updateCategoryName("  $name  ")
        viewModel.createCategory()
        runCurrent()
        assertEquals(listOf(HOME.id to name), repository.categoryCreates)
        assertNull(viewModel.uiState.value.categoryCreationError)
    }

    @Test fun exactExistingCategoryNameIsReusedButCaseDistinctNameIsCreated() = runTest {
        val repository = FakeExpenseRepository()
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.updateCategoryName("  Food  ")
        viewModel.createCategory()
        assertEquals(31L, viewModel.uiState.value.form?.categoryId)
        assertTrue(repository.categoryCreates.isEmpty())

        viewModel.updateCategoryName("  food  ")
        viewModel.createCategory()
        runCurrent()
        assertEquals(listOf(HOME.id to "food"), repository.categoryCreates)
        assertEquals("food", viewModel.uiState.value.categories.find { it.id == viewModel.uiState.value.form?.categoryId }?.name)
        assertEquals("", viewModel.uiState.value.categoryName)
    }

    @Test fun createdCategoryIsSelectedAndAllExpenseDraftFieldsArePreserved() = runTest {
        val repository = FakeExpenseRepository()
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.updateDate("2028-02-29")
        viewModel.updateNotes("A family note")
        viewModel.updateCategoryName("  Transport  ")
        viewModel.createCategory()
        runCurrent()

        assertEquals(listOf(HOME.id to "Transport"), repository.categoryCreates)
        val form = viewModel.uiState.value.form!!
        assertEquals(72L, form.categoryId)
        assertEquals("Groceries", form.description)
        assertEquals("12.50", form.amount)
        assertEquals("2028-02-29", form.date)
        assertEquals("A family note", form.notes)
        assertFalse(viewModel.uiState.value.isCreatingCategory)
        assertNull(viewModel.uiState.value.categoryCreationError)
    }

    @Test fun pendingCategoryCreationBlocksDoubleTapExpenseSaveEditsAndNavigation() = runTest {
        val response = CompletableDeferred<ExpenseCategory>()
        val repository = FakeExpenseRepository().apply { categoryCreateAction = { _, _ -> response.await() } }
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.updateCategoryName("Transport")
        viewModel.createCategory()
        viewModel.createCategory()
        viewModel.updateCategoryName("Changed")
        viewModel.updateAmount("999")
        viewModel.saveExpense()
        viewModel.closeAddExpense()
        viewModel.backToFamilies()
        viewModel.selectFamily(WORK)
        runCurrent()

        assertEquals(1, repository.categoryCreates.size)
        assertTrue(repository.creates.isEmpty())
        assertEquals("Transport", viewModel.uiState.value.categoryName)
        assertEquals("12.50", viewModel.uiState.value.form?.amount)
        assertEquals(HOME, viewModel.uiState.value.selectedFamily)
        assertTrue(viewModel.uiState.value.isCreatingCategory)
        response.complete(ExpenseCategory(72, HOME.id, "Transport"))
        runCurrent()
    }

    @Test fun staleCategoryGetCannotRemoveNewlyCreatedCategory() = runTest {
        val response = CompletableDeferred<List<ExpenseCategory>>()
        val repository = FakeExpenseRepository()
        val viewModel = ready(repository)
        repository.categoryAction = { withContext(NonCancellable) { response.await() } }
        fillValidForm(viewModel)
        runCurrent()
        viewModel.updateCategoryName("Transport")
        viewModel.createCategory()
        runCurrent()
        response.complete(emptyList())
        runCurrent()

        assertTrue(viewModel.uiState.value.categories.any { it.id == 72L && it.name == "Transport" })
        assertEquals(72L, viewModel.uiState.value.form?.categoryId)
        assertFalse(viewModel.uiState.value.isLoadingCategories)
    }

    @Test fun lostCategoryPostResponseIsReconciledWithoutSecondPost() = runTest {
        val repository = FakeExpenseRepository()
        val created = ExpenseCategory(72, HOME.id, "Transport")
        repository.categoryCreateAction = { _, _ ->
            repository.categoryAction = { listOf(created) }
            throw ExpenseFailure(ExpenseFailureReason.NETWORK)
        }
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.updateCategoryName("Transport")
        viewModel.createCategory()
        runCurrent()

        assertEquals(1, repository.categoryCreates.size)
        assertEquals(72L, viewModel.uiState.value.form?.categoryId)
        assertEquals(listOf(created), viewModel.uiState.value.categories)
        assertNull(viewModel.uiState.value.categoryCreationError)
    }

    @Test fun duplicateCategoryResponseReconcilesExactNameRatherThanFailing() = runTest {
        val repository = FakeExpenseRepository()
        val existing = ExpenseCategory(90, HOME.id, "Transport")
        repository.categoryCreateAction = { _, _ ->
            repository.categoryAction = { listOf(existing) }
            throw ExpenseFailure(ExpenseFailureReason.VALIDATION)
        }
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.updateCategoryName("Transport")
        viewModel.createCategory()
        runCurrent()

        assertEquals(90L, viewModel.uiState.value.form?.categoryId)
        assertNull(viewModel.uiState.value.categoryCreationError)
        assertEquals(1, repository.categoryCreates.size)
    }

    @Test fun ambiguousCategoryRetryReconcilesBeforePostingAgain() = runTest {
        val repository = FakeExpenseRepository().apply {
            categoryAction = { emptyList() }
            categoryCreateAction = { _, _ -> throw ExpenseFailure(ExpenseFailureReason.SERVER) }
        }
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.updateCategoryName("Transport")
        viewModel.createCategory()
        runCurrent()
        assertEquals(ExpenseUiError.SERVER, viewModel.uiState.value.categoryCreationError)
        assertEquals("Transport", viewModel.uiState.value.categoryName)

        // A delayed commit becomes visible before the explicit retry.
        repository.categoryAction = { listOf(ExpenseCategory(72, HOME.id, "Transport")) }
        viewModel.createCategory()
        runCurrent()

        assertEquals(1, repository.categoryCreates.size)
        assertEquals(72L, viewModel.uiState.value.form?.categoryId)
        assertNull(viewModel.uiState.value.categoryCreationError)
    }

    @Test fun categoryRetryPostsOnlyAfterSuccessfulReconciliationFindsNoExactName() = runTest {
        val repository = FakeExpenseRepository().apply {
            categoryAction = { emptyList() }
            categoryCreateAction = { _, _ -> throw ExpenseFailure(ExpenseFailureReason.NETWORK) }
        }
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.updateCategoryName("Transport")
        viewModel.createCategory()
        runCurrent()
        val events = mutableListOf<String>()
        repository.categoryAction = { events += "GET"; emptyList() }
        repository.categoryCreateAction = { familyId, name ->
            events += "POST"
            ExpenseCategory(72, familyId, name)
        }
        viewModel.createCategory()
        runCurrent()

        assertEquals(listOf("GET", "POST"), events)
        assertEquals(2, repository.categoryCreates.size)
        assertEquals(72L, viewModel.uiState.value.form?.categoryId)
    }

    @Test fun failedCategoryReconciliationNeverTriggersAutomaticPostRetry() = runTest {
        val repository = FakeExpenseRepository().apply {
            categoryCreateAction = { _, _ -> throw ExpenseFailure(ExpenseFailureReason.NETWORK) }
        }
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        runCurrent()
        repository.categoryAction = { throw ExpenseFailure(ExpenseFailureReason.NETWORK) }
        viewModel.updateCategoryName("Transport")
        viewModel.createCategory()
        runCurrent()
        viewModel.createCategory()
        runCurrent()

        assertEquals(1, repository.categoryCreates.size)
        assertEquals(ExpenseUiError.NETWORK, viewModel.uiState.value.categoryCreationError)
        assertFalse(viewModel.uiState.value.isCreatingCategory)
        assertEquals("Transport", viewModel.uiState.value.categoryName)
    }

    @Test fun canceledCategoryCreateReconcilesBeforeRetryRatherThanPostingTwice() = runTest {
        val repository = FakeExpenseRepository().apply {
            categoryCreateAction = { _, _ -> throw CancellationException("lost response") }
        }
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.updateCategoryName("Transport")
        viewModel.createCategory()
        runCurrent()
        assertEquals(ExpenseUiError.NETWORK, viewModel.uiState.value.categoryCreationError)
        assertFalse(viewModel.uiState.value.isCreatingCategory)

        repository.categoryAction = { listOf(ExpenseCategory(72, HOME.id, "Transport")) }
        viewModel.createCategory()
        runCurrent()
        assertEquals(1, repository.categoryCreates.size)
        assertEquals(72L, viewModel.uiState.value.form?.categoryId)
    }

    @Test fun unauthorizedCategoryReconciliationExpiresSessionWithoutAnotherWrite() = runTest {
        val repository = FakeExpenseRepository()
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        runCurrent()
        repository.categoryCreateAction = { _, _ -> throw ExpenseFailure(ExpenseFailureReason.NETWORK) }
        repository.categoryAction = { throw ExpenseFailure(ExpenseFailureReason.UNAUTHENTICATED) }
        viewModel.updateCategoryName("Transport")
        viewModel.createCategory()
        runCurrent()

        assertEquals(ExpenseUiState(sessionExpired = true), viewModel.uiState.value)
        assertEquals(1, repository.categoryCreates.size)
    }

    @Test fun resetIgnoresLateCategoryCreationFromPreviousSession() = runTest {
        val response = CompletableDeferred<ExpenseCategory>()
        val repository = FakeExpenseRepository().apply {
            categoryCreateAction = { _, _ -> withContext(NonCancellable) { response.await() } }
        }
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.updateCategoryName("Transport")
        viewModel.createCategory()
        runCurrent()
        viewModel.reset()
        viewModel.startSession(listOf(WORK))
        runCurrent()
        viewModel.selectFamily(WORK)
        runCurrent()
        response.complete(ExpenseCategory(72, HOME.id, "Transport"))
        runCurrent()

        assertEquals(WORK, viewModel.uiState.value.selectedFamily)
        assertTrue(viewModel.uiState.value.categories.all { it.familyId == WORK.id })
        assertNull(viewModel.uiState.value.form)
        assertFalse(viewModel.uiState.value.isCreatingCategory)
    }

    @Test fun categoryResponseFromAnotherFamilyIsRejectedAndNeverSelected() = runTest {
        val repository = FakeExpenseRepository().apply {
            categoryCreateAction = { _, name -> ExpenseCategory(72, WORK.id, name) }
            categoryAction = { emptyList() }
        }
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.updateCategoryName("Transport")
        viewModel.createCategory()
        runCurrent()

        assertEquals(ExpenseUiError.INVALID_RESPONSE, viewModel.uiState.value.categoryCreationError)
        assertTrue(viewModel.uiState.value.categories.isEmpty())
        assertNull(viewModel.uiState.value.form?.categoryId)
    }

    @Test fun uncertainExpensePreventsCategoryCreationAndCategoryNameEdits() = runTest {
        val repository = FakeExpenseRepository().apply {
            createAction = { _, _, _ -> throw ExpenseFailure(ExpenseFailureReason.NETWORK) }
        }
        val viewModel = ready(repository)
        fillValidForm(viewModel)
        viewModel.updateCategoryName("Transport")
        viewModel.saveExpense()
        runCurrent()
        viewModel.updateCategoryName("Bills")
        viewModel.createCategory()
        viewModel.selectCategory(null)
        runCurrent()

        assertTrue(viewModel.uiState.value.form!!.uncertainOutcome)
        assertEquals("Transport", viewModel.uiState.value.categoryName)
        assertTrue(repository.categoryCreates.isEmpty())
        assertEquals(31L, viewModel.uiState.value.form?.categoryId)
    }

    private fun TestScope.ready(repository: FakeExpenseRepository): ExpensesViewModel =
        ExpensesViewModel(repository, today = { TODAY }).also {
            it.startSession(FAMILIES)
            runCurrent()
            it.selectFamily(HOME)
            runCurrent()
        }

    private fun fillValidForm(viewModel: ExpensesViewModel) {
        viewModel.openAddExpense()
        viewModel.updateDescription("Groceries")
        viewModel.updateAmount("12.50")
        viewModel.selectCategory(31)
    }
}

private class FakeExpenseRepository : ExpenseRepository {
    var familyCalls = 0
    val pages = mutableListOf<Pair<Long, String?>>()
    val pageFilters = mutableListOf<ExpenseFilters>()
    val creates = mutableListOf<CreateRequest>()
    val categoryCalls = mutableListOf<Long>()
    val categoryCreates = mutableListOf<Pair<Long, String>>()
    var familiesAction: suspend () -> List<AuthFamily> = { FAMILIES }
    var pageAction: suspend (Long, String?) -> ExpensePage = { familyId, _ -> page(expense(1, familyId)) }
    var categoryAction: suspend (Long) -> List<ExpenseCategory> = { familyId -> listOf(ExpenseCategory(31, familyId, "Food")) }
    var categoryCreateAction: suspend (Long, String) -> ExpenseCategory = { familyId, name -> ExpenseCategory(72, familyId, name) }
    var createAction: suspend (Long, NewExpense, String) -> Expense = { familyId, _, _ -> expense(88, familyId) }

    override suspend fun getFamilies(): List<AuthFamily> { familyCalls++; return familiesAction() }
    override suspend fun getExpenseSummary(familyId: Long, filters: ExpenseFilters) = emptyList<ExpenseSummary>()
    override suspend fun getExpenses(familyId: Long, cursor: String?, filters: ExpenseFilters): ExpensePage {
        pages += familyId to cursor
        pageFilters += filters
        val page = pageAction(familyId, cursor)
        return page.copy(items = page.items.filter { expense ->
            (filters.categoryId == null || expense.categoryId == filters.categoryId) &&
                (filters.from == null || !expense.date.isBefore(filters.from)) &&
                (filters.toExclusive == null || expense.date.isBefore(filters.toExclusive)) &&
                (filters.query.isEmpty() || expense.description.contains(filters.query, ignoreCase = true) ||
                    expense.notes?.contains(filters.query, ignoreCase = true) == true)
        })
    }
    override suspend fun getCategories(familyId: Long): List<ExpenseCategory> {
        categoryCalls += familyId
        return categoryAction(familyId)
    }
    override suspend fun createCategory(familyId: Long, name: String, color: String): ExpenseCategory {
        categoryCreates += familyId to name
        return categoryCreateAction(familyId, name).copy(color = color)
    }
    override suspend fun createExpense(familyId: Long, input: NewExpense, idempotencyKey: String): Expense {
        creates += CreateRequest(familyId, input, idempotencyKey)
        return createAction(familyId, input, idempotencyKey)
    }
    override suspend fun getExpense(familyId: Long, id: Long): Expense = error("Not used in these tests")
    override suspend fun updateExpense(familyId: Long, id: Long, input: NewExpense, version: Long): Expense = error("Not used in these tests")
    override suspend fun deleteExpense(familyId: Long, id: Long) = error("Not used in these tests")
    override suspend fun updateCategoryColor(familyId: Long, id: Long, color: String): ExpenseCategory = error("Not used in these tests")
    override suspend fun deleteCategory(familyId: Long, id: Long) = error("Not used in these tests")
}

private data class CreateRequest(val familyId: Long, val input: NewExpense, val key: String)
private val TODAY = LocalDate.of(2026, 10, 29)
private val HOME = AuthFamily(4, "Our home", "owner")
private val WORK = AuthFamily(7, "Shared flat", "member")
private val FAMILIES = listOf(HOME, WORK)
private fun expense(id: Long, familyId: Long) = Expense(id, familyId, "Groceries", BigDecimal("12.50"), TODAY, null, null, null)
private fun page(vararg expenses: Expense, cursor: String? = null, total: Int = expenses.size) =
    ExpensePage(expenses.toList(), cursor, total, BigDecimal("12.50") * total.toBigDecimal())
