package com.bookkeeper.android.ui.expenses

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ExpensesScreenTest {
    @get:Rule val compose = createComposeRule()
    private val family = AuthFamily(10, "Test family", "owner")
    private val today = LocalDate.of(2026, 10, 29)

    @Test
    fun listLoadsMoreWithoutLosingTheFirstPage() {
        val repository = FakeRepository().apply {
            expenses += expense(1, "Bus ticket", "25.00")
            expenses += expense(2, "Lunch", "150.50")
        }
        val model = show(repository)
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag("expense_1"))
        compose.onNodeWithTag("expense_1").assertIsDisplayed()
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag("expenses_load_more"))
        compose.onNodeWithTag("expenses_load_more").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { model.uiState.value.expenses.size == 2 }
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag("expense_2"))
        compose.onNodeWithText("Lunch").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(1L, 2L), model.uiState.value.expenses.map { it.id })
            assertEquals(BigDecimal("175.50"), model.uiState.value.totalAmount)
        }
    }

    @Test
    fun formValidatesAndSavesIntoTheSelectedFamily() {
        val repository = FakeRepository()
        val model = show(repository)
        openExpenseForm()
        compose.onNodeWithTag("expense_save").performScrollTo().performClick()
        compose.onNodeWithTag("expense_form_error").performScrollTo().assertTextEquals("Enter a description.")
        compose.runOnIdle { assertTrue(repository.submissions.isEmpty()) }
        compose.onNodeWithTag("expense_description").performScrollTo().performTextInput("Weekly groceries")
        compose.onNodeWithTag("expense_amount").performScrollTo().performTextInput("125.50")
        compose.onNodeWithTag("expense_category").performScrollTo().performClick()
        compose.onNodeWithText("Groceries").performClick()
        compose.onNodeWithTag("expense_save").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 10_000) { model.uiState.value.form == null && !model.uiState.value.isLoadingExpenses }
        assertSavedNotice()
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag("expense_1"))
        compose.onNodeWithText("Weekly groceries").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1, repository.submissions.size)
            val submission = repository.submissions.single()
            assertEquals(family.id, submission.familyId)
            assertEquals("Weekly groceries", submission.input.description)
            assertEquals(BigDecimal("125.50"), submission.input.amount)
            assertEquals(today, submission.input.date)
            assertEquals(7L, submission.input.categoryId)
            assertTrue(submission.key.isNotBlank())
        }
    }

    @Test
    fun unconfirmedSaveLocksTheFormAndRetryDoesNotDuplicateTheExpense() {
        val repository = FakeRepository().apply { loseFirstCreateResponse = true }
        val model = show(repository)
        openExpenseForm()
        compose.onNodeWithTag("expense_description").performTextInput("Milk")
        compose.onNodeWithTag("expense_amount").performScrollTo().performTextInput("60")
        compose.onNodeWithTag("expense_save").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 10_000) { model.uiState.value.form?.uncertainOutcome == true }
        compose.onNodeWithTag("expenses_back").assertIsNotEnabled()
        compose.onNodeWithTag("expense_description").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("expense_amount").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("expense_save").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Retry save").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { model.uiState.value.form == null && !model.uiState.value.isLoadingExpenses }
        compose.runOnIdle {
            assertEquals(2, repository.submissions.size)
            assertEquals(repository.submissions[0], repository.submissions[1])
            assertEquals(1, repository.expenses.size)
            assertFalse(model.uiState.value.form?.uncertainOutcome == true)
        }
        assertSavedNotice()
    }

    @Test
    fun emptyFamilyCanAddCategoryAndSaveExpenseWithoutLosingDraft() {
        val repository = FakeRepository().apply { categories.clear() }
        val model = show(repository)
        openExpenseForm()
        compose.onNodeWithTag("expense_description").performTextInput("Milk")
        compose.onNodeWithTag("expense_amount").performScrollTo().performTextInput("50")
        compose.onNodeWithTag("categories_empty").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("category_add").performScrollTo().performClick()
        compose.onNodeWithTag("category_create").performClick()
        compose.onNodeWithTag("category_create_error").assertTextEquals("Enter a category name.")
        compose.onNodeWithText("Groceries").performClick()
        compose.onNodeWithTag("category_create").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { !model.uiState.value.isCreatingCategory && model.uiState.value.form?.categoryId != null }
        compose.onNodeWithTag("category_name").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals("Milk", model.uiState.value.form?.description)
            assertEquals("50", model.uiState.value.form?.amount)
            assertEquals(1, repository.createdCategories.size)
            assertEquals(family.id, repository.createdCategories.single().familyId)
        }
        compose.onNodeWithTag("expense_save").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 10_000) { model.uiState.value.form == null && !model.uiState.value.isLoadingExpenses }
        assertSavedNotice()
        compose.runOnIdle {
            assertEquals(repository.createdCategories.single().id, repository.submissions.single().input.categoryId)
        }
    }

    @Test
    fun refreshCategoriesLoadsWebChangesWithoutDiscardingDraft() {
        val repository = FakeRepository().apply { categories.clear() }
        val model = show(repository)
        openExpenseForm()
        compose.onNodeWithTag("expense_description").performTextInput("Milk")
        compose.onNodeWithTag("expense_amount").performScrollTo().performTextInput("50")
        compose.runOnIdle { repository.categories += ExpenseCategory(7, family.id, "Groceries") }

        compose.onNodeWithTag("category_refresh").performScrollTo().performClick()
        compose.onNodeWithTag("expense_category").performScrollTo().performClick()
        compose.onNodeWithText("Groceries").performClick()

        compose.runOnIdle {
            assertEquals(7L, model.uiState.value.form?.categoryId)
            assertEquals("Milk", model.uiState.value.form?.description)
            assertEquals("50", model.uiState.value.form?.amount)
            assertTrue(repository.createdCategories.isEmpty())
        }

        compose.runOnIdle { repository.categories.clear() }
        compose.onNodeWithTag("category_refresh").performScrollTo().performClick()
        compose.onNodeWithText("Category unavailable").assertIsDisplayed()
        compose.onNodeWithTag("expense_save").performScrollTo().performClick()
        compose.onNodeWithTag("expense_form_error").performScrollTo()
            .assertTextEquals("Choose a category from this family, or select Uncategorized.")
        compose.runOnIdle { assertTrue(repository.submissions.isEmpty()) }
    }

    private fun show(repository: FakeRepository): ExpensesViewModel {
        val model = ExpensesViewModel(repository, today = { today })
        compose.setContent { BookKeeperTheme { ExpensesScreen(model, model::backToFamilies) } }
        compose.runOnIdle {
            model.startSession(listOf(family))
            model.selectFamily(family)
        }
        compose.waitUntil(timeoutMillis = 10_000) { !model.uiState.value.isLoadingExpenses && !model.uiState.value.isLoadingCategories }
        return model
    }

    private fun openExpenseForm() {
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasTestTag("expense_add"))
        compose.onNodeWithTag("expense_add").performClick()
    }

    private fun assertSavedNotice() {
        compose.onNodeWithTag("expenses_list").performScrollToNode(hasText("Expense added."))
        compose.onNodeWithText("Expense added.").assertIsDisplayed()
    }

    private fun expense(id: Long, description: String, amount: String) = Expense(
        id = id,
        familyId = family.id,
        description = description,
        amount = BigDecimal(amount),
        date = today,
        categoryId = null,
        categoryName = null,
        notes = null,
    )

    private inner class FakeRepository : ExpenseRepository {
        val expenses = mutableListOf<Expense>()
        val categories = mutableListOf(ExpenseCategory(7, family.id, "Groceries"))
        val createdCategories = mutableListOf<ExpenseCategory>()
        val submissions = mutableListOf<Submission>()
        private val savedByKey = mutableMapOf<String, Expense>()
        var loseFirstCreateResponse = false
        override suspend fun getFamilies(): List<AuthFamily> = listOf(family)
        override suspend fun getExpense(familyId: Long, id: Long): Expense = error("Not used in these tests")
        override suspend fun updateExpense(familyId: Long, id: Long, input: NewExpense, version: Long): Expense = error("Not used in these tests")
        override suspend fun deleteExpense(familyId: Long, id: Long): Unit = error("Not used in these tests")
        override suspend fun updateCategoryColor(familyId: Long, id: Long, color: String): ExpenseCategory = error("Not used in these tests")
        override suspend fun deleteCategory(familyId: Long, id: Long): Unit = error("Not used in these tests")
        override suspend fun getCategories(familyId: Long): List<ExpenseCategory> = categories.toList()
        override suspend fun createCategory(familyId: Long, name: String, color: String): ExpenseCategory {
            val category = ExpenseCategory((categories.maxOfOrNull { it.id } ?: 7L) + 1, familyId, name)
            categories += category
            createdCategories += category
            return category
        }
        override suspend fun getExpenses(familyId: Long, cursor: String?, filters: ExpenseFilters): ExpensePage = ExpensePage(
            items = if (cursor == null) expenses.take(1) else expenses.drop(1),
            nextCursor = if (cursor == null && expenses.size > 1) "page-2" else null,
            total = expenses.size,
            totalAmount = expenses.fold(BigDecimal("0.00")) { sum, expense -> sum + expense.amount },
        )

        override suspend fun getExpenseSummary(familyId: Long, filters: ExpenseFilters): List<ExpenseSummary> =
            expenses.map { ExpenseSummary(it.date, it.categoryId, it.categoryName, it.categoryColor, it.amount) }

        override suspend fun createExpense(familyId: Long, input: NewExpense, idempotencyKey: String): Expense {
            submissions += Submission(familyId, input, idempotencyKey)
            savedByKey[idempotencyKey]?.let { return it }
            val result = Expense(
                id = (expenses.size + 1).toLong(),
                familyId = familyId,
                description = input.description,
                amount = input.amount,
                date = input.date,
                categoryId = input.categoryId,
                categoryName = categories.find { it.id == input.categoryId }?.name,
                notes = input.notes,
            )
            expenses += result
            savedByKey[idempotencyKey] = result
            if (loseFirstCreateResponse) {
                loseFirstCreateResponse = false
                throw ExpenseFailure(ExpenseFailureReason.NETWORK)
            }
            return result
        }
    }

    private data class Submission(val familyId: Long, val input: NewExpense, val key: String)
}
