package com.bookkeeper.android.ui.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bookkeeper.android.R
import com.bookkeeper.android.data.expenses.ExpenseSummary
import com.bookkeeper.android.ui.components.BookKeeperCard
import com.bookkeeper.android.ui.components.CategoryDot
import com.bookkeeper.android.ui.expenses.ExpenseUiError
import com.bookkeeper.android.ui.theme.GeistMonoFontFamily
import com.bookkeeper.android.ui.theme.LocalBookKeeperColors
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale

@Composable
fun DashboardScreen(
    filteredSummary: List<ExpenseSummary>,
    trendSummary: List<ExpenseSummary>,
    isLoading: Boolean,
    error: ExpenseUiError?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
    periodLabel: String = "",
    headerContent: @Composable () -> Unit = {},
) {
    val models = remember(filteredSummary, trendSummary, today) {
        buildDashboardModels(filteredSummary, trendSummary, today)
    }
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("dashboard"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "heading") {
            Text(
                stringResource(R.string.dashboard_heading),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
        }
        item(key = "filters") { headerContent() }
        if (isLoading) {
            item(key = "loading") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        stringResource(R.string.dashboard_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalBookKeeperColors.current.subtleForeground,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
        if (error != null) {
            item(key = "error") {
                BookKeeperCard(Modifier.fillMaxWidth().testTag("dashboard_error")) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(if (error == ExpenseUiError.NETWORK) R.string.expenses_error_network else R.string.dashboard_error),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        TextButton(onClick = onRetry, enabled = !isLoading, modifier = Modifier.testTag("dashboard_retry")) {
                            Text(stringResource(R.string.dashboard_retry))
                        }
                    }
                }
            }
        }
        if ((!isLoading && error == null) || filteredSummary.isNotEmpty() || trendSummary.isNotEmpty()) {
            item(key = "comparison") { ComparisonCard(models.comparison) }
            if (models.categories.isEmpty()) {
                if (error == null) {
                    item(key = "empty") {
                        BookKeeperCard(Modifier.fillMaxWidth()) {
                            Text(
                                stringResource(R.string.dashboard_empty),
                                modifier = Modifier.padding(20.dp).testTag("dashboard_empty"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                item(key = "categories") { CategoryChartCard(models, periodLabel) }
                item(key = "monthly") { MonthlyChartCard(models, periodLabel) }
                item(key = "top_categories") { TopCategoriesCard(models) }
            }
        }
    }
}

@Composable
private fun ComparisonCard(comparison: SpendingComparison) {
    val percentage = comparison.changePercent
    val percentText = percentage?.abs()?.toPlainString().orEmpty()
    val changeText = stringResource(when {
        percentage == null -> R.string.dashboard_change_unavailable
        percentage.signum() > 0 -> R.string.dashboard_change_increase
        percentage.signum() < 0 -> R.string.dashboard_change_decrease
        else -> R.string.dashboard_change_unchanged
    }, percentText)
    val changeDescription = stringResource(when {
        percentage == null -> R.string.dashboard_change_description_unavailable
        percentage.signum() > 0 -> R.string.dashboard_change_description_increase
        percentage.signum() < 0 -> R.string.dashboard_change_description_decrease
        else -> R.string.dashboard_change_description_unchanged
    }, percentText)
    val changeColor = when {
        percentage == null || percentage.signum() == 0 -> MaterialTheme.colorScheme.onSurface
        percentage.signum() > 0 -> MaterialTheme.colorScheme.error
        else -> LocalBookKeeperColors.current.success
    }
    BookKeeperCard(Modifier.fillMaxWidth().testTag("dashboard_comparison")) {
        Row(Modifier.fillMaxWidth()) {
            Metric(stringResource(R.string.dashboard_this_month), formatMoney(comparison.currentMonth), Modifier.weight(1f))
            Metric(stringResource(R.string.dashboard_last_month), formatMoney(comparison.previousMonth), Modifier.weight(1f))
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth()) {
            Metric(
                stringResource(R.string.dashboard_month_change), changeText, Modifier.weight(1f),
                valueColor = changeColor, description = changeDescription,
            )
            Metric(stringResource(R.string.dashboard_six_month_average), formatMoney(comparison.sixMonthAverage), Modifier.weight(1f))
        }
    }
}

@Composable
private fun Metric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    description: String? = null,
) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            fontFamily = GeistMonoFontFamily,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            color = valueColor,
            modifier = if (description == null) Modifier else Modifier.clearAndSetSemantics { contentDescription = description },
        )
    }
}

@Composable
private fun CategoryChartCard(models: DashboardModels, periodLabel: String) {
    BookKeeperCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            ChartHeading(stringResource(R.string.dashboard_categories_heading), periodLabel, models.total)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(176.dp).clearAndSetSemantics {}) {
                    val strokeWidth = 26.dp.toPx()
                    val diameter = size.minDimension - strokeWidth
                    val origin = Offset((size.width - diameter) / 2, (size.height - diameter) / 2)
                    var start = -90f
                    models.categories.forEach { category ->
                        val sweep = fraction(category.amount, models.total) * 360f
                        drawArc(
                            color = categoryColor(category.color),
                            startAngle = start,
                            sweepAngle = (sweep - if (models.categories.size > 1) minOf(1.5f, sweep / 3f) else 0f).coerceAtLeast(0f),
                            useCenter = false,
                            topLeft = origin,
                            size = Size(diameter, diameter),
                            style = Stroke(strokeWidth),
                        )
                        start += sweep
                    }
                }
            }
            models.categories.forEach { CategoryValue(it) }
        }
    }
}

