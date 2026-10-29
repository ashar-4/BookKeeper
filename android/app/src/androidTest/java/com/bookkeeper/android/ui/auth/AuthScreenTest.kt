package com.bookkeeper.android.ui.auth

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.SemanticsMatcher
import com.bookkeeper.android.data.auth.AuthFailure
import com.bookkeeper.android.data.auth.AuthFailureReason
import com.bookkeeper.android.data.auth.AuthFamily
import com.bookkeeper.android.data.auth.AuthRepository
import com.bookkeeper.android.data.auth.AuthSession
import com.bookkeeper.android.data.auth.AuthUser
import com.bookkeeper.android.data.expenses.Expense
import com.bookkeeper.android.data.expenses.ExpenseCategory
import com.bookkeeper.android.data.expenses.ExpenseFilters
import com.bookkeeper.android.data.expenses.ExpensePage
import com.bookkeeper.android.data.expenses.ExpenseRepository
import com.bookkeeper.android.data.expenses.ExpenseSummary
import com.bookkeeper.android.data.expenses.NewExpense
import com.bookkeeper.android.ui.expenses.ExpensesViewModel
import com.bookkeeper.android.ui.theme.BookKeeperTheme
import java.math.BigDecimal
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AuthScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun signInShowsFamiliesAndSignOutClearsCredentials() {
        val repository = FakeRepository()
        val model = AuthViewModel(repository)
        val expenses = ExpensesViewModel(FakeExpenseRepository())
        compose.setContent { BookKeeperTheme { BookKeeperApp(model, expenses) } }
        compose.onNodeWithTag("email").performTextInput("owner@example.test")
        compose.onNodeWithTag("password").performTextInput("test password")
        compose.onNodeWithTag("sign_in").performClick()
        compose.onNodeWithTag("account_screen").assertIsDisplayed()
        compose.onNodeWithText("Test family").assertIsDisplayed()
        compose.onNodeWithText("owner@example.test").assertIsDisplayed()
        compose.onNodeWithTag("sign_out").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { !model.uiState.value.isSigningOut }
        compose.onNodeWithTag("sign_in_screen").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals("", model.uiState.value.email)
            assertEquals("", model.uiState.value.password)
            assertEquals(1, repository.logoutCalls)
        }
    }

    @Test
    fun incorrectCredentialsShowSafeErrorAndPermitRetry() {
        val repository = FakeRepository().apply { failure = AuthFailure(AuthFailureReason.INVALID_CREDENTIALS) }
        val model = AuthViewModel(repository)
        val expenses = ExpensesViewModel(FakeExpenseRepository())
        compose.setContent { BookKeeperTheme { BookKeeperApp(model, expenses) } }
        compose.onNodeWithTag("email").performTextInput("owner@example.test")
        compose.onNodeWithTag("password").performTextInput("wrong password")
        compose.onNodeWithTag("sign_in").performClick()
        compose.onNodeWithTag("auth_error").assertTextEquals("The email or password is incorrect.")
        compose.onNodeWithTag("sign_in").assertIsDisplayed()
        compose.runOnIdle { repository.failure = null }
        compose.onNodeWithTag("sign_in").performClick()
        compose.onNodeWithTag("account_screen").assertIsDisplayed()
    }

    @Test
    fun submittingDisablesInputsAndPasswordVisibilityCanBeToggled() {
        val response = CompletableDeferred<AuthSession>()
        val repository = FakeRepository().apply { pending = response }
        val model = AuthViewModel(repository)
        val expenses = ExpensesViewModel(FakeExpenseRepository())
        compose.setContent { BookKeeperTheme { BookKeeperApp(model, expenses) } }
        compose.onNodeWithTag("email").performTextInput("owner@example.test")
        compose.onNodeWithTag("password").performTextInput("test password")
        compose.onNodeWithTag("password").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
        compose.onNodeWithContentDescription("Show password").performClick()
        // Android retains sensitive-field semantics when the visual mask is removed.
        compose.onNodeWithContentDescription("Hide password").assertIsDisplayed()
        compose.onNodeWithTag("password").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
            val results = mutableListOf<TextLayoutResult>()
            assertTrue(action(results))
            assertEquals("test password", results.single().layoutInput.text.text)
        }
        compose.onNodeWithTag("sign_in").performClick()
        compose.onNodeWithTag("sign_in").assertIsNotEnabled()
        compose.onNodeWithTag("email").assertIsNotEnabled()
        compose.onNodeWithTag("password").assertIsNotEnabled()
        compose.onNodeWithText("Signing in…").assertIsDisplayed()
        compose.runOnIdle { response.complete(repository.session) }
        compose.onNodeWithTag("account_screen").assertIsDisplayed()
    }

    private class FakeRepository : AuthRepository {
        val session = AuthSession(AuthUser(1, "owner@example.test"), listOf(AuthFamily(1, "Test family", "owner")))
        var failure: AuthFailure? = null
        var pending: CompletableDeferred<AuthSession>? = null
        var logoutCalls = 0
        override suspend fun signIn(email: String, password: String): AuthSession {
            failure?.let { throw it }
            return pending?.await() ?: session
        }
        override suspend fun signOut() { logoutCalls++ }
    }

    private class FakeExpenseRepository : ExpenseRepository {
        override suspend fun getFamilies() = listOf(AuthFamily(1, "Test family", "owner"))
        override suspend fun getExpenses(familyId: Long, cursor: String?, filters: ExpenseFilters) =
            ExpensePage(emptyList(), null, 0, BigDecimal.ZERO)
        override suspend fun getExpenseSummary(familyId: Long, filters: ExpenseFilters) = emptyList<ExpenseSummary>()
        override suspend fun getExpense(familyId: Long, id: Long): Expense = error("Not used in these tests")
        override suspend fun updateExpense(familyId: Long, id: Long, input: NewExpense, version: Long): Expense = error("Not used in these tests")
        override suspend fun deleteExpense(familyId: Long, id: Long): Unit = error("Not used in these tests")
        override suspend fun updateCategoryColor(familyId: Long, id: Long, color: String): ExpenseCategory = error("Not used in these tests")
        override suspend fun deleteCategory(familyId: Long, id: Long): Unit = error("Not used in these tests")
        override suspend fun getCategories(familyId: Long) = emptyList<ExpenseCategory>()
        override suspend fun createCategory(familyId: Long, name: String, color: String): ExpenseCategory =
            error("Not used by these authentication tests")
        override suspend fun createExpense(familyId: Long, input: NewExpense, idempotencyKey: String): Expense =
            error("Not used by these authentication tests")
    }
}
