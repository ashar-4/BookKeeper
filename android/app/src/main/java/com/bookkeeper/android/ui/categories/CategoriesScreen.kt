package com.bookkeeper.android.ui.categories

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bookkeeper.android.R
import com.bookkeeper.android.data.expenses.ExpenseCategory
import com.bookkeeper.android.ui.components.BookKeeperButton
import com.bookkeeper.android.ui.components.BookKeeperCard
import com.bookkeeper.android.ui.components.BookKeeperEmptyState
import com.bookkeeper.android.ui.components.BookKeeperLoadingState
import com.bookkeeper.android.ui.components.BookKeeperTextField
import com.bookkeeper.android.ui.components.CategoryDot
import com.bookkeeper.android.ui.theme.GeistMonoFontFamily
import com.bookkeeper.android.ui.theme.LocalBookKeeperColors

@Composable
fun CategoriesScreen(viewModel: CategoriesViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingColor by rememberSaveable { mutableStateOf(DEFAULT_CATEGORY_COLOR) }
    val editingCategory = state.categories.firstOrNull { it.id == editingId }
    LazyColumn(
        modifier.fillMaxSize().testTag("categories_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onBack, enabled = !state.isBusy, modifier = Modifier.heightIn(min = 48.dp).testTag("categories_back")) {
                    Text(stringResource(R.string.categories_back))
                }
                Text(stringResource(R.string.categories_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                Text(stringResource(R.string.categories_description), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                BookKeeperButton(
                    stringResource(R.string.categories_refresh), viewModel::refresh,
                    enabled = !state.isLoading && !state.isMutating, outlined = true,
                    modifier = Modifier.testTag("categories_refresh"),
                )
            }
        }
        if (state.isLoading || state.isMutating) {
            item(key = "loading") {
                BookKeeperLoadingState(stringResource(if (state.isMutating) R.string.categories_saving else R.string.categories_loading))
            }
        }
        if (state.error != null || state.uncertainOutcome) {
            item(key = "error") {
                BookKeeperCard(Modifier.fillMaxWidth().testTag("categories_error")) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        state.error?.let {
                            Text(stringResource(it.messageResource()), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        }
                        if (state.uncertainOutcome) {
                            if (state.error != CategoryManagementError.OUTCOME_UNCERTAIN) {
                                Text(stringResource(R.string.categories_uncertain), style = MaterialTheme.typography.bodyMedium)
                            }
                            BookKeeperButton(stringResource(R.string.categories_check_status), viewModel::reconcilePendingMutation,
                                enabled = !state.isMutating, outlined = true, modifier = Modifier.fillMaxWidth().testTag("categories_check_status"))
                            BookKeeperButton(stringResource(R.string.categories_retry_mutation), viewModel::retryPendingMutation,
                                enabled = !state.isMutating, modifier = Modifier.fillMaxWidth().testTag("categories_retry_change"))
                            TextButton(onClick = viewModel::cancelPendingMutation, enabled = !state.isMutating,
                                modifier = Modifier.heightIn(min = 48.dp).testTag("categories_cancel_change")) {
                                Text(stringResource(R.string.categories_cancel))
                            }
                        }
                    }
                }
            }
        }
        item(key = "create") {
            BookKeeperCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.categories_create_title), style = MaterialTheme.typography.titleSmall)
                    BookKeeperTextField(state.draftName, viewModel::updateName, stringResource(R.string.categories_name),
                        placeholder = stringResource(R.string.categories_name_hint), enabled = state.canEdit,
                        modifier = Modifier.fillMaxWidth().testTag("categories_name"))
                    CategoryColorControls(state.draftColor, viewModel::updateColor, state.canEdit, "categories_create_color")
                    BookKeeperButton(stringResource(R.string.categories_create), viewModel::createCategory,
                        enabled = state.canEdit, modifier = Modifier.fillMaxWidth().testTag("categories_create"))
                }
            }
        }
        if (state.categories.isEmpty() && !state.isLoading && state.error == null) {
            item(key = "empty") {
                BookKeeperEmptyState(stringResource(R.string.categories_empty_title), stringResource(R.string.categories_empty_description),
                    Modifier.testTag("categories_empty"))
            }
        }
        items(state.categories, key = { "category_${it.id}" }) { category ->
            CategoryManagementRow(category, state.canEdit,
                onRecolor = { editingColor = canonicalCategoryColor(category.color) ?: DEFAULT_CATEGORY_COLOR; editingId = category.id },
                onDelete = { viewModel.requestDelete(category) })
        }
    }
    if (editingCategory != null && state.canEdit) {
        AlertDialog(
            onDismissRequest = { editingId = null },
            title = { Text(stringResource(R.string.categories_recolor_title, editingCategory.name)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CategoryColorControls(editingColor, { editingColor = it }, true, "categories_edit_color")
                    if (state.error == CategoryManagementError.COLOR_INVALID) {
                        Text(stringResource(R.string.categories_error_color), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.recolorCategory(editingCategory.id, editingColor)
                    if (canonicalCategoryColor(editingColor) != null) editingId = null
                }, modifier = Modifier.heightIn(min = 48.dp).testTag("categories_save_color")) {
                    Text(stringResource(R.string.categories_save_color))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingId = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.categories_cancel)) }
            },
        )
    }
    state.pendingDelete?.let { category ->
        AlertDialog(
            onDismissRequest = viewModel::dismissDelete,
            title = { Text(stringResource(R.string.categories_delete_title, category.name)) },
            text = { Text(stringResource(R.string.categories_delete_description)) },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDelete, enabled = !state.isMutating,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("categories_confirm_delete")) {
                    Text(stringResource(R.string.categories_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDelete, enabled = !state.isMutating,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.categories_cancel)) }
            },
        )
    }
}