@Composable
private fun MonthlyChartCard(models: DashboardModels, periodLabel: String) {
    val brand = LocalBookKeeperColors.current.brand
    val grid = MaterialTheme.colorScheme.outlineVariant
    val maximum = models.monthly.maxOfOrNull { it.amount } ?: BigDecimal.ZERO
    BookKeeperCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ChartHeading(stringResource(R.string.dashboard_monthly_heading), periodLabel, models.total)
            Canvas(Modifier.fillMaxWidth().height(144.dp).clearAndSetSemantics {}) {
                val chartHeight = size.height - 2.dp.toPx()
                for (line in 0..3) {
                    val y = chartHeight * line / 3f
                    drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                }
                val slot = size.width / models.monthly.size.coerceAtLeast(1)
                val barWidth = minOf(30.dp.toPx(), slot * 0.65f)
                models.monthly.forEachIndexed { index, month ->
                    val barHeight = fraction(month.amount, maximum) * chartHeight
                    drawRect(
                        color = brand,
                        topLeft = Offset(slot * index + (slot - barWidth) / 2f, chartHeight - barHeight),
                        size = Size(barWidth, barHeight),
                    )
                }
            }
            // Visible labels also make every chart value available to TalkBack.
            models.monthly.forEach { month ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        month.month.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault())),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(formatMoney(month.amount), style = MaterialTheme.typography.bodySmall, fontFamily = GeistMonoFontFamily)
                }
            }
        }
    }
}

@Composable
private fun TopCategoriesCard(models: DashboardModels) {
    BookKeeperCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.dashboard_top_categories_heading), style = MaterialTheme.typography.titleSmall)
            models.topCategories.forEach { category ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CategoryValue(category)
                    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        Box(Modifier.fillMaxWidth(fraction(category.amount, models.total)).height(4.dp).background(categoryColor(category.color)))
                    }
                }
            }
        }
    }
}

@Composable
private fun ChartHeading(title: String, periodLabel: String, total: BigDecimal) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(if (periodLabel.isBlank()) title else "$title · $periodLabel", style = MaterialTheme.typography.titleSmall)
        Text(formatMoney(total), fontFamily = GeistMonoFontFamily, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun CategoryValue(category: CategorySpending) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        CategoryDot(category.color)
        Text(
            category.name ?: stringResource(R.string.expenses_uncategorized),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
        )
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(formatMoney(category.amount), fontFamily = GeistMonoFontFamily, style = MaterialTheme.typography.bodySmall)
            Text(
                stringResource(R.string.dashboard_percentage, category.percentage),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = GeistMonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

private fun fraction(amount: BigDecimal, total: BigDecimal): Float =
    if (total.signum() <= 0) 0f else amount.divide(total, 8, RoundingMode.HALF_UP).toFloat().coerceIn(0f, 1f)

private fun categoryColor(value: String?): Color {
    val hex = value?.takeIf { it.matches(Regex("#[0-9a-fA-F]{6}")) }?.drop(1)?.toLongOrNull(16)
    return if (hex == null) Color(0xFF6B7280) else Color(0xFF000000L or hex)
}

private fun formatMoney(amount: BigDecimal): String = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("en-IN")).apply {
    currency = Currency.getInstance("INR")
    minimumFractionDigits = 2
    maximumFractionDigits = 2
}.format(amount)
