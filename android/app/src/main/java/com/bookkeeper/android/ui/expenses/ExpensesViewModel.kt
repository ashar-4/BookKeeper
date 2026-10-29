package com.bookkeeper.android.ui.expenses

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.bookkeeper.android.data.auth.AuthFamily
import com.bookkeeper.android.data.expenses.Expense
import com.bookkeeper.android.data.expenses.ExpenseCategory
import com.bookkeeper.android.data.expenses.ExpenseFailure
import com.bookkeeper.android.data.expenses.ExpenseFailureReason
import com.bookkeeper.android.data.expenses.ExpenseRepository
import com.bookkeeper.android.data.expenses.ExpenseFilters
import com.bookkeeper.android.data.expenses.ExpenseSummary
import com.bookkeeper.android.data.expenses.NewExpense
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ExpenseUiError {
    NETWORK, SERVER, INVALID_RESPONSE, ACCESS_LOST, NOT_FOUND, VALIDATION, CONFLICT,
    DESCRIPTION_REQUIRED, DESCRIPTION_TOO_LONG, AMOUNT_INVALID, DATE_INVALID,
    NOTES_TOO_LONG, CATEGORY_INVALID, CATEGORY_NAME_REQUIRED, CATEGORY_NAME_TOO_LONG, SAVE_UNCERTAIN,
}

enum class ExpenseUiNotice { EXPENSE_SAVED, EXPENSE_UPDATED, EXPENSE_DELETED, EXPENSE_DELETE_UNCONFIRMED }

data class ExpenseFormState(
    val description: String = "",
    val amount: String = "",
    val date: String = "",
    val categoryId: Long? = null,
    val notes: String = "",
    val isSaving: Boolean = false,
    val uncertainOutcome: Boolean = false,
    val error: ExpenseUiError? = null,
    val editingId: Long? = null,
    val editingVersion: Long? = null,
    val requiresReload: Boolean = false,
    val duplicateWarning: List<Expense> = emptyList(),
    val duplicateCheckIncomplete: Boolean = false,
)

data class ExpenseDeleteState(
    val expense: Expense,
    val isDeleting: Boolean = false,
    val uncertainOutcome: Boolean = false,
    val error: ExpenseUiError? = null,
)

data class ExpenseUiState(
    val families: List<AuthFamily> = emptyList(),
    val isLoadingFamilies: Boolean = false,
    val hasLoadedFamilies: Boolean = false,
    val familiesError: ExpenseUiError? = null,
    val selectedFamily: AuthFamily? = null,
    val expenses: List<Expense> = emptyList(),
    val categories: List<ExpenseCategory> = emptyList(),
    val isLoadingCategories: Boolean = false,
    val categoryError: ExpenseUiError? = null,
    val categoryName: String = "",
    val isCreatingCategory: Boolean = false,
    val categoryCreationError: ExpenseUiError? = null,
    val isLoadingExpenses: Boolean = false,
    val isLoadingMore: Boolean = false,
    val expenseError: ExpenseUiError? = null,
    val nextCursor: String? = null,
    val total: Int = 0,
    val totalAmount: BigDecimal = BigDecimal.ZERO,
    val years: List<Int> = emptyList(),
    val filters: LedgerFilterState = LedgerFilterState(),
    val filteredSummary: List<ExpenseSummary> = emptyList(),
    val trendSummary: List<ExpenseSummary> = emptyList(),
    val isLoadingSummary: Boolean = false,
    val summaryError: ExpenseUiError? = null,
    val form: ExpenseFormState? = null,
    val notice: ExpenseUiNotice? = null,
    val sessionExpired: Boolean = false,
    val deleteConfirmation: ExpenseDeleteState? = null,
) {
    val isMutationLocked: Boolean get() = isCreatingCategory || deleteConfirmation != null ||
        form?.let { it.isSaving || it.uncertainOutcome } == true
}

