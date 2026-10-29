package com.bookkeeper.android.ui.expenses

import android.app.DatePickerDialog
import android.view.ContextThemeWrapper
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bookkeeper.android.R
import com.bookkeeper.android.data.expenses.Expense
import com.bookkeeper.android.ui.components.BookKeeperCard
import com.bookkeeper.android.ui.components.BookKeeperButton
import com.bookkeeper.android.ui.components.BookKeeperErrorState
import com.bookkeeper.android.ui.components.BookKeeperLoadingState
import com.bookkeeper.android.ui.components.BookKeeperTextField
import com.bookkeeper.android.ui.components.CategoryDot
import com.bookkeeper.android.ui.theme.GeistMonoFontFamily
import com.bookkeeper.android.ui.theme.LocalThemePreference
import com.bookkeeper.android.ui.theme.BookKeeperShapes
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import java.util.Locale

@Composable
fun ExpensesScreen(viewModel: ExpensesViewModel, onBackToFamilies: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val family = state.selectedFamily ?: return
    val form = state.form
    val formLocked = state.isMutationLocked
    val back: () -> Unit = {
        if (form != null) {
            if (!formLocked) viewModel.closeAddExpense()
        } else {
            onBackToFamilies()
        }
    }
    BackHandler(onBack = back)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { insets ->
        Box(
            Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = back, enabled = !formLocked, modifier = Modifier.testTag("expenses_back")) {
                        Text(stringResource(if (form == null) R.string.expenses_back_to_families else R.string.expenses_cancel))
                    }
                }
                if (form == null) {
                    ExpenseList(state, viewModel)
                } else {
                    ExpenseForm(family.name, state, form, viewModel)
                }
            }
        }
    }
}

@Composable
internal fun ExpenseLedgerContent(
    state: ExpenseUiState,
    viewModel: ExpensesViewModel,
    onManageCategories: (() -> Unit)? = null,
) = ExpenseList(state, viewModel, onManageCategories)

@Composable
internal fun ExpenseEditorContent(state: ExpenseUiState, viewModel: ExpensesViewModel) {
    val family = state.selectedFamily ?: return
    val form = state.form ?: return
    ExpenseForm(family.name, state, form, viewModel)
}

