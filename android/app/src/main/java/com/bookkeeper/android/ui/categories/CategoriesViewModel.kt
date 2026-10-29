package com.bookkeeper.android.ui.categories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.bookkeeper.android.data.expenses.ExpenseCategory
import com.bookkeeper.android.data.expenses.ExpenseFailure
import com.bookkeeper.android.data.expenses.ExpenseFailureReason
import com.bookkeeper.android.data.expenses.ExpenseRepository
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CategoryManagementError {
    NETWORK, SERVER, INVALID_RESPONSE, VALIDATION, NAME_REQUIRED, NAME_TOO_LONG,
    COLOR_INVALID, NOT_FOUND, OUTCOME_UNCERTAIN, OUTCOME_CANCELED,
}

data class CategoryManagementUiState(
    val familyId: Long? = null,
    val categories: List<ExpenseCategory> = emptyList(),
    val isLoading: Boolean = false,
    val isMutating: Boolean = false,
    val uncertainOutcome: Boolean = false,
    val error: CategoryManagementError? = null,
    val draftName: String = "",
    val draftColor: String = DEFAULT_CATEGORY_COLOR,
    val pendingDelete: ExpenseCategory? = null,
    val changeRevision: Long = 0,
    val sessionExpired: Boolean = false,
    val accessLost: Boolean = false,
) {
    // An unresolved response must not trap the user on this screen while offline.
    val isBusy: Boolean get() = isMutating
    val canEdit: Boolean get() = !isMutating && !uncertainOutcome
}

/** Commands, responses, and drafts belong only to the current family/session lifetime. */
class CategoriesViewModel(private val repository: ExpenseRepository) : ViewModel() {
    private val state = MutableStateFlow(CategoryManagementUiState())
    val uiState: StateFlow<CategoryManagementUiState> = state.asStateFlow()
    val isBusy: Boolean get() = state.value.isBusy
    private var generation = 0L
    private var readRequest = 0L
    private var readJob: Job? = null
    private var mutationJob: Job? = null
    private var pendingCommand: CategoryCommand? = null

    fun startFamily(familyId: Long) {
        require(familyId > 0)
        if (state.value.familyId == familyId) return
        reset()
        state.value = CategoryManagementUiState(familyId = familyId)
        refresh()
    }

    fun reset() {
        generation++
        readRequest++
        readJob?.cancel()
        mutationJob?.cancel()
        pendingCommand = null
        state.value = CategoryManagementUiState()
    }

