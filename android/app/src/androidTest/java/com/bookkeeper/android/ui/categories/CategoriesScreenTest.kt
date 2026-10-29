package com.bookkeeper.android.ui.categories

import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.bookkeeper.android.data.auth.AuthFamily
import com.bookkeeper.android.data.expenses.Expense
import com.bookkeeper.android.data.expenses.ExpenseCategory
import com.bookkeeper.android.data.expenses.ExpenseFilters
import com.bookkeeper.android.data.expenses.ExpensePage
import com.bookkeeper.android.data.expenses.ExpenseRepository
import com.bookkeeper.android.data.expenses.ExpenseSummary
import com.bookkeeper.android.data.expenses.NewExpense
import com.bookkeeper.android.ui.theme.BookKeeperTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CategoriesScreenTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var focusManager: FocusManager
    private var keyboardController: SoftwareKeyboardController? = null

    @Test
    fun customColorCategoryCanBeCreatedRecoloredAndDeletedOnlyAfterConfirmation() {
        val repository = FakeCategories()
        val model = CategoriesViewModel(repository)
        compose.setContent {
            focusManager = LocalFocusManager.current
            keyboardController = LocalSoftwareKeyboardController.current
            BookKeeperTheme { CategoriesScreen(model, onBack = {}) }
        }
        compose.runOnIdle { model.startFamily(10) }
        compose.waitUntil(timeoutMillis = 10_000) { !model.uiState.value.isLoading }

        scrollTo("categories_name")
        compose.onNodeWithTag("categories_name").performTextInput("  Household  ")
        scrollTo("categories_create_color")
        compose.onNodeWithTag("categories_create_color").performTextReplacement("#a1b2c3")
        hideKeyboard()
        scrollTo("categories_create")
        compose.onNodeWithTag("categories_create").performClick()
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 10_000) { model.uiState.value.changeRevision == 1L && !model.uiState.value.isMutating }
        scrollTo("managed_category_7")
        compose.onNodeWithText("Household").assertIsDisplayed()
        compose.onNodeWithText("#A1B2C3").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(Create(10, "Household", "#A1B2C3")), repository.creates)
            assertEquals("", model.uiState.value.draftName)
            assertEquals(1, model.uiState.value.categories.size)
        }

        scrollTo("category_recolor_7")
        compose.onNodeWithTag("category_recolor_7").performClick()
        compose.onNodeWithTag("categories_edit_color").performTextReplacement("#123abc")
        hideKeyboard()
        compose.onNodeWithTag("categories_save_color").performClick()
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 10_000) { model.uiState.value.changeRevision == 2L && !model.uiState.value.isMutating }
        scrollTo("managed_category_7")
        compose.onNodeWithText("#123ABC").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(Recolor(10, 7, "#123ABC")), repository.recolors)
            assertEquals("Household", model.uiState.value.categories.single().name)
            assertEquals("#123ABC", model.uiState.value.categories.single().color)
        }

        scrollTo("category_delete_7")
        compose.onNodeWithTag("category_delete_7").performClick()
        compose.onNodeWithTag("categories_confirm_delete").assertIsDisplayed()
        compose.onNodeWithText("Existing expenses and recurring rules will become Uncategorized. Any budget for this category will be removed. This cannot be undone.")
            .assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        compose.runOnIdle {
            assertTrue(repository.deletes.isEmpty())
            assertEquals(1, model.uiState.value.categories.size)
            assertEquals(2L, model.uiState.value.changeRevision)
        }

        scrollTo("category_delete_7")
        compose.onNodeWithTag("category_delete_7").performClick()
        compose.onNodeWithTag("categories_confirm_delete").performClick()
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 10_000) { model.uiState.value.categories.isEmpty() && !model.uiState.value.isMutating }
        scrollTo("categories_empty")
        compose.onNodeWithTag("categories_empty").assertIsDisplayed()
        compose.onNodeWithTag("managed_category_7").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(10L to 7L), repository.deletes)
            assertTrue(repository.categories.isEmpty())
            assertEquals(3L, model.uiState.value.changeRevision)
            assertFalse(model.uiState.value.uncertainOutcome)
        }
    }

    private fun scrollTo(tag: String) {
        compose.onNodeWithTag("categories_screen").performScrollToNode(hasTestTag(tag))
    }

    private fun hideKeyboard() {
        // Use the Compose owner directly; Espresso's root picker can select the
        // unfocused activity window while the colour dialog owns input focus.
        compose.runOnIdle {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
        compose.waitForIdle()
    }

    private class FakeCategories : ExpenseRepository {
        val categories = mutableListOf<ExpenseCategory>()
        val creates = mutableListOf<Create>()
        val recolors = mutableListOf<Recolor>()
        val deletes = mutableListOf<Pair<Long, Long>>()
        override suspend fun getCategories(familyId: Long): List<ExpenseCategory> = categories.filter { it.familyId == familyId }
        override suspend fun createCategory(familyId: Long, name: String, color: String): ExpenseCategory {
            creates += Create(familyId, name, color)
            return ExpenseCategory(7, familyId, name, color).also { categories += it }
        }
        override suspend fun updateCategoryColor(familyId: Long, id: Long, color: String): ExpenseCategory {
            recolors += Recolor(familyId, id, color)
            val updated = categories.single { it.familyId == familyId && it.id == id }.copy(color = color)
            categories.removeAll { it.familyId == familyId && it.id == id }
            categories += updated
            return updated
        }
        override suspend fun deleteCategory(familyId: Long, id: Long) {
            deletes += familyId to id
            categories.removeAll { it.familyId == familyId && it.id == id }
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
}