@Composable
private fun ExpenseList(state: ExpenseUiState, viewModel: ExpensesViewModel, onManageCategories: (() -> Unit)? = null) {
    val family = state.selectedFamily ?: return
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("expenses_list"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    ) {
        item(key = "heading") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(family.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    stringResource(R.string.expenses_heading),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { heading() },
                )
            }
        }
        item(key = "filters") { ExpenseFilterControls(state, viewModel) }
        item(key = "actions") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BookKeeperButton(
                    text = stringResource(R.string.expenses_refresh),
                    onClick = viewModel::refreshExpenses,
                    enabled = !state.isLoadingExpenses && !state.isLoadingMore,
                    outlined = true,
                    modifier = Modifier.weight(1f).testTag("expenses_refresh"),
                )
                BookKeeperButton(text = stringResource(R.string.expenses_add), onClick = viewModel::openAddExpense,
                    enabled = !state.isMutationLocked, modifier = Modifier.weight(1f).testTag("expense_add"))
            }
        }
        if (onManageCategories != null) {
            item(key = "manage_categories") {
                TextButton(onClick = onManageCategories, enabled = !state.isMutationLocked,
                    modifier = Modifier.testTag("manage_categories")) {
                    Text(stringResource(R.string.expenses_manage_categories))
                }
            }
        }
        state.notice?.let {
            item(key = "notice") {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            stringResource(when (it) {
                                ExpenseUiNotice.EXPENSE_SAVED -> R.string.expenses_saved
                                ExpenseUiNotice.EXPENSE_UPDATED -> R.string.expenses_updated
                                ExpenseUiNotice.EXPENSE_DELETED -> R.string.expenses_deleted
                                ExpenseUiNotice.EXPENSE_DELETE_UNCONFIRMED -> R.string.expenses_delete_unconfirmed_notice
                            }),
                            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        TextButton(onClick = viewModel::dismissNotice) { Text(stringResource(R.string.expenses_dismiss_notice)) }
                    }
                }
            }
        }
        if ((!state.isLoadingExpenses && state.expenseError == null) || state.expenses.isNotEmpty()) {
            item(key = "summary") {
                BookKeeperCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.expenses_total_amount), style = MaterialTheme.typography.labelLarge)
                        Text(
                            formatAmount(state.totalAmount),
                            style = MaterialTheme.typography.headlineMedium,
                            fontFamily = GeistMonoFontFamily,
                            modifier = Modifier.testTag("expenses_total"),
                        )
                        Text(
                            pluralStringResource(R.plurals.expenses_total_count, state.total, state.total),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (state.isLoadingExpenses) {
            item(key = "loading") { ProgressRow(stringResource(R.string.expenses_loading)) }
        }
        state.expenseError?.let { error ->
            item(key = "error") {
                ErrorCard(error, viewModel::refreshExpenses, enabled = !state.isLoadingExpenses && !state.isLoadingMore)
            }
        }
        if (!state.isLoadingExpenses && state.expenseError == null && state.expenses.isEmpty()) {
            item(key = "empty") {
                BookKeeperCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.expenses_empty_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.expenses_empty_description), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        items(state.expenses, key = { it.id }) { expense ->
            ExpenseRow(expense, !state.isMutationLocked,
                onEdit = { viewModel.openEditExpense(expense) }, onDelete = { viewModel.requestDeleteExpense(expense) })
        }
        if (state.nextCursor != null) {
            item(key = "load_more") {
                OutlinedButton(
                    onClick = viewModel::loadMoreExpenses,
                    enabled = !state.isLoadingExpenses && !state.isLoadingMore,
                    modifier = Modifier.fillMaxWidth().testTag("expenses_load_more"),
                ) {
                    if (state.isLoadingMore) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.size(8.dp))
                    }
                    Text(stringResource(if (state.isLoadingMore) R.string.expenses_loading_more else R.string.expenses_load_more))
                }
            }
        }
    }
    ExpenseDeleteDialog(state, viewModel)
}