/** All private data and pending submissions are confined to the current authenticated session. */
class ExpensesViewModel(
    private val repository: ExpenseRepository,
    private val today: () -> LocalDate = { LocalDate.now() },
    private val newKey: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(ExpenseUiState())
    val uiState: StateFlow<ExpenseUiState> = mutableUiState.asStateFlow()

    private var sessionActive = false
    private var sessionGeneration = 0L
    private var familyGeneration = 0L
    private var familiesRequest = 0L
    private var expensesRequest = 0L
    private var categoriesRequest = 0L
    private var summaryRequest = 0L
    private var dashboardActive = false
    private var summaryJob: Job? = null
    private var familiesJob: Job? = null
    private var expensesJob: Job? = null
    private var categoriesJob: Job? = null
    private var categoryCreationJob: Job? = null
    private var saveJob: Job? = null
    private var deleteJob: Job? = null
    private var pendingSubmission: Submission? = null
    private var pendingCategoryName: String? = null

    fun startSession(initialFamilies: List<AuthFamily>) {
        // The same ViewModel survives Activity recreation; retain its selection and pending save.
        if (sessionActive) return
        invalidateSession()
        sessionActive = true
        mutableUiState.value = ExpenseUiState(families = initialFamilies.distinctBy { it.id }, filters = LedgerFilterState(date = today()))
        refreshFamilies()
    }

    fun reset() {
        invalidateSession()
        mutableUiState.value = ExpenseUiState()
    }

    fun refreshFamilies() {
        if (!sessionActive) return
        val session = sessionGeneration
        val request = ++familiesRequest
        familiesJob?.cancel()
        mutableUiState.update { it.copy(isLoadingFamilies = true, familiesError = null) }
        familiesJob = viewModelScope.launch {
            try {
                val families = repository.getFamilies()
                if (!isSession(session) || request != familiesRequest) return@launch
                val selected = mutableUiState.value.selectedFamily
                val updatedSelection = families.firstOrNull { it.id == selected?.id }
                if (selected != null && updatedSelection == null) clearSelection()
                mutableUiState.update {
                    it.copy(
                        families = families,
                        hasLoadedFamilies = true,
                        selectedFamily = updatedSelection,
                        familiesError = if (selected != null && updatedSelection == null) ExpenseUiError.ACCESS_LOST else null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (isSession(session) && request == familiesRequest && !handleAccessFailure(failure)) {
                    mutableUiState.update { it.copy(familiesError = failure.uiError()) }
                }
            } finally {
                if (isSession(session) && request == familiesRequest) {
                    mutableUiState.update { it.copy(isLoadingFamilies = false) }
                }
            }
        }
    }

    fun selectFamily(family: AuthFamily) {
        if (!sessionActive || submissionLocked()) return
        val available = mutableUiState.value.families.firstOrNull { it.id == family.id } ?: return
        if (mutableUiState.value.selectedFamily?.id == available.id) return
        clearSelection()
        mutableUiState.update { it.copy(selectedFamily = available, familiesError = null) }
        refreshExpenses()
        refreshCategories()
    }

    fun backToFamilies() {
        if (submissionLocked()) return
        clearSelection()
    }

    fun rejectFamilyLink() {
        if (submissionLocked()) return
        clearSelection()
        mutableUiState.update { it.copy(familiesError = ExpenseUiError.ACCESS_LOST) }
    }

    fun onCategoryAccessFailure(sessionExpired: Boolean) {
        handleAccessFailure(ExpenseFailure(if (sessionExpired) ExpenseFailureReason.UNAUTHENTICATED else ExpenseFailureReason.FORBIDDEN))
    }

    fun categoriesChanged() {
        refreshCategories()
        refreshExpenses()
        if (dashboardActive) refreshDashboard()
    }

    fun refreshExpenses() = fetchExpenses(append = false)

    fun loadMoreExpenses() = fetchExpenses(append = true)

    private fun fetchExpenses(append: Boolean, debounce: Boolean = false) {
        val current = mutableUiState.value
        val family = current.selectedFamily ?: return
        if (!sessionActive || (append && (current.isLoadingExpenses || current.isLoadingMore || current.nextCursor == null))) return
        val cursor = if (append) current.nextCursor else null
        val filters = current.filters.toApiFilters()
        val session = sessionGeneration
        val selection = familyGeneration
        val request = ++expensesRequest
        expensesJob?.cancel()
        mutableUiState.update {
            it.copy(isLoadingExpenses = !append, isLoadingMore = append, expenseError = null)
        }
        expensesJob = viewModelScope.launch {
            try {
                if (debounce) delay(150)
                val page = repository.getExpenses(family.id, cursor, filters)
                if (!isSelection(session, selection) || request != expensesRequest) return@launch
                if (page.items.any { it.familyId != family.id } || (append && page.nextCursor == cursor)) {
                    throw ExpenseFailure(ExpenseFailureReason.INVALID_RESPONSE)
                }
                mutableUiState.update {
                    it.copy(
                        expenses = (if (append) it.expenses + page.items else page.items).distinctBy { expense -> expense.id },
                        nextCursor = page.nextCursor,
                        total = page.total,
                        totalAmount = page.totalAmount,
                        years = page.years,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (isSelection(session, selection) && request == expensesRequest && !handleAccessFailure(failure)) {
                    // Keep the last successfully loaded page available during transient failures.
                    mutableUiState.update { it.copy(expenseError = failure.uiError()) }
                }
            } finally {
                if (isSelection(session, selection) && request == expensesRequest) {
                    mutableUiState.update { it.copy(isLoadingExpenses = false, isLoadingMore = false) }
                }
            }
        }
    }

    fun updateSearch(query: String) = changeFilters(mutableUiState.value.filters.copy(query = query.take(200)), debounce = true)

    fun filterCategory(id: Long?) {
        val state = mutableUiState.value
        if (id != null && state.categories.none { it.id == id }) return
        changeFilters(state.filters.copy(categoryId = id))
    }

    fun filterPeriod(period: ExpensePeriod) = changeFilters(mutableUiState.value.filters.copy(period = period, date = today()))

    fun filterDate(date: LocalDate) {
        if (date.year !in 1..9998) return
        changeFilters(mutableUiState.value.filters.copy(date = date))
    }

    fun clearFilters() = changeFilters(LedgerFilterState(period = ExpensePeriod.ALL, date = today()))

    private fun changeFilters(filters: LedgerFilterState, debounce: Boolean = false) {
        val current = mutableUiState.value
        if (!sessionActive || current.selectedFamily == null || submissionLocked() || filters == current.filters) return
        // Never display a previous query's rows or allow its cursor under new filters.
        ++summaryRequest
        summaryJob?.cancel()
        mutableUiState.update {
            it.copy(filters = filters, expenses = emptyList(), nextCursor = null, total = 0,
                totalAmount = BigDecimal.ZERO, filteredSummary = emptyList(), trendSummary = emptyList(), summaryError = null)
        }
        fetchExpenses(append = false, debounce = debounce)
        if (dashboardActive) refreshDashboard(debounce)
    }

    fun setDashboardActive(active: Boolean) {
        if (dashboardActive == active) return
        dashboardActive = active
        if (active) refreshDashboard()
    }

    fun refreshDashboard(debounce: Boolean = false) {
        val current = mutableUiState.value
        val family = current.selectedFamily ?: return
        if (!sessionActive) return
        val session = sessionGeneration
        val selection = familyGeneration
        val request = ++summaryRequest
        val filters = current.filters.toApiFilters()
        // These four cards ignore the selected period/search, exactly as on the web.
        val trendFilters = ExpenseFilters(categoryId = filters.categoryId,
            from = today().withDayOfMonth(1).minusMonths(6), toExclusive = today().withDayOfMonth(1).plusMonths(1))
        summaryJob?.cancel()
        mutableUiState.update { it.copy(isLoadingSummary = true, summaryError = null) }
        summaryJob = viewModelScope.launch {
            try {
                if (debounce) delay(150)
                val (filtered, trends) = coroutineScope {
                    val filtered = async { repository.getExpenseSummary(family.id, filters) }
                    val trends = async { repository.getExpenseSummary(family.id, trendFilters) }
                    filtered.await() to trends.await()
                }
                if (!isSelection(session, selection) || request != summaryRequest) return@launch
                mutableUiState.update { it.copy(filteredSummary = filtered, trendSummary = trends) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (isSelection(session, selection) && request == summaryRequest && !handleAccessFailure(failure)) {
                    mutableUiState.update { it.copy(summaryError = failure.uiError()) }
                }
            } finally {
                if (isSelection(session, selection) && request == summaryRequest) {
                    mutableUiState.update { it.copy(isLoadingSummary = false) }
                }
            }
        }
    }

    fun refreshCategories() {
        val family = mutableUiState.value.selectedFamily ?: return
        if (!sessionActive || mutableUiState.value.isCreatingCategory) return
        val session = sessionGeneration
        val selection = familyGeneration
        val request = ++categoriesRequest
        categoriesJob?.cancel()
        mutableUiState.update { it.copy(isLoadingCategories = true, categoryError = null) }
        categoriesJob = viewModelScope.launch {
            try {
                val categories = repository.getCategories(family.id)
                if (!isSelection(session, selection) || request != categoriesRequest) return@launch
                if (categories.any { it.familyId != family.id }) throw ExpenseFailure(ExpenseFailureReason.INVALID_RESPONSE)
                mutableUiState.update { it.copy(categories = categories) }
                val activeFilters = mutableUiState.value.filters
                if (activeFilters.categoryId != null && categories.none { it.id == activeFilters.categoryId }) {
                    changeFilters(activeFilters.copy(categoryId = null))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (isSelection(session, selection) && request == categoriesRequest && !handleAccessFailure(failure)) {
                    mutableUiState.update { it.copy(categoryError = failure.uiError()) }
                }
            } finally {
                if (isSelection(session, selection) && request == categoriesRequest) {
                    mutableUiState.update { it.copy(isLoadingCategories = false) }
                }
            }
        }
    }

    fun openAddExpense() {
        if (!sessionActive || submissionLocked() || mutableUiState.value.selectedFamily == null || mutableUiState.value.form != null) return
        pendingSubmission = null
        pendingCategoryName = null
        mutableUiState.update {
            it.copy(form = ExpenseFormState(date = today().toString()), notice = null, categoryName = "", categoryCreationError = null)
        }
        // Web-created categories should be available without leaving and reopening the family.
        refreshCategories()
    }

    fun openEditExpense(expense: Expense) {
        val current = mutableUiState.value
        if (!sessionActive || submissionLocked() || current.form != null ||
            expense.familyId != current.selectedFamily?.id || expense.id <= 0 || expense.version <= 0) return
        pendingSubmission = null
        pendingCategoryName = null
        mutableUiState.update {
            it.copy(form = expense.toForm(), notice = null, categoryName = "", categoryCreationError = null)
        }
        refreshCategories()
    }

    /** Reload replaces a conflicting draft only after an explicit user action. */
    fun reloadEditExpense() {
        val current = mutableUiState.value
        val form = current.form ?: return
        val family = current.selectedFamily ?: return
        val id = form.editingId ?: return
        if (!sessionActive || submissionLocked()) return
        val session = sessionGeneration
        val selection = familyGeneration
        mutableUiState.update { it.copy(form = form.copy(isSaving = true, error = null, duplicateWarning = emptyList(), duplicateCheckIncomplete = false)) }
        saveJob = viewModelScope.launch {
            try {
                val latest = repository.getExpense(family.id, id)
                if (!isSelection(session, selection)) return@launch
                requireExpense(latest, family.id, id)
                pendingSubmission = null
                mutableUiState.update { it.copy(form = latest.toForm()) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (isSelection(session, selection) && !handleAccessFailure(failure)) {
                    mutableUiState.update { it.copy(form = it.form?.copy(error = failure.uiError())) }
                }
            } finally {
                if (isSelection(session, selection)) mutableUiState.update { it.copy(form = it.form?.copy(isSaving = false)) }
            }
        }
    }

    fun closeAddExpense() {
        if (submissionLocked()) return
        pendingSubmission = null
        pendingCategoryName = null
        mutableUiState.update { it.copy(form = null, categoryName = "", categoryCreationError = null) }
    }

    fun updateDescription(value: String) = editForm { it.copy(description = value) }
    fun updateAmount(value: String) = editForm { it.copy(amount = value) }
    fun updateDate(value: String) = editForm { it.copy(date = value) }
    fun updateNotes(value: String) = editForm { it.copy(notes = value) }

    fun selectCategory(id: Long?) {
        val current = mutableUiState.value
        if (id != null && current.categories.none { it.id == id && it.familyId == current.selectedFamily?.id }) return
        editForm { it.copy(categoryId = id) }
    }

    fun updateCategoryName(value: String) {
        if (submissionLocked() || mutableUiState.value.form == null) return
        mutableUiState.update { it.copy(categoryName = value, categoryCreationError = null) }
    }

    fun dismissCategoryCreationError() {
        if (mutableUiState.value.isCreatingCategory) return
        mutableUiState.update { it.copy(categoryCreationError = null) }
    }

    fun createCategory() {
        val current = mutableUiState.value
        val family = current.selectedFamily ?: return
        if (!sessionActive || current.form == null || submissionLocked()) return
        val name = current.categoryName.trim()
        val validation = when {
            name.isEmpty() -> ExpenseUiError.CATEGORY_NAME_REQUIRED
            name.length > 1000 -> ExpenseUiError.CATEGORY_NAME_TOO_LONG
            else -> null
        }
        if (validation != null) {
            mutableUiState.update { it.copy(categoryCreationError = validation) }
            return
        }
        // Names are case sensitive in the database. Reuse only an exact match in this family.
        current.categories.firstOrNull { it.familyId == family.id && it.name == name }?.let {
            categoryCreated(it)
            return
        }

        val session = sessionGeneration
        val selection = familyGeneration
        val reconcileFirst = pendingCategoryName == name
        pendingCategoryName = name
        // Invalidate an older GET before its snapshot can replace a newly created category.
        categoriesRequest++
        categoriesJob?.cancel()
        mutableUiState.update {
            it.copy(categoryName = name, isCreatingCategory = true, isLoadingCategories = false, categoryCreationError = null)
        }
        categoryCreationJob = viewModelScope.launch {
            var postAttempted = false
            try {
                if (reconcileFirst) {
                    val existing = reconcileCategory(family.id, name, session, selection)
                    if (!isSelection(session, selection)) return@launch
                    if (existing != null) {
                        categoryCreated(existing)
                        return@launch
                    }
                }
                postAttempted = true
                val created = repository.createCategory(family.id, name)
                if (!isSelection(session, selection)) return@launch
                if (created.familyId != family.id || created.name != name) {
                    throw ExpenseFailure(ExpenseFailureReason.INVALID_RESPONSE)
                }
                categoryCreated(created)
            } catch (cancelled: CancellationException) {
                if (isSelection(session, selection)) {
                    // The POST may have committed. A subsequent explicit retry reconciles first.
                    mutableUiState.update { it.copy(categoryCreationError = ExpenseUiError.NETWORK) }
                }
                throw cancelled
            } catch (failure: Exception) {
                if (!isSelection(session, selection) || handleAccessFailure(failure)) return@launch
                val reason = (failure as? ExpenseFailure)?.reason
                val needsReconciliation = postAttempted &&
                    (reason == null || reason in AMBIGUOUS_FAILURES || reason == ExpenseFailureReason.VALIDATION)
                if (needsReconciliation) {
                    try {
                        val existing = reconcileCategory(family.id, name, session, selection)
                        if (!isSelection(session, selection)) return@launch
                        if (existing != null) {
                            categoryCreated(existing)
                            return@launch
                        }
                    } catch (cancelled: CancellationException) {
                        if (isSelection(session, selection)) {
                            mutableUiState.update { it.copy(categoryCreationError = ExpenseUiError.NETWORK) }
                        }
                        throw cancelled
                    } catch (reconciliationFailure: Exception) {
                        if (!isSelection(session, selection) || handleAccessFailure(reconciliationFailure)) return@launch
                        mutableUiState.update { it.copy(categoryCreationError = reconciliationFailure.uiError()) }
                        return@launch
                    }
                }
                mutableUiState.update { it.copy(categoryCreationError = failure.uiError()) }
            } finally {
                if (isSelection(session, selection)) mutableUiState.update { it.copy(isCreatingCategory = false) }
            }
        }
    }

    private suspend fun reconcileCategory(familyId: Long, name: String, session: Long, selection: Long): ExpenseCategory? {
        val categories = repository.getCategories(familyId)
        if (!isSelection(session, selection)) return null
        if (categories.any { it.familyId != familyId }) throw ExpenseFailure(ExpenseFailureReason.INVALID_RESPONSE)
        mutableUiState.update { it.copy(categories = categories, categoryError = null) }
        return categories.firstOrNull { it.name == name }
    }

    private fun categoryCreated(category: ExpenseCategory) {
        pendingCategoryName = null
        pendingSubmission = null
        mutableUiState.update {
            it.copy(
                categories = (it.categories.filterNot { value -> value.id == category.id } + category).sortedBy { value -> value.name },
                categoryName = "", categoryCreationError = null, categoryError = null,
                form = it.form?.let { form -> form.copy(categoryId = category.id,
                    error = if (form.requiresReload) form.error else null, duplicateWarning = emptyList(), duplicateCheckIncomplete = false) },
            )
        }
    }

    private fun editForm(edit: (ExpenseFormState) -> ExpenseFormState) {
        if (submissionLocked()) return
        pendingSubmission = null
        mutableUiState.update { state -> state.copy(form = state.form?.let {
            edit(it).copy(error = if (it.requiresReload) it.error else null, duplicateWarning = emptyList(), duplicateCheckIncomplete = false)
        }) }
    }

    fun saveExpense() {
        val current = mutableUiState.value
        val family = current.selectedFamily ?: return
        val form = current.form ?: return
        if (!sessionActive || form.isSaving || current.isCreatingCategory || current.deleteConfirmation != null || form.requiresReload) return
        val submission = pendingSubmission ?: run {
            val error = validate(form, family.id)
            if (error != null) {
                mutableUiState.update { it.copy(form = form.copy(error = error)) }
                return
            }
            Submission(
                familyId = family.id,
                input = NewExpense(
                    description = form.description.trim(), amount = form.amount.trim().toBigDecimal(),
                    date = LocalDate.parse(form.date), categoryId = form.categoryId,
                    notes = form.notes.takeUnless { it.isEmpty() },
                ),
                key = newKey(),
                editingId = form.editingId,
                version = form.editingVersion,
            ).also { pendingSubmission = it }
        }
        submitExpense(submission, checkDuplicates = !form.uncertainOutcome)
    }

    fun confirmSaveDespiteDuplicates() {
        val form = mutableUiState.value.form ?: return
        val submission = pendingSubmission ?: return
        if (submissionLocked() || (form.duplicateWarning.isEmpty() && !form.duplicateCheckIncomplete) || form.requiresReload) return
        submitExpense(submission, checkDuplicates = false)
    }

    fun dismissDuplicateWarning() {
        if (submissionLocked()) return
        pendingSubmission = null
        mutableUiState.update { it.copy(form = it.form?.copy(duplicateWarning = emptyList(), duplicateCheckIncomplete = false)) }
    }

    private fun submitExpense(submission: Submission, checkDuplicates: Boolean) {
        val session = sessionGeneration
        val selection = familyGeneration
        // Synchronous guard prevents double taps, and immutable submission survives ambiguous retries.
        mutableUiState.update { it.copy(form = it.form?.copy(isSaving = true, error = null, duplicateWarning = emptyList(), duplicateCheckIncomplete = false)) }
        saveJob = viewModelScope.launch {
            var writeAttempted = false
            try {
                if (checkDuplicates) {
                    val duplicates = findDuplicates(submission, session, selection)
                    if (!isSelection(session, selection)) return@launch
                    if (duplicates.matches.isNotEmpty() || duplicates.incomplete) {
                        mutableUiState.update { it.copy(form = it.form?.copy(isSaving = false,
                            duplicateWarning = duplicates.matches, duplicateCheckIncomplete = duplicates.incomplete)) }
                        return@launch
                    }
                }
                if (submission.editingId != null && submission.needsReconciliation) {
                    val latest = repository.getExpense(submission.familyId, submission.editingId)
                    if (!isSelection(session, selection)) return@launch
                    requireExpense(latest, submission.familyId, submission.editingId)
                    if (latest.version > submission.version!! && latest.matches(submission.input)) {
                        expenseSaved(submission)
                        return@launch
                    }
                    if (latest.version != submission.version) throw ExpenseFailure(ExpenseFailureReason.CONFLICT)
                }
                writeAttempted = true
                val saved = if (submission.editingId != null) {
                    repository.updateExpense(submission.familyId, submission.editingId, submission.input, submission.version!!)
                } else repository.createExpense(submission.familyId, submission.input, submission.key)
                if (!isSelection(session, selection)) return@launch
                requireExpense(saved, submission.familyId, submission.editingId)
                if (submission.editingId != null && saved.version <= submission.version!!) throw ExpenseFailure(ExpenseFailureReason.INVALID_RESPONSE)
                if (submission.editingId != null && !saved.matches(submission.input)) throw ExpenseFailure(ExpenseFailureReason.CONFLICT)
                expenseSaved(submission)
            } catch (cancelled: CancellationException) {
                if (isSelection(session, selection)) {
                    if (writeAttempted || submission.needsReconciliation) {
                        pendingSubmission = submission.copy(needsReconciliation = submission.editingId != null)
                        markSaveUncertain()
                    } else {
                        pendingSubmission = null
                        mutableUiState.update { it.copy(form = it.form?.copy(isSaving = false)) }
                    }
                }
                throw cancelled
            } catch (failure: Exception) {
                if (!isSelection(session, selection) || handleAccessFailure(failure)) return@launch
                val reason = (failure as? ExpenseFailure)?.reason
                if ((writeAttempted || submission.needsReconciliation) && (reason == null || reason in AMBIGUOUS_FAILURES)) {
                    pendingSubmission = submission.copy(needsReconciliation = submission.editingId != null)
                    markSaveUncertain()
                } else {
                    pendingSubmission = null
                    mutableUiState.update {
                        it.copy(form = it.form?.copy(isSaving = false, uncertainOutcome = false, error = failure.uiError(),
                            requiresReload = submission.editingId != null && reason in setOf(ExpenseFailureReason.CONFLICT, ExpenseFailureReason.NOT_FOUND)))
                    }
                }
            }
        }
    }

    private suspend fun findDuplicates(submission: Submission, session: Long, selection: Long): DuplicateCheck {
        val found = linkedMapOf<Long, Expense>()
        val seen = mutableSetOf<String>()
        var cursor: String? = null
        val filters = ExpenseFilters(categoryId = submission.input.categoryId,
            from = submission.input.date, toExclusive = submission.input.date.plusDays(1).takeIf { it.year <= 9999 })
        repeat(DUPLICATE_PAGE_LIMIT) {
            val page = repository.getExpenses(submission.familyId, cursor, filters)
            if (!isSelection(session, selection)) return DuplicateCheck(emptyList(), incomplete = false)
            if (page.items.any { it.familyId != submission.familyId }) throw ExpenseFailure(ExpenseFailureReason.INVALID_RESPONSE)
            for (expense in page.items) {
                if (expense.id != submission.editingId && expense.date == submission.input.date &&
                    (expense.amount - submission.input.amount).abs() < BigDecimal("0.01") &&
                    (submission.input.categoryId == null || expense.categoryId == submission.input.categoryId)) {
                    found[expense.id] = expense
                    // A small sample is enough to request confirmation; never claim an overall count.
                    if (found.size == DUPLICATE_SAMPLE_LIMIT) return DuplicateCheck(found.values.toList(), incomplete = false)
                }
            }
            val next = page.nextCursor ?: return DuplicateCheck(found.values.toList(), incomplete = false)
            if (!seen.add(next)) throw ExpenseFailure(ExpenseFailureReason.INVALID_RESPONSE)
            cursor = next
        }
        // An expensive date must not lock the editor indefinitely or imply a complete scan.
        return DuplicateCheck(found.values.toList(), incomplete = true)
    }

    private fun expenseSaved(submission: Submission) {
        pendingSubmission = null
        mutableUiState.update { it.copy(form = null, notice = if (submission.editingId == null) ExpenseUiNotice.EXPENSE_SAVED else ExpenseUiNotice.EXPENSE_UPDATED) }
        // Read failures are separate from an already confirmed mutation.
        refreshExpenses()
        if (dashboardActive) refreshDashboard()
    }

    fun requestDeleteExpense(expense: Expense) {
        val current = mutableUiState.value
        if (!sessionActive || submissionLocked() || current.form != null || expense.familyId != current.selectedFamily?.id || expense.id <= 0) return
        mutableUiState.update { it.copy(deleteConfirmation = ExpenseDeleteState(expense), notice = null) }
    }

    fun cancelDeleteExpense() {
        val confirmation = mutableUiState.value.deleteConfirmation ?: return
        if (confirmation.isDeleting) return
        mutableUiState.update { it.copy(deleteConfirmation = null,
            notice = if (confirmation.uncertainOutcome) ExpenseUiNotice.EXPENSE_DELETE_UNCONFIRMED else it.notice) }
        if (confirmation.uncertainOutcome) refreshExpenses()
    }

    fun confirmDeleteExpense() {
        val confirmation = mutableUiState.value.deleteConfirmation ?: return
        if (!sessionActive || confirmation.isDeleting) return
        val expense = confirmation.expense
        if (mutableUiState.value.selectedFamily?.id != expense.familyId) return
        val session = sessionGeneration
        val selection = familyGeneration
        mutableUiState.update { it.copy(deleteConfirmation = confirmation.copy(isDeleting = true, error = null)) }
        deleteJob = viewModelScope.launch {
            var deleteAttempted = false
            try {
                if (confirmation.uncertainOutcome && deleteAlreadyAbsent(expense)) {
                    if (isSelection(session, selection)) expenseDeleted(expense)
                    return@launch
                }
                if (!isSelection(session, selection)) return@launch
                deleteAttempted = true
                repository.deleteExpense(expense.familyId, expense.id)
                if (isSelection(session, selection)) expenseDeleted(expense)
            } catch (cancelled: CancellationException) {
                if (isSelection(session, selection)) markDeleteUncertain(ExpenseUiError.NETWORK)
                throw cancelled
            } catch (failure: Exception) {
                if (!isSelection(session, selection) || handleAccessFailure(failure)) return@launch
                val reason = (failure as? ExpenseFailure)?.reason
                if (reason == ExpenseFailureReason.NOT_FOUND) {
                    expenseDeleted(expense)
                } else if (reason == null || reason in AMBIGUOUS_FAILURES) {
                    if (!deleteAttempted) {
                        markDeleteUncertain(failure.uiError())
                        return@launch
                    }
                    try {
                        if (deleteAlreadyAbsent(expense)) {
                            if (isSelection(session, selection)) expenseDeleted(expense)
                            return@launch
                        }
                    } catch (cancelled: CancellationException) {
                        if (isSelection(session, selection)) markDeleteUncertain(ExpenseUiError.NETWORK)
                        throw cancelled
                    } catch (reconciliation: Exception) {
                        if (!isSelection(session, selection) || handleAccessFailure(reconciliation)) return@launch
                    }
                    if (isSelection(session, selection)) markDeleteUncertain(failure.uiError())
                } else {
                    mutableUiState.update { it.copy(deleteConfirmation = it.deleteConfirmation?.copy(isDeleting = false, error = failure.uiError())) }
                }
            }
        }
    }

    private suspend fun deleteAlreadyAbsent(expense: Expense): Boolean = try {
        requireExpense(repository.getExpense(expense.familyId, expense.id), expense.familyId, expense.id)
        false
    } catch (failure: ExpenseFailure) {
        if (failure.reason == ExpenseFailureReason.NOT_FOUND) true else throw failure
    }

    private fun expenseDeleted(expense: Expense) {
        mutableUiState.update { current ->
            val visible = current.expenses.firstOrNull { it.id == expense.id }
            current.copy(deleteConfirmation = null, notice = ExpenseUiNotice.EXPENSE_DELETED,
                expenses = current.expenses.filterNot { it.id == expense.id },
                total = if (visible != null) (current.total - 1).coerceAtLeast(0) else current.total,
                totalAmount = if (visible != null) (current.totalAmount - visible.amount).max(BigDecimal.ZERO) else current.totalAmount)
        }
        refreshExpenses()
        if (dashboardActive) refreshDashboard()
    }

    private fun markDeleteUncertain(error: ExpenseUiError) {
        mutableUiState.update { it.copy(deleteConfirmation = it.deleteConfirmation?.copy(isDeleting = false, uncertainOutcome = true, error = error)) }
    }

    private fun requireExpense(expense: Expense, familyId: Long, id: Long? = null) {
        if (expense.familyId != familyId || expense.id <= 0 || expense.version <= 0 || (id != null && expense.id != id)) {
            throw ExpenseFailure(ExpenseFailureReason.INVALID_RESPONSE)
        }
    }

    private fun Expense.toForm() = ExpenseFormState(
        description = description, amount = amount.toPlainString(), date = date.toString(), categoryId = categoryId,
        notes = notes.orEmpty(), editingId = id, editingVersion = version,
    )

    private fun Expense.matches(input: NewExpense) = description == input.description && amount.compareTo(input.amount) == 0 &&
        date == input.date && categoryId == input.categoryId && notes.orEmpty() == input.notes.orEmpty()

    fun dismissNotice() {
        mutableUiState.update { it.copy(notice = null) }
    }

    private fun markSaveUncertain() {
        mutableUiState.update { it.copy(form = it.form?.copy(isSaving = false, uncertainOutcome = true, error = ExpenseUiError.SAVE_UNCERTAIN)) }
    }

    private fun validate(form: ExpenseFormState, familyId: Long): ExpenseUiError? {
        if (form.description.isBlank()) return ExpenseUiError.DESCRIPTION_REQUIRED
        if (form.description.trim().length > 1000) return ExpenseUiError.DESCRIPTION_TOO_LONG
        val amount = form.amount.trim().takeIf { AMOUNT_PATTERN.matches(it) }?.toBigDecimalOrNull()
        if (amount == null || amount <= BigDecimal.ZERO || amount > MAX_AMOUNT) return ExpenseUiError.AMOUNT_INVALID
        if (!DATE_PATTERN.matches(form.date) || runCatching { LocalDate.parse(form.date) }.isFailure) return ExpenseUiError.DATE_INVALID
        if (form.notes.length > 4000) return ExpenseUiError.NOTES_TOO_LONG
        if (form.categoryId != null && mutableUiState.value.categories.none { it.id == form.categoryId && it.familyId == familyId }) return ExpenseUiError.CATEGORY_INVALID
        return null
    }

    private fun handleAccessFailure(failure: Exception): Boolean = when ((failure as? ExpenseFailure)?.reason) {
        ExpenseFailureReason.UNAUTHENTICATED -> {
            invalidateSession()
            mutableUiState.value = ExpenseUiState(sessionExpired = true)
            true
        }
        ExpenseFailureReason.FORBIDDEN -> {
            val lostFamily = mutableUiState.value.selectedFamily?.id
            clearSelection()
            mutableUiState.update { it.copy(families = it.families.filterNot { family -> family.id == lostFamily }, familiesError = ExpenseUiError.ACCESS_LOST) }
            true
        }
        else -> false
    }

    private fun clearSelection() {
        familyGeneration++
        dashboardActive = false
        ++summaryRequest
        summaryJob?.cancel()
        expensesJob?.cancel()
        categoriesJob?.cancel()
        categoryCreationJob?.cancel()
        saveJob?.cancel()
        deleteJob?.cancel()
        pendingSubmission = null
        pendingCategoryName = null
        mutableUiState.update {
            ExpenseUiState(families = it.families, isLoadingFamilies = it.isLoadingFamilies, hasLoadedFamilies = it.hasLoadedFamilies,
                familiesError = it.familiesError,
                filters = LedgerFilterState(date = today()))
        }
    }

    private fun invalidateSession() {
        sessionActive = false
        sessionGeneration++
        familyGeneration++
        dashboardActive = false
        ++summaryRequest
        summaryJob?.cancel()
        familiesJob?.cancel()
        expensesJob?.cancel()
        categoriesJob?.cancel()
        categoryCreationJob?.cancel()
        saveJob?.cancel()
        deleteJob?.cancel()
        pendingSubmission = null
        pendingCategoryName = null
    }

    private fun isSession(generation: Long) = sessionActive && generation == sessionGeneration
    private fun isSelection(session: Long, selection: Long) = isSession(session) && selection == familyGeneration
    private fun submissionLocked() = mutableUiState.value.isMutationLocked

    private data class Submission(val familyId: Long, val input: NewExpense, val key: String,
        val editingId: Long? = null, val version: Long? = null, val needsReconciliation: Boolean = false)
    private data class DuplicateCheck(val matches: List<Expense>, val incomplete: Boolean)

    companion object {
        private val AMOUNT_PATTERN = Regex("(?:[0-9]+(?:\\.[0-9]{1,2})?|\\.[0-9]{1,2})")
        private val DATE_PATTERN = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
        private val MAX_AMOUNT = BigDecimal("10000000000")
        private const val DUPLICATE_SAMPLE_LIMIT = 5
        private const val DUPLICATE_PAGE_LIMIT = 20
        private val AMBIGUOUS_FAILURES = setOf(ExpenseFailureReason.NETWORK, ExpenseFailureReason.SERVER, ExpenseFailureReason.INVALID_RESPONSE)

        fun factory(repository: ExpenseRepository): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(ExpensesViewModel::class.java))
                @Suppress("UNCHECKED_CAST")
                return ExpensesViewModel(repository) as T
            }
        }
    }
}

private fun Exception.uiError(): ExpenseUiError = when ((this as? ExpenseFailure)?.reason) {
    ExpenseFailureReason.NETWORK -> ExpenseUiError.NETWORK
    ExpenseFailureReason.INVALID_RESPONSE -> ExpenseUiError.INVALID_RESPONSE
    ExpenseFailureReason.FORBIDDEN -> ExpenseUiError.ACCESS_LOST
    ExpenseFailureReason.NOT_FOUND -> ExpenseUiError.NOT_FOUND
    ExpenseFailureReason.VALIDATION -> ExpenseUiError.VALIDATION
    ExpenseFailureReason.CONFLICT -> ExpenseUiError.CONFLICT
    else -> ExpenseUiError.SERVER
}