@Composable
private fun CategoryManagementRow(category: ExpenseCategory, enabled: Boolean, onRecolor: () -> Unit, onDelete: () -> Unit) {
    BookKeeperCard(Modifier.fillMaxWidth().testTag("managed_category_${category.id}")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CategoryDot(category.color)
                Text(category.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(category.color.uppercase(), style = MaterialTheme.typography.labelSmall,
                    fontFamily = GeistMonoFontFamily, color = LocalBookKeeperColors.current.mutedForeground)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BookKeeperButton(stringResource(R.string.categories_recolor), onRecolor, outlined = true, enabled = enabled,
                    modifier = Modifier.weight(1f).testTag("category_recolor_${category.id}"))
                TextButton(onClick = onDelete, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp).testTag("category_delete_${category.id}")) {
                    Text(stringResource(R.string.categories_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun CategoryColorControls(value: String, onValueChange: (String) -> Unit, enabled: Boolean, tag: String) {
    val selectedColor = canonicalCategoryColor(value)
    val palette = listOf("#6366F1", "#22C55E", "#F59E0B", "#EF4444", "#3B82F6", "#EC4899", "#14B8A6", DEFAULT_CATEGORY_COLOR)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.categories_color), style = MaterialTheme.typography.labelMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(palette) { color ->
                val description = stringResource(R.string.categories_color_option, color)
                OutlinedButton(
                    onClick = { onValueChange(color) }, enabled = enabled,
                    modifier = Modifier.size(48.dp).testTag("${tag}_$color").semantics {
                        contentDescription = description
                        selected = selectedColor == color
                    },
                    shape = CircleShape,
                    border = BorderStroke(if (selectedColor == color) 2.dp else 1.dp,
                        if (selectedColor == color) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant),
                    contentPadding = PaddingValues(8.dp),
                ) {
                    val parsed = remember(color) { Color(0xFF000000L or color.drop(1).toLong(16)) }
                    Box(Modifier.size(24.dp).clip(CircleShape).background(parsed).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
                }
            }
        }
        BookKeeperTextField(value, onValueChange, stringResource(R.string.categories_hex),
            placeholder = stringResource(R.string.categories_hex_hint), enabled = enabled,
            modifier = Modifier.fillMaxWidth().testTag(tag))
    }
}

@StringRes
private fun CategoryManagementError.messageResource(): Int = when (this) {
    CategoryManagementError.NETWORK -> R.string.categories_error_network
    CategoryManagementError.SERVER -> R.string.categories_error_server
    CategoryManagementError.INVALID_RESPONSE -> R.string.categories_error_response
    CategoryManagementError.VALIDATION -> R.string.categories_error_validation
    CategoryManagementError.NAME_REQUIRED -> R.string.categories_error_name_required
    CategoryManagementError.NAME_TOO_LONG -> R.string.categories_error_name_long
    CategoryManagementError.COLOR_INVALID -> R.string.categories_error_color
    CategoryManagementError.NOT_FOUND -> R.string.categories_error_not_found
    CategoryManagementError.OUTCOME_UNCERTAIN -> R.string.categories_uncertain
    CategoryManagementError.OUTCOME_CANCELED -> R.string.categories_canceled
}