@Composable
private fun ExpenseRow(expense: Expense, enabled: Boolean, onEdit: () -> Unit, onDelete: () -> Unit) {
    BookKeeperCard(modifier = Modifier.fillMaxWidth().testTag("expense_${expense.id}")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(expense.description, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(formatAmount(expense.amount), style = MaterialTheme.typography.titleSmall, fontFamily = GeistMonoFontFamily)
            }
            Text(
                expense.date.toString(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = GeistMonoFontFamily,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            CategoryDot(expense.categoryColor)
            Text(
                expense.categoryName ?: stringResource(R.string.expenses_uncategorized),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            }
            expense.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                Text(notes, style = MaterialTheme.typography.bodyMedium)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onEdit, enabled = enabled, modifier = Modifier.testTag("expense_edit_${expense.id}")) {
                    Text(stringResource(R.string.expenses_edit_action))
                }
                TextButton(onClick = onDelete, enabled = enabled, modifier = Modifier.testTag("expense_delete_${expense.id}")) {
                    Text(stringResource(R.string.expenses_delete_action), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun ExpenseForm(familyName: String, state: ExpenseUiState, form: ExpenseFormState, viewModel: ExpensesViewModel) {
    val locked = state.isMutationLocked
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val darkTheme = LocalThemePreference.current.isDark
    val datePickerContext = remember(context, darkTheme) {
        ContextThemeWrapper(context, if (darkTheme) android.R.style.Theme_Material_Dialog else android.R.style.Theme_Material_Light_Dialog)
    }
    var picker by remember { mutableStateOf<DatePickerDialog?>(null) }
    DisposableEffect(Unit) { onDispose { picker?.dismiss() } }
    val chooseDate = {
        val date = runCatching { LocalDate.parse(form.date) }.getOrElse { LocalDate.now() }
        picker?.dismiss()
        picker = DatePickerDialog(
            datePickerContext,
            { _, year, month, day -> viewModel.updateDate(LocalDate.of(year, month + 1, day).toString()) },
            date.year,
            date.monthValue - 1,
            date.dayOfMonth,
        ).also { it.show() }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)
            .testTag("expense_form"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(familyName, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            stringResource(if (form.editingId == null) R.string.expenses_add else R.string.expenses_edit),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.semantics { heading() },
        )
        BookKeeperTextField(
            value = form.description,
            onValueChange = viewModel::updateDescription,
            enabled = !locked,
            label = stringResource(R.string.expenses_description),
            modifier = Modifier.fillMaxWidth().testTag("expense_description"),
            errorMessage = form.error?.takeIf { it in listOf(ExpenseUiError.DESCRIPTION_REQUIRED, ExpenseUiError.DESCRIPTION_TOO_LONG) }
                ?.let { stringResource(it.messageResource()) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
        )
        BookKeeperTextField(
            value = form.amount,
            onValueChange = viewModel::updateAmount,
            enabled = !locked,
            label = stringResource(R.string.expenses_amount),
            modifier = Modifier.fillMaxWidth().testTag("expense_amount"),
            errorMessage = form.error?.takeIf { it == ExpenseUiError.AMOUNT_INVALID }?.let { stringResource(it.messageResource()) },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = GeistMonoFontFamily),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.expenses_date), style = MaterialTheme.typography.labelLarge)
            OutlinedButton(onClick = chooseDate, enabled = !locked, shape = BookKeeperShapes.control,
                modifier = Modifier.fillMaxWidth().testTag("expense_date")) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(runCatching { formatDate(LocalDate.parse(form.date)) }.getOrDefault(form.date))
                    Text(stringResource(R.string.expenses_change_date), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        CategoryPicker(state, form, viewModel, enabled = !locked)
        BookKeeperTextField(
            value = form.notes,
            onValueChange = viewModel::updateNotes,
            enabled = !locked,
            label = stringResource(R.string.expenses_notes),
            modifier = Modifier.fillMaxWidth().testTag("expense_notes"),
            errorMessage = form.error?.takeIf { it == ExpenseUiError.NOTES_TOO_LONG }?.let { stringResource(it.messageResource()) },
            singleLine = false,
            minLines = 3,
            maxLines = 6,
            keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
        )
        form.error?.let { error ->
            Text(
                text = stringResource(error.messageResource()),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("expense_form_error").semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (form.requiresReload) {
            Text(stringResource(R.string.expenses_edit_conflict), color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
            BookKeeperButton(stringResource(R.string.expenses_reload_latest), viewModel::reloadEditExpense,
                enabled = !locked, outlined = true, modifier = Modifier.fillMaxWidth().testTag("expense_reload_latest"))
        }
        Button(
            onClick = { keyboard?.hide(); focusManager.clearFocus(); viewModel.saveExpense() },
            enabled = !form.isSaving && !state.isCreatingCategory && !form.requiresReload,
            shape = BookKeeperShapes.control,
            modifier = Modifier.fillMaxWidth().testTag("expense_save"),
        ) {
            if (form.isSaving) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.size(8.dp))
            }
            Text(stringResource(when {
                form.isSaving -> R.string.expenses_saving
                form.uncertainOutcome -> R.string.expenses_retry_save
                form.editingId != null -> R.string.expenses_update
                else -> R.string.expenses_save
            }))
        }
        Spacer(Modifier.height(8.dp))
    }
    if (form.duplicateWarning.isNotEmpty() || form.duplicateCheckIncomplete) {
        AlertDialog(
            modifier = Modifier.testTag("duplicate_warning"),
            onDismissRequest = viewModel::dismissDuplicateWarning,
            title = { Text(stringResource(R.string.expenses_duplicate_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(if (form.duplicateCheckIncomplete) R.string.expenses_duplicate_incomplete else R.string.expenses_duplicate_description))
                    form.duplicateWarning.forEach { duplicate ->
                        Text("${duplicate.description} · ${formatAmount(duplicate.amount)} · ${duplicate.date}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmSaveDespiteDuplicates, enabled = !locked,
                    modifier = Modifier.testTag("duplicate_confirm")) {
                    Text(stringResource(if (form.editingId == null) R.string.expenses_duplicate_add_anyway else R.string.expenses_duplicate_save_anyway))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDuplicateWarning, enabled = !locked,
                    modifier = Modifier.testTag("duplicate_cancel")) { Text(stringResource(R.string.expenses_cancel)) }
            },
        )
    }
}

@Composable
private fun ExpenseDeleteDialog(state: ExpenseUiState, viewModel: ExpensesViewModel) {
    val deletion = state.deleteConfirmation ?: return
    AlertDialog(
        modifier = Modifier.testTag("expense_delete_dialog"),
        onDismissRequest = viewModel::cancelDeleteExpense,
        title = { Text(stringResource(R.string.expenses_delete_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.expenses_delete_description, deletion.expense.description, formatAmount(deletion.expense.amount)))
                if (deletion.isDeleting) BookKeeperLoadingState(stringResource(R.string.expenses_deleting))
                if (deletion.uncertainOutcome || deletion.error != null) {
                    Text(stringResource(if (deletion.uncertainOutcome) R.string.expenses_delete_uncertain else deletion.error!!.messageResource()),
                        color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = viewModel::confirmDeleteExpense, enabled = !deletion.isDeleting,
                modifier = Modifier.testTag("expense_delete_confirm")) {
                Text(stringResource(if (deletion.uncertainOutcome) R.string.expenses_retry_delete else R.string.expenses_delete_action),
                    color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::cancelDeleteExpense, enabled = !deletion.isDeleting,
                modifier = Modifier.testTag("expense_delete_cancel")) { Text(stringResource(R.string.expenses_cancel)) }
        },
    )
}

@Composable
private fun CategoryPicker(state: ExpenseUiState, form: ExpenseFormState, viewModel: ExpensesViewModel, enabled: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var requestedName by rememberSaveable { mutableStateOf<String?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val openCreate = {
        expanded = false
        requestedName = null
        viewModel.dismissCategoryCreationError()
        showCreateDialog = true
    }
    LaunchedEffect(showCreateDialog, requestedName, state.isCreatingCategory, state.categoryCreationError, form.categoryId, state.categories) {
        if (showCreateDialog && requestedName != null && !state.isCreatingCategory && state.categoryCreationError == null &&
            state.categories.any { it.id == form.categoryId && it.name == requestedName }
        ) {
            showCreateDialog = false
            requestedName = null
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.expenses_category), style = MaterialTheme.typography.labelLarge)
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = enabled && !state.isLoadingCategories,
                modifier = Modifier.fillMaxWidth().testTag("expense_category"),
            ) {
                Text(
                    if (form.categoryId == null) stringResource(R.string.expenses_uncategorized)
                    else state.categories.find { it.id == form.categoryId }?.name ?: stringResource(R.string.expenses_category_missing),
                )
            }
            DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }, modifier = Modifier.heightIn(max = 320.dp)) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.expenses_uncategorized)) },
                    onClick = { viewModel.selectCategory(null); expanded = false },
                )
                state.categories.forEach { category ->
                    DropdownMenuItem(text = { Text(category.name) }, onClick = { viewModel.selectCategory(category.id); expanded = false })
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.expenses_category_add)) },
                    onClick = openCreate,
                    modifier = Modifier.testTag("category_add_menu"),
                )
            }
        }
        if (state.isLoadingCategories) ProgressRow(stringResource(R.string.expenses_loading_categories))
        if (!state.isLoadingCategories && state.categoryError == null && state.categories.isEmpty()) {
            Text(
                stringResource(R.string.expenses_categories_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("categories_empty"),
            )
        }
        state.categoryError?.let {
            Text(stringResource(R.string.expenses_category_unavailable), color = MaterialTheme.colorScheme.error)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = openCreate, enabled = enabled, modifier = Modifier.testTag("category_add")) {
                Text(stringResource(R.string.expenses_category_add))
            }
            TextButton(
                onClick = viewModel::refreshCategories,
                enabled = enabled && !state.isLoadingCategories,
                modifier = Modifier.testTag("category_refresh"),
            ) {
                Text(stringResource(if (state.categoryError == null) R.string.expenses_refresh_categories else R.string.expenses_retry_categories))
            }
        }
    }
    if (showCreateDialog) {
        val create = {
            keyboard?.hide()
            focus.clearFocus()
            requestedName = state.categoryName.trim()
            viewModel.createCategory()
        }
        AlertDialog(
            onDismissRequest = { if (!state.isCreatingCategory) showCreateDialog = false },
            title = { Text(stringResource(R.string.expenses_category_add)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.expenses_category_create_hint))
                    OutlinedTextField(
                        value = state.categoryName,
                        onValueChange = viewModel::updateCategoryName,
                        label = { Text(stringResource(R.string.expenses_category_name)) },
                        singleLine = true,
                        enabled = !state.isCreatingCategory,
                        isError = state.categoryCreationError == ExpenseUiError.CATEGORY_NAME_REQUIRED ||
                            state.categoryCreationError == ExpenseUiError.CATEGORY_NAME_TOO_LONG,
                        modifier = Modifier.fillMaxWidth().testTag("category_name"),
                        keyboardOptions = KeyboardOptions(
                            capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { if (!state.isCreatingCategory) create() }),
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(R.string.expenses_category_groceries, R.string.expenses_category_transport, R.string.expenses_category_bills).forEach { resource ->
                            val name = stringResource(resource)
                            AssistChip(
                                onClick = { viewModel.updateCategoryName(name) },
                                label = { Text(name) },
                                enabled = !state.isCreatingCategory,
                            )
                        }
                    }
                    state.categoryCreationError?.let { error ->
                        Text(
                            stringResource(
                                if (error == ExpenseUiError.VALIDATION || error == ExpenseUiError.CONFLICT) R.string.expenses_category_creation_error
                                else error.messageResource(),
                            ),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("category_create_error").semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = create, enabled = !state.isCreatingCategory, modifier = Modifier.testTag("category_create")) {
                    if (state.isCreatingCategory) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.size(8.dp))
                    }
                    Text(stringResource(if (state.isCreatingCategory) R.string.expenses_category_adding else R.string.expenses_category_add))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }, enabled = !state.isCreatingCategory) {
                    Text(stringResource(R.string.expenses_cancel))
                }
            },
        )
    }
}

