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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExpensesMutationViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    @Test fun editUsesOriginalValuesAndVersionAndExcludesItselfFromDuplicateCheck() = runTest {
        val repository = MutationRepository()
        val model = ready(repository)
        model.openEditExpense(ORIGINAL)
        assertEquals(ORIGINAL.id, model.uiState.value.form?.editingId)
        assertEquals(ORIGINAL.version, model.uiState.value.form?.editingVersion)
        assertEquals("Original", model.uiState.value.form?.description)
        model.updateDescription("Changed description")
        model.saveExpense()
        model.saveExpense()
        runCurrent()

        assertEquals(1, repository.updates.size)
        assertEquals(ORIGINAL.version, repository.updates.single().version)
        assertEquals("Changed description", repository.updates.single().input.description)
        assertTrue(repository.creates.isEmpty())
        assertNull(model.uiState.value.form)
        assertEquals(ExpenseUiNotice.EXPENSE_UPDATED, model.uiState.value.notice)
    }

    @Test fun conflictPreservesDraftBlocksBlindRetryAndReloadRequiresExplicitAction() = runTest {
        val repository = MutationRepository().apply { updateAction = { throw ExpenseFailure(ExpenseFailureReason.CONFLICT) } }
        val model = ready(repository)
        model.openEditExpense(ORIGINAL)
        model.updateDescription("My unsaved draft")
        model.saveExpense()
        runCurrent()
        assertEquals("My unsaved draft", model.uiState.value.form?.description)
        assertEquals(ExpenseUiError.CONFLICT, model.uiState.value.form?.error)
        assertTrue(model.uiState.value.form!!.requiresReload)
        model.saveExpense()
        runCurrent()
        assertEquals(1, repository.updates.size)
        assertTrue(repository.gets.isEmpty())

        repository.rows = listOf(ORIGINAL.copy(description = "Someone else's update", version = 5))
        model.reloadEditExpense()
        runCurrent()
        assertEquals("Someone else's update", model.uiState.value.form?.description)
        assertEquals(5L, model.uiState.value.form?.editingVersion)
        assertFalse(model.uiState.value.form!!.requiresReload)
    }

    @Test fun lostPutResponseIsConfirmedByGetWithoutRepeatingTheWrite() = runTest {
        val repository = MutationRepository().apply {
            updateAction = { request ->
                val saved = request.saved()
                rows = listOf(saved)
                throw ExpenseFailure(ExpenseFailureReason.NETWORK)
            }
        }
        val model = ready(repository)
        model.openEditExpense(ORIGINAL)
        model.updateDescription("Confirmed change")
        model.saveExpense()
        runCurrent()
        assertTrue(model.uiState.value.form!!.uncertainOutcome)
        model.updateDescription("Must stay frozen")
        model.closeAddExpense()
        model.saveExpense()
        runCurrent()

        assertEquals(1, repository.updates.size)
        assertEquals(listOf(HOME.id to ORIGINAL.id), repository.gets)
        assertNull(model.uiState.value.form)
        assertEquals(ExpenseUiNotice.EXPENSE_UPDATED, model.uiState.value.notice)
    }

    @Test fun unknownPutRetriesOnlyAfterReadingTheUnchangedVersionWithSamePayload() = runTest {
        val repository = MutationRepository().apply { updateAction = { throw ExpenseFailure(ExpenseFailureReason.SERVER) } }
        val model = ready(repository)
        model.openEditExpense(ORIGINAL)
        model.updateDescription("Immutable update")
        model.saveExpense()
        runCurrent()
        repository.updateAction = { it.saved() }
        val queriesBeforeRetry = repository.queries.size
        model.updateAmount("900")
        model.saveExpense()
        runCurrent()

        assertEquals(repository.updates[0], repository.updates[1])
        assertEquals(1, repository.gets.size)
        // Retry skips duplicate queries; the only page read is the successful-write refresh.
        assertEquals(queriesBeforeRetry + 1, repository.queries.size)
        assertEquals(ExpenseUiNotice.EXPENSE_UPDATED, model.uiState.value.notice)
    }

    @Test fun unknownPutCannotOverwriteAChangedVersion() = runTest {
        val repository = MutationRepository().apply { updateAction = { throw ExpenseFailure(ExpenseFailureReason.NETWORK) } }
        val model = ready(repository)
        model.openEditExpense(ORIGINAL)
        model.updateDescription("My draft")
        model.saveExpense()
        runCurrent()
        repository.rows = listOf(ORIGINAL.copy(description = "Concurrent update", version = 7))
        model.saveExpense()
        runCurrent()

        assertEquals(1, repository.updates.size)
        assertEquals("My draft", model.uiState.value.form?.description)
        assertEquals(ExpenseUiError.CONFLICT, model.uiState.value.form?.error)
        assertTrue(model.uiState.value.form!!.requiresReload)
        assertFalse(model.uiState.value.form!!.uncertainOutcome)
    }

    @Test fun successfulPutReturningAnotherActorsFieldsPreservesDraftAndRequiresReload() = runTest {
        val repository = MutationRepository().apply {
            updateAction = { request -> request.saved().copy(description = "Another actor's newer response", version = request.version + 2) }
        }
        val model = ready(repository)
        model.openEditExpense(ORIGINAL)
        model.updateDescription("My Android draft")
        model.saveExpense()
        runCurrent()

        assertEquals(1, repository.updates.size)
        assertEquals("My Android draft", model.uiState.value.form?.description)
        assertEquals(ExpenseUiError.CONFLICT, model.uiState.value.form?.error)
        assertTrue(model.uiState.value.form!!.requiresReload)
        assertFalse(model.uiState.value.form!!.uncertainOutcome)
        assertNull(model.uiState.value.notice)
        model.saveExpense()
        runCurrent()
        assertEquals(1, repository.updates.size)
    }

    @Test fun deletedEditTargetPreservesDraftAndPreventsBlindRetry() = runTest {
        val repository = MutationRepository().apply { updateAction = { throw ExpenseFailure(ExpenseFailureReason.NOT_FOUND) } }
        val model = ready(repository)
        model.openEditExpense(ORIGINAL)
        model.updateDescription("Keep this draft")
        model.saveExpense()
        runCurrent()
        model.saveExpense()
        runCurrent()
        assertEquals("Keep this draft", model.uiState.value.form?.description)
        assertEquals(ExpenseUiError.NOT_FOUND, model.uiState.value.form?.error)
        assertTrue(model.uiState.value.form!!.requiresReload)
        assertEquals(1, repository.updates.size)
    }

    @Test fun duplicatesAreFoundBeyondActiveFiltersAndAcrossEveryPageIgnoringDescription() = runTest {
        val repository = MutationRepository()
        val model = ready(repository)
        model.filterCategory(2)
        runCurrent()
        repository.pageAction = { query ->
            if (query.cursor == null) page(listOf(ORIGINAL.copy(amount = BigDecimal("99.00"))), "second")
            else page(listOf(ORIGINAL.copy(id = 12, description = "A different description", amount = BigDecimal("20.00"))))
        }
        fillCreate(model)
        model.saveExpense()
        runCurrent()

        assertEquals(listOf(12L), model.uiState.value.form!!.duplicateWarning.map { it.id })
        assertTrue(repository.creates.isEmpty())
        assertEquals(listOf(null, "second"), repository.queries.takeLast(2).map { it.cursor })
        assertTrue(repository.queries.takeLast(2).all { it.filters == ExpenseFilters(from = DAY, toExclusive = DAY.plusDays(1)) })
        assertEquals(2L, model.uiState.value.filters.categoryId)
        model.confirmSaveDespiteDuplicates()
        model.confirmSaveDespiteDuplicates()
        runCurrent()
        assertEquals(1, repository.creates.size)
    }

    @Test fun duplicateWarningClearsWhenPayloadChangesAndConfirmationCannotSaveOldInput() = runTest {
        val repository = MutationRepository().apply { rows = listOf(ORIGINAL.copy(amount = BigDecimal("20.00"))) }
        val model = ready(repository)
        fillCreate(model)
        model.saveExpense()
        runCurrent()
        assertFalse(model.uiState.value.form!!.duplicateWarning.isEmpty())
        model.updateAmount("21.00")
        assertTrue(model.uiState.value.form!!.duplicateWarning.isEmpty())
        model.confirmSaveDespiteDuplicates()
        runCurrent()
        assertTrue(repository.creates.isEmpty())
        model.saveExpense()
        runCurrent()
        assertEquals(BigDecimal("21.00"), repository.creates.single().input.amount)
    }

    @Test fun selectedCategoryMakesDuplicateMatchingCategorySpecific() = runTest {
        val repository = MutationRepository().apply { rows = listOf(ORIGINAL.copy(amount = BigDecimal("20.00"), categoryId = 1)) }
        val model = ready(repository)
        fillCreate(model)
        model.selectCategory(2)
        model.saveExpense()
        runCurrent()
        assertEquals(2L, repository.creates.single().input.categoryId)
        assertNull(model.uiState.value.form)
    }

    @Test fun editDuplicateWarningExcludesOnlyItsOwnIdAndCanBeExplicitlyConfirmed() = runTest {
        val repository = MutationRepository().apply { rows = listOf(ORIGINAL, ORIGINAL.copy(id = 11)) }
        val model = ready(repository)
        model.openEditExpense(ORIGINAL)
        model.updateDescription("Keep the same amount")
        model.saveExpense()
        runCurrent()
        assertEquals(listOf(11L), model.uiState.value.form!!.duplicateWarning.map { it.id })
        assertTrue(repository.updates.isEmpty())
        model.confirmSaveDespiteDuplicates()
        runCurrent()
        assertEquals(1, repository.updates.size)
        assertEquals(ExpenseUiNotice.EXPENSE_UPDATED, model.uiState.value.notice)
    }

    @Test fun failedDuplicateLookupDoesNotBecomeAnUncertainWriteOrCallPost() = runTest {
        val repository = MutationRepository()
        val model = ready(repository)
        repository.pageAction = { throw ExpenseFailure(ExpenseFailureReason.NETWORK) }
        fillCreate(model)
        model.saveExpense()
        runCurrent()
        assertEquals(ExpenseUiError.NETWORK, model.uiState.value.form?.error)
        assertFalse(model.uiState.value.form!!.uncertainOutcome)
        model.updateAmount("21")
        assertEquals("21", model.uiState.value.form?.amount)
        assertTrue(repository.creates.isEmpty())
    }

    @Test fun duplicatePreviewReturnsOnlyFiveExamplesWithoutFetchingUnneededPages() = runTest {
        val repository = MutationRepository()
        val model = ready(repository)
        val before = repository.queries.size
        repository.pageAction = {
            page((1L..50L).map { id -> ORIGINAL.copy(id = id, amount = BigDecimal("20.00")) }, "more")
        }
        fillCreate(model)
        model.saveExpense()
        runCurrent()

        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), model.uiState.value.form!!.duplicateWarning.map { it.id })
        assertEquals(before + 1, repository.queries.size)
        assertFalse(model.uiState.value.form!!.isSaving)
        assertTrue(repository.creates.isEmpty())
    }

    @Test fun expensiveUnmatchedDuplicateScanStopsAndRequiresExplicitAcknowledgment() = runTest {
        val repository = MutationRepository()
        val model = ready(repository)
        val before = repository.queries.size
        repository.pageAction = { query ->
            val index = query.cursor?.toInt() ?: 0
            page(listOf(ORIGINAL.copy(id = index + 100L, amount = BigDecimal("99.00"))), (index + 1).toString())
        }
        fillCreate(model)
        model.saveExpense()
        runCurrent()

        assertEquals(before + 20, repository.queries.size)
        assertTrue(model.uiState.value.form!!.duplicateWarning.isEmpty())
        assertTrue(model.uiState.value.form!!.duplicateCheckIncomplete)
        assertFalse(model.uiState.value.form!!.isSaving)
        assertTrue(repository.creates.isEmpty())
        model.confirmSaveDespiteDuplicates()
        runCurrent()
        assertEquals(1, repository.creates.size)
        assertEquals(ExpenseUiNotice.EXPENSE_SAVED, model.uiState.value.notice)
        assertNull(model.uiState.value.form)
    }

    @Test fun editingOrDismissingAnIncompleteCheckInvalidatesItsSaveAcknowledgment() = runTest {
        val repository = MutationRepository()
        val model = ready(repository)
        repository.pageAction = { query ->
            val index = query.cursor?.toInt() ?: 0
            page(listOf(ORIGINAL.copy(id = index + 100L, amount = BigDecimal("99.00"))), (index + 1).toString())
        }
        fillCreate(model)
        model.saveExpense()
        runCurrent()
        assertTrue(model.uiState.value.form!!.duplicateCheckIncomplete)
        model.updateAmount("21.00")
        assertFalse(model.uiState.value.form!!.duplicateCheckIncomplete)
        model.confirmSaveDespiteDuplicates()
        runCurrent()
        assertTrue(repository.creates.isEmpty())

        model.saveExpense()
        runCurrent()
        assertTrue(model.uiState.value.form!!.duplicateCheckIncomplete)
        model.dismissDuplicateWarning()
        assertFalse(model.uiState.value.form!!.duplicateCheckIncomplete)
        model.confirmSaveDespiteDuplicates()
        runCurrent()
        assertTrue(repository.creates.isEmpty())
    }

    @Test fun uncertainCreateRetrySkipsDuplicateLookupAndReusesOriginalKey() = runTest {
        val repository = MutationRepository().apply { createAction = { throw ExpenseFailure(ExpenseFailureReason.NETWORK) } }
        val model = ready(repository)
        fillCreate(model)
        model.saveExpense()
        runCurrent()
        assertTrue(model.uiState.value.form!!.uncertainOutcome)
        repository.pageAction = { throw ExpenseFailure(ExpenseFailureReason.NETWORK) }
        repository.createAction = { it.saved() }
        model.saveExpense()
        runCurrent()
        assertEquals(repository.creates[0], repository.creates[1])
        assertEquals(ExpenseUiNotice.EXPENSE_SAVED, model.uiState.value.notice)
        assertNull(model.uiState.value.form)
        assertEquals(ExpenseUiError.NETWORK, model.uiState.value.expenseError)
    }

    @Test fun deleteConfirmationFreezesTargetAndCanBeCanceledBeforeTheRequest() = runTest {
        val repository = MutationRepository()
        val model = ready(repository)
        model.requestDeleteExpense(ORIGINAL)
        model.requestDeleteExpense(ORIGINAL.copy(id = 99))
        model.selectFamily(OTHER)
        model.backToFamilies()
        model.openAddExpense()
        assertEquals(ORIGINAL, model.uiState.value.deleteConfirmation?.expense)
        assertEquals(HOME, model.uiState.value.selectedFamily)
        assertTrue(model.uiState.value.isMutationLocked)
        assertNull(model.uiState.value.form)
        model.cancelDeleteExpense()
        assertFalse(model.uiState.value.isMutationLocked)
        assertTrue(repository.deletes.isEmpty())
    }

    @Test fun pendingDeleteRejectsDoubleTapsAndClearsOnlyAfterConfirmedWrite() = runTest {
        val gate = CompletableDeferred<Unit>()
        val repository = MutationRepository().apply { deleteAction = { gate.await() } }
        val model = ready(repository)
        model.requestDeleteExpense(ORIGINAL)
        model.confirmDeleteExpense()
        model.confirmDeleteExpense()
        model.cancelDeleteExpense()
        runCurrent()
        assertEquals(1, repository.deletes.size)
        assertTrue(model.uiState.value.deleteConfirmation!!.isDeleting)
        gate.complete(Unit)
        runCurrent()
        assertNull(model.uiState.value.deleteConfirmation)
        assertEquals(ExpenseUiNotice.EXPENSE_DELETED, model.uiState.value.notice)
    }

    @Test fun lostDeleteResponseIsConfirmedThroughNotFoundWithoutRepeatingDelete() = runTest {
        val repository = MutationRepository().apply {
            deleteAction = { rows = emptyList(); throw ExpenseFailure(ExpenseFailureReason.NETWORK) }
        }
        val model = ready(repository)
        model.requestDeleteExpense(ORIGINAL)
        model.confirmDeleteExpense()
        runCurrent()
        assertEquals(1, repository.deletes.size)
        assertEquals(1, repository.gets.size)
        assertNull(model.uiState.value.deleteConfirmation)
        assertEquals(ExpenseUiNotice.EXPENSE_DELETED, model.uiState.value.notice)
    }

    @Test fun unknownDeleteCanBeExplicitlyRetriedAfterReadingTheSameTarget() = runTest {
        val repository = MutationRepository().apply { deleteAction = { throw ExpenseFailure(ExpenseFailureReason.NETWORK) } }
        val model = ready(repository)
        model.requestDeleteExpense(ORIGINAL)
        model.confirmDeleteExpense()
        runCurrent()
        assertTrue(model.uiState.value.deleteConfirmation!!.uncertainOutcome)
        model.selectFamily(OTHER)
        assertEquals(HOME, model.uiState.value.selectedFamily)
        repository.deleteAction = { repository.rows = emptyList() }
        model.confirmDeleteExpense()
        runCurrent()
        assertEquals(listOf(HOME.id to ORIGINAL.id, HOME.id to ORIGINAL.id), repository.deletes)
        assertEquals(2, repository.gets.size)
        assertNull(model.uiState.value.deleteConfirmation)
    }

    @Test fun cancelingAnUnconfirmedDeleteUnlocksNavigationAndOnlyRefreshesReads() = runTest {
        val repository = MutationRepository().apply { deleteAction = { throw ExpenseFailure(ExpenseFailureReason.NETWORK) } }
        val model = ready(repository)
        model.requestDeleteExpense(ORIGINAL)
        model.confirmDeleteExpense()
        runCurrent()
        assertTrue(model.uiState.value.deleteConfirmation!!.uncertainOutcome)
        val before = repository.queries.size
        model.cancelDeleteExpense()
        runCurrent()

        assertNull(model.uiState.value.deleteConfirmation)
        assertFalse(model.uiState.value.isMutationLocked)
        assertEquals(ExpenseUiNotice.EXPENSE_DELETE_UNCONFIRMED, model.uiState.value.notice)
        assertEquals(1, repository.deletes.size)
        assertEquals(before + 1, repository.queries.size)
        model.selectFamily(OTHER)
        runCurrent()
        assertEquals(OTHER, model.uiState.value.selectedFamily)
        assertEquals(1, repository.deletes.size)
    }

    @Test fun confirmedDeleteRemainsSuccessfulWhenRefreshFailsAndRemovesCachedRow() = runTest {
        val repository = MutationRepository()
        val model = ready(repository)
        repository.pageAction = { throw ExpenseFailure(ExpenseFailureReason.NETWORK) }
        model.requestDeleteExpense(ORIGINAL)
        model.confirmDeleteExpense()
        runCurrent()
        assertEquals(ExpenseUiNotice.EXPENSE_DELETED, model.uiState.value.notice)
        assertEquals(ExpenseUiError.NETWORK, model.uiState.value.expenseError)
        assertTrue(model.uiState.value.expenses.isEmpty())
        assertNull(model.uiState.value.deleteConfirmation)
    }

    @Test fun alreadyDeletedExpenseIsAConfirmedDeleteOutcome() = runTest {
        val repository = MutationRepository().apply { deleteAction = { throw ExpenseFailure(ExpenseFailureReason.NOT_FOUND) } }
        val model = ready(repository)
        model.requestDeleteExpense(ORIGINAL)
        model.confirmDeleteExpense()
        runCurrent()
        assertEquals(ExpenseUiNotice.EXPENSE_DELETED, model.uiState.value.notice)
        assertNull(model.uiState.value.deleteConfirmation)
    }

    @Test fun logoutIgnoresLateDeleteResponseAndDoesNotRefreshAnotherSession() = runTest {
        val response = CompletableDeferred<Unit>()
        val repository = MutationRepository().apply { deleteAction = { withContext(NonCancellable) { response.await() } } }
        val model = ready(repository)
        model.requestDeleteExpense(ORIGINAL)
        model.confirmDeleteExpense()
        runCurrent()
        val queryCount = repository.queries.size
        model.reset()
        response.complete(Unit)
        runCurrent()
        assertEquals(ExpenseUiState(), model.uiState.value)
        assertEquals(queryCount, repository.queries.size)
    }

    @Test fun logoutIgnoresLateExplicitReloadFromPreviousFamily() = runTest {
        val response = CompletableDeferred<Expense>()
        val repository = MutationRepository().apply { getAction = { _, _ -> withContext(NonCancellable) { response.await() } } }
        val model = ready(repository)
        model.openEditExpense(ORIGINAL)
        model.reloadEditExpense()
        runCurrent()
        model.reset()
        response.complete(ORIGINAL.copy(description = "Old private data", version = 5))
        runCurrent()
        assertEquals(ExpenseUiState(), model.uiState.value)
    }

    @Test fun logoutDuringDuplicatePreflightIgnoresLateRowsAndNeverSubmits() = runTest {
        val response = CompletableDeferred<ExpensePage>()
        val repository = MutationRepository()
        val model = ready(repository)
        repository.pageAction = { withContext(NonCancellable) { response.await() } }
        fillCreate(model)
        model.saveExpense()
        runCurrent()
        model.reset()
        response.complete(page(emptyList()))
        runCurrent()
        assertEquals(ExpenseUiState(), model.uiState.value)
        assertTrue(repository.creates.isEmpty())
    }

    @Test fun logoutIgnoresLatePutSuccessAndDoesNotRefreshOldFamily() = runTest {
        val response = CompletableDeferred<Expense>()
        val repository = MutationRepository().apply { updateAction = { withContext(NonCancellable) { response.await() } } }
        val model = ready(repository)
        model.openEditExpense(ORIGINAL)
        model.saveExpense()
        runCurrent()
        val queryCount = repository.queries.size
        model.reset()
        response.complete(ORIGINAL.copy(version = 5))
        runCurrent()
        assertEquals(ExpenseUiState(), model.uiState.value)
        assertEquals(queryCount, repository.queries.size)
    }

    @Test fun failedPutReconciliationKeepsImmutableDraftFrozenWithoutRepeatingPut() = runTest {
        val repository = MutationRepository().apply { updateAction = { throw ExpenseFailure(ExpenseFailureReason.NETWORK) } }
        val model = ready(repository)
        model.openEditExpense(ORIGINAL)
        model.updateDescription("Frozen draft")
        model.saveExpense()
        runCurrent()
        repository.getAction = { _, _ -> throw ExpenseFailure(ExpenseFailureReason.SERVER) }
        model.saveExpense()
        runCurrent()
        model.updateDescription("Unsafe change")
        assertEquals(1, repository.updates.size)
        assertEquals("Frozen draft", model.uiState.value.form?.description)
        assertTrue(model.uiState.value.form!!.uncertainOutcome)
    }

    @Test fun mutationAuthorizationFailuresClearPrivateDataAndForeignTargetsAreRejected() = runTest {
        val repository = MutationRepository().apply { deleteAction = { throw ExpenseFailure(ExpenseFailureReason.UNAUTHENTICATED) } }
        val model = ready(repository)
        model.openEditExpense(ORIGINAL.copy(familyId = OTHER.id))
        model.requestDeleteExpense(ORIGINAL.copy(familyId = OTHER.id))
        assertNull(model.uiState.value.form)
        assertNull(model.uiState.value.deleteConfirmation)
        model.requestDeleteExpense(ORIGINAL)
        model.confirmDeleteExpense()
        runCurrent()
        assertEquals(ExpenseUiState(sessionExpired = true), model.uiState.value)
    }

    private fun TestScope.ready(repository: MutationRepository) = ExpensesViewModel(repository, today = { DAY }).also {
        it.startSession(listOf(HOME, OTHER)); runCurrent(); it.selectFamily(HOME); runCurrent()
    }

    private fun fillCreate(model: ExpensesViewModel) {
        model.openAddExpense(); model.updateDescription("A new expense"); model.updateAmount("20.00")
    }
}

