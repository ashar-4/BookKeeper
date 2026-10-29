package com.bookkeeper.android.ui.categories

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
class CategoriesViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    @Test fun invalidNamesAndColorsNeverReachTheServer() = runTest {
        val repository = FakeCategories()
        val model = ready(repository)
        model.updateName("  ")
        model.createCategory()
        assertEquals(CategoryManagementError.NAME_REQUIRED, model.uiState.value.error)
        model.updateName("x".repeat(1001))
        model.createCategory()
        assertEquals(CategoryManagementError.NAME_TOO_LONG, model.uiState.value.error)
        model.updateName("Groceries")
        model.updateColor("#abc")
        model.createCategory()
        assertEquals(CategoryManagementError.COLOR_INVALID, model.uiState.value.error)
        assertTrue(repository.creates.isEmpty())
        assertEquals("#AABBCC", canonicalCategoryColor(" #aAbBcC "))
        assertNull(canonicalCategoryColor("red"))
        assertNull(canonicalCategoryColor("#12345678"))
    }

    @Test fun creatingTrimsTheNameCanonicalizesColorAndNotifiesOnlyAfterConfirmation() = runTest {
        val gate = CompletableDeferred<ExpenseCategory>()
        val repository = FakeCategories().apply { createAction = { _, _, _ -> gate.await() } }
        val model = ready(repository)
        model.updateName("  Groceries  ")
        model.updateColor(" #aabbcc ")
        model.createCategory()
        model.createCategory()
        runCurrent()

        assertEquals(listOf(Create(1, "Groceries", "#AABBCC")), repository.creates)
        assertTrue(model.uiState.value.isBusy)
        assertEquals(0L, model.uiState.value.changeRevision)
        gate.complete(ExpenseCategory(9, 1, "Groceries", "#AABBCC"))
        runCurrent()

        assertFalse(model.uiState.value.isBusy)
        assertEquals(1L, model.uiState.value.changeRevision)
        assertEquals("", model.uiState.value.draftName)
        assertEquals("#AABBCC", model.uiState.value.categories.single { it.id == 9L }.color)
    }

    @Test fun changingFamilyDiscardsDraftsAndIgnoresAnUncancellableOldRead() = runTest {
        val oldResponse = CompletableDeferred<List<ExpenseCategory>>()
        val repository = FakeCategories().apply {
            readAction = { family ->
                if (family == 1L) withContext(NonCancellable) { oldResponse.await() }
                else listOf(WORK)
            }
        }
        val model = CategoriesViewModel(repository)
        model.startFamily(1)
        runCurrent()
        model.updateName("Private draft")
        model.startFamily(2)
        runCurrent()
        oldResponse.complete(listOf(HOME))
        runCurrent()

        assertEquals(2L, model.uiState.value.familyId)
        assertEquals(listOf(WORK), model.uiState.value.categories)
        assertEquals("", model.uiState.value.draftName)
        assertFalse(model.uiState.value.isLoading)
    }

    @Test fun resettingDuringAnUncancellableWritePreventsItsResultEnteringTheNextFamily() = runTest {
        val oldWrite = CompletableDeferred<ExpenseCategory>()
        val repository = FakeCategories().apply {
            createAction = { _, _, _ -> withContext(NonCancellable) { oldWrite.await() } }
        }
        val model = ready(repository)
        model.updateName("Private draft")
        model.createCategory()
        runCurrent()
        model.reset()
        model.startFamily(2)
        runCurrent()
        oldWrite.complete(ExpenseCategory(99, 1, "Private draft"))
        runCurrent()

        assertEquals(listOf(WORK), model.uiState.value.categories)
        assertEquals(0L, model.uiState.value.changeRevision)
        assertEquals("", model.uiState.value.draftName)
    }

    @Test fun lostCreateResponseIsRecoveredByExactNameWithoutRepeatingThePost() = runTest {
        val repository = FakeCategories().apply {
            createAction = { family, name, color ->
                stored += ExpenseCategory(9, family, name, color)
                throw ExpenseFailure(ExpenseFailureReason.NETWORK)
            }
        }
        val model = ready(repository)
        model.updateName("Groceries")
        model.createCategory()
        runCurrent()

        assertEquals(1, repository.creates.size)
        assertFalse(model.uiState.value.uncertainOutcome)
        assertEquals("Groceries", model.uiState.value.categories.single { it.id == 9L }.name)
        assertEquals(1L, model.uiState.value.changeRevision)
    }

    @Test fun lostRecolorResponseIsRecoveredByTheStoredColorWithoutReplayingThePatch() = runTest {
        val repository = FakeCategories().apply {
            recolorAction = { family, id, color ->
                replaceColor(family, id, color)
                throw ExpenseFailure(ExpenseFailureReason.NETWORK)
            }
        }
        val model = ready(repository)
        model.recolorCategory(HOME.id, "#aabbcc")
        runCurrent()

        assertEquals(1, repository.recolors.size)
        assertEquals("#AABBCC", model.uiState.value.categories.single().color)
        assertFalse(model.uiState.value.uncertainOutcome)
        assertEquals(1L, model.uiState.value.changeRevision)
    }

    @Test fun categoryNamesWithDifferentCaseDoNotFalselyConfirmAnUnknownCreate() = runTest {
        val repository = FakeCategories().apply {
            createAction = { _, _, _ -> throw ExpenseFailure(ExpenseFailureReason.NETWORK) }
        }
        val model = ready(repository)
        model.updateName("food")
        model.createCategory()
        runCurrent()

        assertEquals("Food", model.uiState.value.categories.single().name)
        assertEquals("food", model.uiState.value.draftName)
        assertTrue(model.uiState.value.uncertainOutcome)
        assertEquals(0L, model.uiState.value.changeRevision)
        assertEquals(1, repository.creates.size)
    }

    @Test fun unobservedWriteAllowsReadOnlyStatusChecksAndExplicitRetryUsesTheOriginalCommand() = runTest {
        val repository = FakeCategories().apply {
            var first = true
            recolorAction = { family, id, color ->
                if (first) {
                    first = false
                    throw ExpenseFailure(ExpenseFailureReason.NETWORK)
                }
                replaceColor(family, id, color)
            }
        }
        val model = ready(repository)
        model.recolorCategory(HOME.id, "#AABBCC")
        runCurrent()
        assertTrue(model.uiState.value.uncertainOutcome)
        assertFalse(model.uiState.value.isBusy)
        model.updateName("Must not replace the pending command")
        model.recolorCategory(HOME.id, "#000000")
        model.reconcilePendingMutation()
        runCurrent()
        assertEquals(1, repository.recolors.size)
        assertEquals("", model.uiState.value.draftName)

        model.retryPendingMutation()
        runCurrent()

        assertEquals(listOf("GET", "PATCH", "GET", "GET", "GET", "PATCH"), repository.operations)
        assertEquals(listOf(Recolor(1, HOME.id, "#AABBCC"), Recolor(1, HOME.id, "#AABBCC")), repository.recolors)
        assertEquals("#AABBCC", model.uiState.value.categories.single().color)
        assertFalse(model.uiState.value.uncertainOutcome)
    }

    @Test fun aRetryDoesNotWriteWhenItsRequiredStatusReadFailsAndCancelPreservesTheDraft() = runTest {
        val repository = FakeCategories().apply {
            createAction = { _, _, _ -> throw ExpenseFailure(ExpenseFailureReason.NETWORK) }
        }
        val model = ready(repository)
        model.updateName("Groceries")
        model.createCategory()
        runCurrent()
        repository.readAction = { throw ExpenseFailure(ExpenseFailureReason.NETWORK) }
        model.retryPendingMutation()
        runCurrent()

        assertEquals(1, repository.creates.size)
        assertTrue(model.uiState.value.uncertainOutcome)
        assertFalse(model.uiState.value.isBusy)
        model.cancelPendingMutation()
        assertFalse(model.uiState.value.uncertainOutcome)
        assertTrue(model.uiState.value.canEdit)
        assertEquals("Groceries", model.uiState.value.draftName)
        assertEquals(CategoryManagementError.OUTCOME_CANCELED, model.uiState.value.error)
    }

    @Test fun anExplicitRetryKeepsNavigationLockedWhileTheResentWriteIsPending() = runTest {
        val write = CompletableDeferred<ExpenseCategory>()
        val repository = FakeCategories().apply {
            var first = true
            recolorAction = { _, _, _ ->
                if (first) {
                    first = false
                    throw ExpenseFailure(ExpenseFailureReason.NETWORK)
                }
                write.await()
            }
        }
        val model = ready(repository)
        model.recolorCategory(HOME.id, "#AABBCC")
        runCurrent()
        model.retryPendingMutation()
        runCurrent()

        assertTrue(model.uiState.value.isBusy)
        model.cancelPendingMutation()
        assertTrue(model.uiState.value.isBusy)
        assertEquals(2, repository.recolors.size)
        write.complete(HOME.copy(color = "#AABBCC"))
        runCurrent()
        assertFalse(model.uiState.value.isBusy)
        assertFalse(model.uiState.value.uncertainOutcome)
    }

    @Test fun deletionNeedsConfirmationAndDoubleTapsCannotSendTwoRequests() = runTest {
        val gate = CompletableDeferred<Unit>()
        val repository = FakeCategories().apply { deleteAction = { _, _ -> gate.await() } }
        val model = ready(repository)
        model.requestDelete(HOME)
        assertTrue(repository.deletes.isEmpty())
        model.dismissDelete()
        model.confirmDelete()
        assertTrue(repository.deletes.isEmpty())
        model.requestDelete(HOME)
        model.confirmDelete()
        model.confirmDelete()
        runCurrent()
        assertEquals(listOf(1L to HOME.id), repository.deletes)
        assertTrue(model.uiState.value.isBusy)
        gate.complete(Unit)
        runCurrent()

        assertTrue(model.uiState.value.categories.isEmpty())
        assertNull(model.uiState.value.pendingDelete)
        assertEquals(1L, model.uiState.value.changeRevision)
    }

    @Test fun lostDeleteResponseIsConfirmedByAbsenceWithoutRepeatingTheDelete() = runTest {
        val repository = FakeCategories().apply {
            deleteAction = { family, id ->
                stored.removeAll { it.familyId == family && it.id == id }
                throw ExpenseFailure(ExpenseFailureReason.NETWORK)
            }
        }
        val model = ready(repository)
        model.requestDelete(HOME)
        model.confirmDelete()
        runCurrent()

        assertEquals(1, repository.deletes.size)
        assertTrue(model.uiState.value.categories.isEmpty())
        assertFalse(model.uiState.value.uncertainOutcome)
        assertEquals(1L, model.uiState.value.changeRevision)
    }

    @Test fun foreignCategoriesAndInvalidDuplicateIdsCannotEnterTheFamilyState() = runTest {
        val repository = FakeCategories().apply { readAction = { listOf(WORK) } }
        val model = ready(repository)
        assertTrue(model.uiState.value.categories.isEmpty())
        assertEquals(CategoryManagementError.INVALID_RESPONSE, model.uiState.value.error)
        repository.readAction = { listOf(HOME, HOME.copy(name = "Duplicate")) }
        model.refresh()
        runCurrent()
        assertTrue(model.uiState.value.categories.isEmpty())
        assertEquals(CategoryManagementError.INVALID_RESPONSE, model.uiState.value.error)
    }

    @Test fun accessLossClearsAllPrivateCategoryData() = runTest {
        val repository = FakeCategories()
        val model = ready(repository)
        model.updateName("Private draft")
        repository.readAction = { throw ExpenseFailure(ExpenseFailureReason.FORBIDDEN) }
        model.refresh()
        runCurrent()

        assertTrue(model.uiState.value.accessLost)
        assertNull(model.uiState.value.familyId)
        assertTrue(model.uiState.value.categories.isEmpty())
        assertEquals("", model.uiState.value.draftName)
    }

    @Test fun expiredWriteSessionClearsThePendingCommandAndSignalsAuthentication() = runTest {
        val repository = FakeCategories().apply {
            createAction = { _, _, _ -> throw ExpenseFailure(ExpenseFailureReason.UNAUTHENTICATED) }
        }
        val model = ready(repository)
        model.updateName("Private draft")
        model.createCategory()
        runCurrent()

        assertTrue(model.uiState.value.sessionExpired)
        assertNull(model.uiState.value.familyId)
        assertTrue(model.uiState.value.categories.isEmpty())
        assertEquals("", model.uiState.value.draftName)
        assertFalse(model.uiState.value.uncertainOutcome)
    }

    private fun TestScope.ready(repository: FakeCategories): CategoriesViewModel = CategoriesViewModel(repository).also {
        it.startFamily(1)
        runCurrent()
    }

    private class FakeCategories : ExpenseRepository {
        val stored = mutableListOf(HOME, WORK)
        val operations = mutableListOf<String>()
        val creates = mutableListOf<Create>()
        val recolors = mutableListOf<Recolor>()
        val deletes = mutableListOf<Pair<Long, Long>>()
        var readAction: suspend (Long) -> List<ExpenseCategory> = { family -> stored.filter { it.familyId == family } }
        var createAction: suspend (Long, String, String) -> ExpenseCategory = { family, name, color ->
            ExpenseCategory(9, family, name, color).also { stored += it }
        }
        var recolorAction: suspend (Long, Long, String) -> ExpenseCategory = { family, id, color -> replaceColor(family, id, color) }
        var deleteAction: suspend (Long, Long) -> Unit = { family, id -> stored.removeAll { it.familyId == family && it.id == id }; Unit }
        override suspend fun getCategories(familyId: Long): List<ExpenseCategory> {
            operations += "GET"
            return readAction(familyId)
        }
        override suspend fun createCategory(familyId: Long, name: String, color: String): ExpenseCategory {
            operations += "POST"
            creates += Create(familyId, name, color)
            return createAction(familyId, name, color)
        }
        override suspend fun updateCategoryColor(familyId: Long, id: Long, color: String): ExpenseCategory {
            operations += "PATCH"
            recolors += Recolor(familyId, id, color)
            return recolorAction(familyId, id, color)
        }
        override suspend fun deleteCategory(familyId: Long, id: Long) {
            operations += "DELETE"
            deletes += familyId to id
            deleteAction(familyId, id)
        }
        fun replaceColor(family: Long, id: Long, color: String): ExpenseCategory {
            val updated = stored.single { it.id == id && it.familyId == family }.copy(color = color)
            stored.removeAll { it.id == id && it.familyId == family }
            stored += updated
            return updated
        }
        override suspend fun getFamilies(): List<AuthFamily> = error("Unused")
        override suspend fun getExpenses(familyId: Long, cursor: String?, filters: ExpenseFilters): ExpensePage = error("Unused")
        override suspend fun getExpense(familyId: Long, id: Long): Expense = error("Unused")
        override suspend fun getExpenseSummary(familyId: Long, filters: ExpenseFilters): List<ExpenseSummary> = error("Unused")
        override suspend fun createExpense(familyId: Long, input: NewExpense, idempotencyKey: String): Expense = error("Unused")
        override suspend fun updateExpense(familyId: Long, id: Long, input: NewExpense, version: Long): Expense = error("Unused")
        override suspend fun deleteExpense(familyId: Long, id: Long): Unit = error("Unused")
    }

    private data class Create(val familyId: Long, val name: String, val color: String)
    private data class Recolor(val familyId: Long, val id: Long, val color: String)
    private companion object {
        val HOME = ExpenseCategory(1, 1, "Food", "#22C55E")
        val WORK = ExpenseCategory(2, 2, "Travel", "#6366F1")
    }
}
