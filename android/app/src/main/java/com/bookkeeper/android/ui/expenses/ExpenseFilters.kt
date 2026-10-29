package com.bookkeeper.android.ui.expenses

import android.app.DatePickerDialog
import android.view.ContextThemeWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.bookkeeper.android.R
import com.bookkeeper.android.ui.components.BookKeeperButton
import com.bookkeeper.android.ui.components.BookKeeperCard
import com.bookkeeper.android.ui.components.BookKeeperTextField
import com.bookkeeper.android.ui.theme.LocalThemePreference
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun ExpenseFilterControls(state: ExpenseUiState, viewModel: ExpensesViewModel, modifier: Modifier = Modifier) {
    val filters = state.filters
    val context = LocalContext.current
    val darkTheme = LocalThemePreference.current.isDark
    val datePickerContext = remember(context, darkTheme) {
        ContextThemeWrapper(context, if (darkTheme) android.R.style.Theme_Material_Dialog else android.R.style.Theme_Material_Light_Dialog)
    }
    var datePicker by remember { mutableStateOf<DatePickerDialog?>(null) }
    DisposableEffect(Unit) { onDispose { datePicker?.dismiss() } }
    BookKeeperCard(modifier.fillMaxWidth().testTag("expense_filters")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.filter_period), style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ExpensePeriod.entries.forEach { period ->
                    BookKeeperButton(
                        text = stringResource(when (period) {
                            ExpensePeriod.ALL -> R.string.filter_all_time
                            ExpensePeriod.DAY -> R.string.filter_day
                            ExpensePeriod.MONTH -> R.string.filter_month
                            ExpensePeriod.YEAR -> R.string.filter_year
                        }),
                        onClick = { viewModel.filterPeriod(period) },
                        outlined = filters.period != period,
                        modifier = Modifier.weight(1f).testTag("filter_period_${period.name.lowercase()}"),
                    )
                }
            }
            when (filters.period) {
                ExpensePeriod.DAY -> BookKeeperButton(
                    text = filters.date.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())),
                    onClick = {
                        datePicker?.dismiss()
                        datePicker = DatePickerDialog(datePickerContext, { _, year, month, day ->
                            viewModel.filterDate(LocalDate.of(year, month + 1, day))
                        }, filters.date.year, filters.date.monthValue - 1, filters.date.dayOfMonth).also { it.show() }
                    }, outlined = true, modifier = Modifier.fillMaxWidth().testTag("filter_date"),
                )
                ExpensePeriod.MONTH, ExpensePeriod.YEAR -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (filters.period == ExpensePeriod.MONTH) {
                        FilterMenu(
                            label = filters.date.month.getDisplayName(TextStyle.FULL, Locale.getDefault()),
                            modifier = Modifier.weight(1f), tag = "filter_month_value",
                            options = Month.entries.map { it.value to it.getDisplayName(TextStyle.FULL, Locale.getDefault()) },
                            onSelected = { viewModel.filterDate(filters.date.withDayOfMonth(1).withMonth(it)) },
                        )
                    }
                    FilterMenu(
                        label = filters.date.year.toString(), modifier = Modifier.weight(1f), tag = "filter_year_value",
                        options = (state.years + filters.date.year + LocalDate.now().year).filter { it in 1..9998 }
                            .distinct().sortedDescending().map { it to it.toString() },
                        onSelected = { viewModel.filterDate(filters.date.withYear(it)) },
                    )
                }
                ExpensePeriod.ALL -> Unit
            }
            BookKeeperTextField(
                value = filters.query, onValueChange = viewModel::updateSearch,
                label = stringResource(R.string.filter_search), placeholder = stringResource(R.string.filter_search_hint),
                modifier = Modifier.fillMaxWidth().testTag("filter_search"),
            )
            FilterMenu(
                label = state.categories.firstOrNull { it.id == filters.categoryId }?.name
                    ?: stringResource(R.string.filter_all_categories),
                tag = "filter_category", modifier = Modifier.fillMaxWidth(),
                options = listOf<Long?>(null).map { it to stringResource(R.string.filter_all_categories) } +
                    state.categories.map { it.id as Long? to it.name },
                onSelected = viewModel::filterCategory,
            )
            if (filters.period != ExpensePeriod.ALL || filters.categoryId != null || filters.query.isNotEmpty()) {
                TextButton(onClick = viewModel::clearFilters, modifier = Modifier.testTag("filter_clear")) {
                    Text(stringResource(R.string.filter_clear))
                }
            }
        }
    }
}

@Composable
private fun <T> FilterMenu(label: String, tag: String, modifier: Modifier, options: List<Pair<T, String>>, onSelected: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        BookKeeperButton(label, { expanded = true }, outlined = true, modifier = Modifier.fillMaxWidth().testTag(tag))
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { expanded = false; onSelected(value) })
            }
        }
    }
}