private class MutationRepository : ExpenseRepository {
    var rows = listOf(ORIGINAL)
    val queries = mutableListOf<MutationQuery>()
    val gets = mutableListOf<Pair<Long, Long>>()
    val creates = mutableListOf<MutationCreate>()
    val updates = mutableListOf<MutationUpdate>()
    val deletes = mutableListOf<Pair<Long, Long>>()
    var pageAction: (suspend (MutationQuery) -> ExpensePage)? = null
    var getAction: suspend (Long, Long) -> Expense = { family, id -> rows.firstOrNull { it.familyId == family && it.id == id }
        ?: throw ExpenseFailure(ExpenseFailureReason.NOT_FOUND) }
    var createAction: suspend (MutationCreate) -> Expense = { it.saved().also { saved -> rows = rows + saved } }
    var updateAction: suspend (MutationUpdate) -> Expense = { it.saved().also { saved -> rows = rows.map { row -> if (row.id == saved.id) saved else row } } }
    var deleteAction: suspend (Pair<Long, Long>) -> Unit = { target -> rows = rows.filterNot { it.familyId == target.first && it.id == target.second } }
    override suspend fun getFamilies() = listOf(HOME, OTHER)
    override suspend fun getCategories(familyId: Long) = listOf(ExpenseCategory(1, familyId, "Food"), ExpenseCategory(2, familyId, "Bills"))
    override suspend fun createCategory(familyId: Long, name: String, color: String) = ExpenseCategory(3, familyId, name, color)
    override suspend fun updateCategoryColor(familyId: Long, id: Long, color: String) = ExpenseCategory(id, familyId, "Food", color)
    override suspend fun deleteCategory(familyId: Long, id: Long) = Unit
    override suspend fun getExpenseSummary(familyId: Long, filters: ExpenseFilters) = emptyList<ExpenseSummary>()
    override suspend fun getExpenses(familyId: Long, cursor: String?, filters: ExpenseFilters): ExpensePage {
        val query = MutationQuery(familyId, cursor, filters); queries += query
        return pageAction?.invoke(query) ?: page(rows.filter { it.familyId == familyId &&
            (filters.from == null || !it.date.isBefore(filters.from)) &&
            (filters.toExclusive == null || it.date.isBefore(filters.toExclusive)) &&
            (filters.categoryId == null || it.categoryId == filters.categoryId) &&
            (filters.query.isEmpty() || it.description.contains(filters.query, ignoreCase = true)) })
    }
    override suspend fun getExpense(familyId: Long, id: Long): Expense { gets += familyId to id; return getAction(familyId, id) }
    override suspend fun createExpense(familyId: Long, input: NewExpense, idempotencyKey: String): Expense {
        val request = MutationCreate(familyId, input, idempotencyKey); creates += request; return createAction(request)
    }
    override suspend fun updateExpense(familyId: Long, id: Long, input: NewExpense, version: Long): Expense {
        val request = MutationUpdate(familyId, id, input, version); updates += request; return updateAction(request)
    }
    override suspend fun deleteExpense(familyId: Long, id: Long) { val target = familyId to id; deletes += target; deleteAction(target) }
}

private data class MutationQuery(val familyId: Long, val cursor: String?, val filters: ExpenseFilters)
private data class MutationCreate(val familyId: Long, val input: NewExpense, val key: String) {
    fun saved() = input.expense(100, familyId, 1)
}
private data class MutationUpdate(val familyId: Long, val id: Long, val input: NewExpense, val version: Long) {
    fun saved() = input.expense(id, familyId, version + 1)
}
private fun NewExpense.expense(id: Long, familyId: Long, version: Long) =
    Expense(id, familyId, description, amount, date, categoryId, null, notes, version = version)
private fun page(items: List<Expense>, cursor: String? = null) =
    ExpensePage(items, cursor, items.size, items.fold(BigDecimal.ZERO) { sum, row -> sum + row.amount })
private val DAY = LocalDate.of(2026, 10, 29)
private val HOME = AuthFamily(1, "Home", "owner")
private val OTHER = AuthFamily(2, "Other family", "member")
private val ORIGINAL = Expense(9, HOME.id, "Original", BigDecimal("10.00"), DAY, 1, "Food", "Original note", version = 4)