    fun refresh() {
        val familyId = state.value.familyId ?: return
        if (state.value.isMutating) return
        if (state.value.uncertainOutcome) {
            reconcilePendingMutation()
            return
        }
        val session = generation
        val request = ++readRequest
        readJob?.cancel()
        state.update { it.copy(isLoading = true, error = null) }
        readJob = viewModelScope.launch {
            try {
                val categories = checkedCategories(repository.getCategories(familyId), familyId)
                if (isCurrent(session, familyId) && request == readRequest) {
                    state.update { it.copy(categories = categories) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (isCurrent(session, familyId) && request == readRequest && !handleAccessFailure(failure)) {
                    state.update { it.copy(error = failure.uiError()) }
                }
            } finally {
                if (isCurrent(session, familyId) && request == readRequest) state.update { it.copy(isLoading = false) }
            }
        }
    }

    fun updateName(value: String) {
        if (state.value.canEdit) state.update { it.copy(draftName = value, error = null) }
    }

    fun updateColor(value: String) {
        if (state.value.canEdit) state.update { it.copy(draftColor = value, error = null) }
    }

    fun createCategory() {
        val current = state.value
        if (current.familyId == null || !current.canEdit) return
        val name = current.draftName.trim()
        val color = canonicalCategoryColor(current.draftColor)
        val error = when {
            name.isEmpty() -> CategoryManagementError.NAME_REQUIRED
            name.length > 1000 -> CategoryManagementError.NAME_TOO_LONG
            color == null -> CategoryManagementError.COLOR_INVALID
            else -> null
        }
        if (error != null) {
            state.update { it.copy(error = error) }
            return
        }
        beginMutation(CategoryCommand.Create(name, checkNotNull(color)))
    }

    fun recolorCategory(categoryId: Long, color: String) {
        val current = state.value
        if (current.familyId == null || !current.canEdit || current.categories.none { it.id == categoryId }) return
        val normalized = canonicalCategoryColor(color)
        if (normalized == null) {
            state.update { it.copy(error = CategoryManagementError.COLOR_INVALID) }
            return
        }
        if (current.categories.first { it.id == categoryId }.color.equals(normalized, ignoreCase = true)) return
        beginMutation(CategoryCommand.Recolor(categoryId, normalized))
    }

    fun requestDelete(category: ExpenseCategory) {
        val current = state.value
        if (!current.canEdit) return
        val stored = current.categories.firstOrNull { it.id == category.id && it.familyId == category.familyId } ?: return
        state.update { it.copy(pendingDelete = stored, error = null) }
    }

    fun dismissDelete() {
        if (!state.value.isMutating) state.update { it.copy(pendingDelete = null) }
    }

    fun confirmDelete() {
        val current = state.value
        if (!current.canEdit) return
        val category = current.pendingDelete ?: return
        beginMutation(CategoryCommand.Delete(category.id))
    }

    /** Check status is always read-only. A successful match confirms the original request. */
    fun reconcilePendingMutation() = resolvePending(retry = false)

    /** An explicit retry first reads the latest state, then repeats only an unobserved command. */
    fun retryPendingMutation() = resolvePending(retry = true)

    fun cancelPendingMutation() {
        if (state.value.isMutating || !state.value.uncertainOutcome) return
        pendingCommand = null
        state.update {
            it.copy(uncertainOutcome = false, error = CategoryManagementError.OUTCOME_CANCELED,
                pendingDelete = null, changeRevision = it.changeRevision + 1)
        }
    }

    private fun beginMutation(command: CategoryCommand) {
        val familyId = state.value.familyId ?: return
        val session = generation
        pendingCommand = command
        invalidateReads()
        state.update { it.copy(isMutating = true, error = null) }
        mutationJob = viewModelScope.launch {
            executeMutation(command, familyId, session)
        }
    }

    private fun resolvePending(retry: Boolean) {
        val current = state.value
        val familyId = current.familyId ?: return
        val command = pendingCommand ?: return
        if (!current.uncertainOutcome || current.isMutating) return
        val session = generation
        invalidateReads()
        state.update { it.copy(isMutating = true, error = null) }
        mutationJob = viewModelScope.launch {
            if (!reconcile(command, familyId, session) && retry && isCurrent(session, familyId)) {
                state.update { it.copy(isMutating = true, error = null) }
                executeMutation(command, familyId, session)
            }
        }
    }

    private suspend fun executeMutation(command: CategoryCommand, familyId: Long, session: Long) {
        try {
            when (command) {
                is CategoryCommand.Create -> {
                    val created = checkedCategory(repository.createCategory(familyId, command.name, command.color), familyId)
                    if (created.name != command.name || !created.color.equals(command.color, ignoreCase = true)) invalidResponse()
                    if (isCurrent(session, familyId)) complete(command, merge(created))
                }
                is CategoryCommand.Recolor -> {
                    val updated = checkedCategory(repository.updateCategoryColor(familyId, command.id, command.color), familyId)
                    if (updated.id != command.id || !updated.color.equals(command.color, ignoreCase = true)) invalidResponse()
                    if (isCurrent(session, familyId)) complete(command, merge(updated))
                }
                is CategoryCommand.Delete -> {
                    repository.deleteCategory(familyId, command.id)
                    if (isCurrent(session, familyId)) complete(command, state.value.categories.filterNot { it.id == command.id })
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (!isCurrent(session, familyId) || handleAccessFailure(failure)) return
            val reason = (failure as? ExpenseFailure)?.reason
            if (command is CategoryCommand.Delete && reason == ExpenseFailureReason.NOT_FOUND) {
                complete(command, state.value.categories.filterNot { it.id == command.id })
            } else if (reason == null || reason in AMBIGUOUS_FAILURES ||
                (command is CategoryCommand.Create && reason in setOf(ExpenseFailureReason.VALIDATION, ExpenseFailureReason.CONFLICT))) {
                // A duplicate name may be the committed result of a lost create response.
                reconcile(command, familyId, session)
            } else {
                pendingCommand = null
                state.update { it.copy(isMutating = false, uncertainOutcome = false, error = failure.uiError(), pendingDelete = null) }
            }
        }
    }

    /** True means confirmed, access changed, or the read failed; false allows an explicit retry. */
    private suspend fun reconcile(command: CategoryCommand, familyId: Long, session: Long): Boolean {
        try {
            val categories = checkedCategories(repository.getCategories(familyId), familyId)
            if (!isCurrent(session, familyId)) return true
            val observed = when (command) {
                is CategoryCommand.Create -> categories.any { it.name == command.name }
                is CategoryCommand.Recolor -> categories.any { it.id == command.id && it.color.equals(command.color, ignoreCase = true) }
                is CategoryCommand.Delete -> categories.none { it.id == command.id }
            }
            if (observed) {
                complete(command, categories)
                return true
            }
            if (command is CategoryCommand.Recolor && categories.none { it.id == command.id }) {
                pendingCommand = null
                state.update { it.copy(categories = categories, isMutating = false, uncertainOutcome = false,
                    error = CategoryManagementError.NOT_FOUND, changeRevision = it.changeRevision + 1) }
                return true
            }
            state.update { it.copy(categories = categories, isMutating = false, uncertainOutcome = true,
                error = CategoryManagementError.OUTCOME_UNCERTAIN, pendingDelete = null) }
            return false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (isCurrent(session, familyId) && !handleAccessFailure(failure)) {
                state.update { it.copy(isMutating = false, uncertainOutcome = true, error = failure.uiError(), pendingDelete = null) }
            }
            return true
        }
    }

    private fun complete(command: CategoryCommand, categories: List<ExpenseCategory>) {
        pendingCommand = null
        state.update {
            it.copy(categories = categories.sortedBy { category -> category.name.lowercase(Locale.ROOT) },
                isMutating = false, uncertainOutcome = false, error = null, pendingDelete = null,
                draftName = if (command is CategoryCommand.Create) "" else it.draftName,
                draftColor = if (command is CategoryCommand.Create) DEFAULT_CATEGORY_COLOR else it.draftColor,
                changeRevision = it.changeRevision + 1)
        }
    }

    private fun merge(category: ExpenseCategory) = state.value.categories.filterNot { it.id == category.id } + category

    private fun checkedCategories(categories: List<ExpenseCategory>, familyId: Long): List<ExpenseCategory> {
        categories.forEach { checkedCategory(it, familyId) }
        if (categories.map { it.id }.distinct().size != categories.size) invalidResponse()
        return categories.sortedBy { it.name.lowercase(Locale.ROOT) }
    }

    private fun checkedCategory(category: ExpenseCategory, familyId: Long): ExpenseCategory {
        if (category.familyId != familyId || category.id <= 0 || category.name.isBlank()) invalidResponse()
        return category
    }

    private fun handleAccessFailure(failure: Exception): Boolean {
        val reason = (failure as? ExpenseFailure)?.reason
        if (reason !in setOf(ExpenseFailureReason.UNAUTHENTICATED, ExpenseFailureReason.FORBIDDEN)) return false
        reset()
        state.value = CategoryManagementUiState(
            sessionExpired = reason == ExpenseFailureReason.UNAUTHENTICATED,
            accessLost = reason == ExpenseFailureReason.FORBIDDEN,
        )
        return true
    }

    private fun invalidateReads() {
        readRequest++
        readJob?.cancel()
        state.update { it.copy(isLoading = false) }
    }

    private fun isCurrent(session: Long, familyId: Long) = session == generation && state.value.familyId == familyId
    private fun invalidResponse(): Nothing = throw ExpenseFailure(ExpenseFailureReason.INVALID_RESPONSE)

    private sealed interface CategoryCommand {
        data class Create(val name: String, val color: String) : CategoryCommand
        data class Recolor(val id: Long, val color: String) : CategoryCommand
        data class Delete(val id: Long) : CategoryCommand
    }

    companion object {
        private val AMBIGUOUS_FAILURES = setOf(ExpenseFailureReason.NETWORK, ExpenseFailureReason.SERVER, ExpenseFailureReason.INVALID_RESPONSE)
        fun factory(repository: ExpenseRepository): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(CategoriesViewModel::class.java))
                @Suppress("UNCHECKED_CAST")
                return CategoriesViewModel(repository) as T
            }
        }
    }
}

fun canonicalCategoryColor(value: String): String? = value.trim()
    .takeIf { it.matches(Regex("#[0-9a-fA-F]{6}")) }?.uppercase(Locale.ROOT)

const val DEFAULT_CATEGORY_COLOR = "#6B7280"

private fun Exception.uiError(): CategoryManagementError = when ((this as? ExpenseFailure)?.reason) {
    ExpenseFailureReason.NETWORK -> CategoryManagementError.NETWORK
    ExpenseFailureReason.INVALID_RESPONSE -> CategoryManagementError.INVALID_RESPONSE
    ExpenseFailureReason.VALIDATION, ExpenseFailureReason.CONFLICT -> CategoryManagementError.VALIDATION
    ExpenseFailureReason.NOT_FOUND -> CategoryManagementError.NOT_FOUND
    else -> CategoryManagementError.SERVER
}