@Composable
private fun ErrorCard(error: ExpenseUiError, onRetry: () -> Unit, enabled: Boolean) {
    BookKeeperErrorState(stringResource(error.messageResource()), stringResource(R.string.expenses_retry), onRetry,
        modifier = Modifier.fillMaxWidth().testTag("expenses_error"), enabled = enabled)
}

@Composable
private fun ProgressRow(label: String) {
    BookKeeperLoadingState(label, Modifier.fillMaxWidth().padding(vertical = 12.dp))
}

private fun formatAmount(amount: BigDecimal): String = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("en-IN")).apply {
    currency = Currency.getInstance("INR")
    minimumFractionDigits = 2
    maximumFractionDigits = 2
}.format(amount)

private fun formatDate(date: LocalDate): String = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault()))

@StringRes
private fun ExpenseUiError.messageResource(): Int = when (this) {
    ExpenseUiError.NETWORK -> R.string.expenses_error_network
    ExpenseUiError.SERVER -> R.string.expenses_error_server
    ExpenseUiError.INVALID_RESPONSE -> R.string.expenses_error_response
    ExpenseUiError.ACCESS_LOST -> R.string.expenses_error_access
    ExpenseUiError.NOT_FOUND -> R.string.expenses_error_not_found
    ExpenseUiError.VALIDATION -> R.string.expenses_error_validation
    ExpenseUiError.CONFLICT -> R.string.expenses_error_conflict
    ExpenseUiError.DESCRIPTION_REQUIRED -> R.string.expenses_error_description_required
    ExpenseUiError.DESCRIPTION_TOO_LONG -> R.string.expenses_error_description_long
    ExpenseUiError.AMOUNT_INVALID -> R.string.expenses_error_amount
    ExpenseUiError.DATE_INVALID -> R.string.expenses_error_date
    ExpenseUiError.NOTES_TOO_LONG -> R.string.expenses_error_notes_long
    ExpenseUiError.CATEGORY_INVALID -> R.string.expenses_error_category
    ExpenseUiError.CATEGORY_NAME_REQUIRED -> R.string.expenses_error_category_name_required
    ExpenseUiError.CATEGORY_NAME_TOO_LONG -> R.string.expenses_error_category_name_long
    ExpenseUiError.SAVE_UNCERTAIN -> R.string.expenses_error_save_uncertain
}
