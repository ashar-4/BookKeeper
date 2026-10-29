package com.bookkeeper.android.ui.expenses

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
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
import com.bookkeeper.android.ui.theme.BookKeeperTheme
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ExpenseManagementTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun editingAnExpensePreservesItsIdAndAdvancesItsVersion() {
        val repository = ManagementRepository()
        val model = show(repository)
        clickLedger("expense_edit_${ORIGINAL.id}")
        compose.onNodeWithTag("expense_form").assertIsDisplayed()
        compose.onNodeWithTag("expense_description").performScrollTo().performTextReplacement("Updated groceries")
        compose.onNodeWithTag("expense_amount").performScrollTo().performTextReplacement("32.50")
        saveForm()
        waitForConfirmedWrite(model)

        assertNotice("Expense updated.")
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag("expense_${ORIGINAL.id}"))
        compose.onNodeWithText("Updated groceries").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1, repository.updates.size)
            assertEquals(UpdateRequest(FAMILY.id, ORIGINAL.id,
                NewExpense("Updated groceries", BigDecimal("32.50"), DAY, 1, "Weekly shop"), ORIGINAL.version), repository.updates.single())
            assertTrue(repository.creates.isEmpty())
            assertEquals(1, repository.expenses.size)
            assertEquals(ORIGINAL.id, repository.expenses.single().id)
            assertEquals(ORIGINAL.version + 1, repository.expenses.single().version)
            assertEquals(ExpenseUiNotice.EXPENSE_UPDATED, model.uiState.value.notice)
        }
    }

    @Test
    fun conflictPreservesDraftUntilExplicitReloadThenSavesTheLatestVersion() {
        val repository = ManagementRepository().apply { conflictOnNextUpdate = true }
        val model = show(repository)
        clickLedger("expense_edit_${ORIGINAL.id}")
        compose.onNodeWithTag("expense_description").performScrollTo().performTextReplacement("My Android draft")
        saveForm()
        compose.waitUntil(timeoutMillis = 10_000) { model.uiState.value.form?.requiresReload == true }
        compose.waitForIdle()
        compose.onNodeWithTag("expense_form_error").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("expense_description").performScrollTo()
            .assertTextContains("My Android draft", substring = true)
        compose.runOnIdle {
            assertEquals(1, repository.updates.size)
            assertEquals(ORIGINAL.version, repository.updates.single().version)
            assertTrue(repository.gets.isEmpty())
        }

        compose.onNodeWithTag("expense_reload_latest").performScrollTo().performClick()
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 10_000) {
            model.uiState.value.form?.editingVersion == ORIGINAL.version + 1 && model.uiState.value.form?.isSaving == false
        }
        compose.onNodeWithTag("expense_description").performScrollTo()
            .assertTextContains("Updated on website", substring = true)
        compose.onNodeWithTag("expense_description").performTextReplacement("Reviewed latest expense")
        saveForm()
        waitForConfirmedWrite(model)

        assertNotice("Expense updated.")
        compose.runOnIdle {
            assertEquals(listOf(FAMILY.id to ORIGINAL.id), repository.gets)
            assertEquals(listOf(ORIGINAL.version, ORIGINAL.version + 1), repository.updates.map { it.version })
            assertEquals("Reviewed latest expense", repository.expenses.single().description)
            assertEquals(ORIGINAL.version + 2, repository.expenses.single().version)
        }
    }

    @Test
    fun duplicateOutsideCurrentFilterAndOnSecondPageRequiresExplicitConfirmation() {
        val repository = ManagementRepository().apply {
            expenses.clear()
            expenses += ORIGINAL.copy(description = "Loaded expense", amount = BigDecimal("5.00"), categoryId = 1)
            expenses += ORIGINAL.copy(id = 1, description = "Existing train fare", amount = BigDecimal("80.00"), categoryId = 2)
        }
        val model = show(repository)
        compose.runOnIdle { model.filterCategory(1) }
        compose.waitUntil(timeoutMillis = 10_000) { !model.uiState.value.isLoadingExpenses }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(listOf(ORIGINAL.id), model.uiState.value.expenses.map { it.id }) }
        clickLedger("expense_add")
        compose.onNodeWithTag("expense_description").performScrollTo().performTextInput("New train ticket")
        compose.onNodeWithTag("expense_amount").performScrollTo().performTextInput("80.00")
        saveForm()
        compose.waitUntil(timeoutMillis = 10_000) { model.uiState.value.form?.duplicateWarning?.isNotEmpty() == true }
        compose.waitForIdle()

        compose.onNodeWithTag("duplicate_warning").assertIsDisplayed()
        compose.onNodeWithText("Existing train fare", substring = true).assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(repository.creates.isEmpty())
            assertEquals(listOf(1L), model.uiState.value.form!!.duplicateWarning.map { it.id })
            assertEquals(1L, model.uiState.value.filters.categoryId)
            assertTrue(repository.queries.any { it.cursor == "1" && it.filters.categoryId == null &&
                it.filters.from == DAY && it.filters.toExclusive == DAY.plusDays(1) })
        }
        compose.onNodeWithTag("duplicate_confirm").performClick()
        compose.waitForIdle()
        waitForConfirmedWrite(model)

        assertNotice("Expense added.")
        compose.runOnIdle {
            assertEquals(1, repository.creates.size)
            assertEquals("New train ticket", repository.creates.single().input.description)
            assertEquals(BigDecimal("80.00"), repository.creates.single().input.amount)
            assertEquals(3, repository.expenses.size)
            assertEquals(1L, model.uiState.value.filters.categoryId)
        }
    }

    @Test
    fun deleteCanBeCanceledAndConfirmationRefreshesRowsCountAndTotal() {
        val repository = ManagementRepository().apply {
            expenses += ORIGINAL.copy(id = 1, description = "Remaining lunch", amount = BigDecimal("25.00"))
        }
        val model = show(repository)
        compose.runOnIdle {
            assertEquals(2, model.uiState.value.total)
            assertEquals(BigDecimal("35.00"), model.uiState.value.totalAmount)
        }
        clickLedger("expense_delete_${ORIGINAL.id}")
        compose.onNodeWithTag("expense_delete_dialog").assertIsDisplayed()
        compose.onNodeWithTag("expense_delete_cancel").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("expense_delete_dialog").assertDoesNotExist()
        compose.runOnIdle {
            assertTrue(repository.deletes.isEmpty())
            assertEquals(2, repository.expenses.size)
            assertNull(model.uiState.value.deleteConfirmation)
        }

        clickLedger("expense_delete_${ORIGINAL.id}")
        compose.onNodeWithTag("expense_delete_confirm").performClick()
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 10_000) {
            model.uiState.value.deleteConfirmation == null && !model.uiState.value.isLoadingExpenses
        }
        compose.waitForIdle()
        assertNotice("Expense deleted.")
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag("expense_1"))
        compose.onNodeWithText("Remaining lunch").assertIsDisplayed()
        compose.onNodeWithTag("expense_${ORIGINAL.id}").assertDoesNotExist()
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag("expenses_total"))
        compose.onNodeWithTag("expenses_total").assertTextContains("25.00", substring = true)
        compose.runOnIdle {
            assertEquals(listOf(FAMILY.id to ORIGINAL.id), repository.deletes)
            assertEquals(1, model.uiState.value.total)
            assertEquals(BigDecimal("25.00"), model.uiState.value.totalAmount)
            assertEquals(listOf(1L), model.uiState.value.expenses.map { it.id })
            assertFalse(model.uiState.value.isMutationLocked)
            assertEquals(ExpenseUiNotice.EXPENSE_DELETED, model.uiState.value.notice)
        }
    }

    private fun show(repository: ManagementRepository): ExpensesViewModel {
        val model = ExpensesViewModel(repository, today = { DAY })
        compose.setContent { BookKeeperTheme { ExpensesScreen(model, model::backToFamilies) } }
        compose.runOnIdle {
            model.startSession(listOf(FAMILY))
            model.selectFamily(FAMILY)
        }
        compose.waitUntil(timeoutMillis = 10_000) { !model.uiState.value.isLoadingExpenses && !model.uiState.value.isLoadingCategories }
        compose.waitForIdle()
        return model
    }

    private fun clickLedger(tag: String) {
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag(tag))
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    private fun saveForm() {
        compose.onNodeWithTag("expense_save").performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun waitForConfirmedWrite(model: ExpensesViewModel) {
        compose.waitUntil(timeoutMillis = 10_000) { model.uiState.value.form == null && !model.uiState.value.isLoadingExpenses }
        compose.waitForIdle()
    }

    private fun assertNotice(message: String) {
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasText(message))
        compose.onNodeWithText(message).assertIsDisplayed()
    }

    private class ManagementRepository : ExpenseRepository {
        val expenses = mutableListOf(ORIGINAL)
        val categories = mutableListOf(ExpenseCategory(1, FAMILY.id, "Groceries"), ExpenseCategory(2, FAMILY.id, "Transport"))
        val creates = mutableListOf<CreateRequest>()
        val updates = mutableListOf<UpdateRequest>()
        val deletes = mutableListOf<Pair<Long, Long>>()
        val gets = mutableListOf<Pair<Long, Long>>()
        val queries = mutableListOf<Query>()
        val savedByKey = mutableMapOf<String, Expense>()
        var conflictOnNextUpdate = false

        override suspend fun getFamilies() = listOf(FAMILY)
        override suspend fun getCategories(familyId: Long) = categories.filter { it.familyId == familyId }
        override suspend fun createCategory(familyId: Long, name: String, color: String): ExpenseCategory =
            ExpenseCategory(3, familyId, name, color).also { categories += it }
        override suspend fun updateCategoryColor(familyId: Long, id: Long, color: String): ExpenseCategory {
            val index = categories.indexOfFirst { it.id == id && it.familyId == familyId }
            if (index < 0) throw ExpenseFailure(ExpenseFailureReason.NOT_FOUND)
            return categories[index].copy(color = color).also { categories[index] = it }
        }
        override suspend fun deleteCategory(familyId: Long, id: Long) { categories.removeAll { it.id == id && it.familyId == familyId } }
        override suspend fun getExpenses(familyId: Long, cursor: String?, filters: ExpenseFilters): ExpensePage {
            queries += Query(cursor, filters)
            val matching = expenses.filter { row -> row.familyId == familyId &&
                (filters.from == null || !row.date.isBefore(filters.from)) &&
                (filters.toExclusive == null || row.date.isBefore(filters.toExclusive)) &&
                (filters.categoryId == null || row.categoryId == filters.categoryId) &&
                (filters.query.isEmpty() || row.description.contains(filters.query, ignoreCase = true))
            }.sortedWith(compareByDescending<Expense> { it.date }.thenByDescending { it.id })
            val offset = cursor?.toInt() ?: 0
            val items = matching.drop(offset).take(1)
            return ExpensePage(items, if (offset + 1 < matching.size) (offset + 1).toString() else null,
                matching.size, matching.fold(BigDecimal("0.00")) { sum, row -> sum + row.amount })
        }
        override suspend fun getExpenseSummary(familyId: Long, filters: ExpenseFilters) = emptyList<ExpenseSummary>()
        override suspend fun getExpense(familyId: Long, id: Long): Expense {
            gets += familyId to id
            return expenses.firstOrNull { it.familyId == familyId && it.id == id } ?: throw ExpenseFailure(ExpenseFailureReason.NOT_FOUND)
        }
        override suspend fun createExpense(familyId: Long, input: NewExpense, idempotencyKey: String): Expense {
            creates += CreateRequest(familyId, input, idempotencyKey)
            return savedByKey.getOrPut(idempotencyKey) {
                input.toExpense((expenses.maxOfOrNull { it.id } ?: 0) + 1, familyId, 1).also { expenses += it }
            }
        }
        override suspend fun updateExpense(familyId: Long, id: Long, input: NewExpense, version: Long): Expense {
            updates += UpdateRequest(familyId, id, input, version)
            val index = expenses.indexOfFirst { it.id == id && it.familyId == familyId }
            if (index < 0) throw ExpenseFailure(ExpenseFailureReason.NOT_FOUND)
            if (conflictOnNextUpdate) {
                conflictOnNextUpdate = false
                expenses[index] = expenses[index].copy(description = "Updated on website", version = expenses[index].version + 1)
                throw ExpenseFailure(ExpenseFailureReason.CONFLICT)
            }
            if (expenses[index].version != version) throw ExpenseFailure(ExpenseFailureReason.CONFLICT)
            return input.toExpense(id, familyId, version + 1).also { expenses[index] = it }
        }
        override suspend fun deleteExpense(familyId: Long, id: Long) {
            deletes += familyId to id
            expenses.removeAll { it.id == id && it.familyId == familyId }
        }
        private fun NewExpense.toExpense(id: Long, familyId: Long, version: Long) = Expense(
            id, familyId, description, amount, date, categoryId, categories.find { it.id == categoryId }?.name, notes, version = version,
        )
    }

    private data class Query(val cursor: String?, val filters: ExpenseFilters)
    private data class CreateRequest(val familyId: Long, val input: NewExpense, val key: String)
    private data class UpdateRequest(val familyId: Long, val id: Long, val input: NewExpense, val version: Long)

    companion object {
        private val FAMILY = AuthFamily(10, "Test family", "owner")
        private val DAY = LocalDate.of(2026, 10, 29)
        private val ORIGINAL = Expense(2, FAMILY.id, "Weekly groceries", BigDecimal("10.00"), DAY, 1, "Groceries", "Weekly shop", version = 4)
    }
}
