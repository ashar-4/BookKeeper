package com.bookkeeper.android.data.expenses

import com.bookkeeper.android.data.auth.AuthFamily
import java.math.BigDecimal
import java.time.LocalDate

interface ExpenseRepository {
    suspend fun getFamilies(): List<AuthFamily>
    suspend fun getExpenses(
        familyId: Long,
        cursor: String? = null,
        filters: ExpenseFilters = ExpenseFilters(),
    ): ExpensePage
    suspend fun getExpense(familyId: Long, id: Long): Expense
    suspend fun getExpenseSummary(familyId: Long, filters: ExpenseFilters = ExpenseFilters()): List<ExpenseSummary>
    suspend fun getCategories(familyId: Long): List<ExpenseCategory>
    suspend fun createCategory(familyId: Long, name: String, color: String = "#6b7280"): ExpenseCategory
    suspend fun updateCategoryColor(familyId: Long, id: Long, color: String): ExpenseCategory
    suspend fun deleteCategory(familyId: Long, id: Long)
    suspend fun createExpense(familyId: Long, input: NewExpense, idempotencyKey: String): Expense
    suspend fun updateExpense(familyId: Long, id: Long, input: NewExpense, version: Long): Expense
    suspend fun deleteExpense(familyId: Long, id: Long)
}

/** Dates use the same inclusive start and exclusive end as the server. */
data class ExpenseFilters(
    val categoryId: Long? = null,
    val from: LocalDate? = null,
    val toExclusive: LocalDate? = null,
    val query: String = "",
)

/** A monthly aggregate is a chart projection, without an editable expense ID. */
data class ExpenseSummary(
    val date: LocalDate,
    val categoryId: Long?,
    val categoryName: String?,
    val categoryColor: String?,
    val amount: BigDecimal,
)

data class Expense(
    val id: Long,
    val familyId: Long,
    val description: String,
    val amount: BigDecimal,
    val date: LocalDate,
    val categoryId: Long?,
    val categoryName: String?,
    val notes: String?,
    val categoryColor: String? = null,
    val version: Long = 1,
)

data class ExpenseCategory(val id: Long, val familyId: Long, val name: String, val color: String = "#6b7280")

data class ExpensePage(
    val items: List<Expense>,
    val nextCursor: String?,
    val total: Int,
    val totalAmount: BigDecimal,
    val years: List<Int> = emptyList(),
)

data class NewExpense(
    val description: String,
    val amount: BigDecimal,
    val date: LocalDate,
    val categoryId: Long?,
    val notes: String?,
)

enum class ExpenseFailureReason {
    NETWORK, UNAUTHENTICATED, FORBIDDEN, NOT_FOUND, VALIDATION, CONFLICT, SERVER, INVALID_RESPONSE,
}

/** Safe classifications only: never expose raw server content or request data. */
class ExpenseFailure(val reason: ExpenseFailureReason) : Exception(reason.name)
