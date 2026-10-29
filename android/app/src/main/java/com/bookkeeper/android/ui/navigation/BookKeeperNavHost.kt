package com.bookkeeper.android.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.bookkeeper.android.R
import com.bookkeeper.android.ui.components.BookKeeperBadge
import com.bookkeeper.android.ui.components.BookKeeperLogo
import com.bookkeeper.android.ui.dashboard.DashboardScreen
import com.bookkeeper.android.ui.expenses.ExpenseEditorContent
import com.bookkeeper.android.ui.expenses.ExpenseFilterControls
import com.bookkeeper.android.ui.expenses.ExpenseLedgerContent
import com.bookkeeper.android.ui.expenses.ExpensesViewModel
import com.bookkeeper.android.ui.theme.LocalBookKeeperColors
import com.bookkeeper.android.ui.theme.LocalThemePreference
import com.bookkeeper.android.ui.categories.CategoriesViewModel
import com.bookkeeper.android.ui.categories.CategoriesScreen

/** Created under a family key: switching families destroys this back stack. */
@Composable
fun BookKeeperNavHost(
    viewModel: ExpensesViewModel,
    onBackToFamilies: () -> Unit,
    pendingDeepLink: BookKeeperDeepLink? = null,
    onDeepLinkHandled: () -> Unit = {},
    categoriesViewModel: CategoriesViewModel? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val categoryState = categoriesViewModel?.uiState?.collectAsStateWithLifecycle()?.value
    val family = state.selectedFamily ?: return
    val navController = rememberNavController()
    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: BookKeeperDestination.EXPENSES.route
    val locked = state.isMutationLocked || categoryState?.isBusy == true
    val palette = LocalBookKeeperColors.current
    val preference = LocalThemePreference.current
    fun navigate(destination: BookKeeperDestination) {
        if (locked) return
        if (route == CATEGORIES_ROUTE && categoryState?.uncertainOutcome == true) viewModel.categoriesChanged()
        if (destination == BookKeeperDestination.ADD) viewModel.openAddExpense()
        else if (state.form != null) viewModel.closeAddExpense()
        navController.navigate(destination.route) {
            popUpTo(BookKeeperDestination.EXPENSES.route)
            launchSingleTop = true
        }
    }
    LaunchedEffect(route, family.id) { viewModel.setDashboardActive(route == BookKeeperDestination.CHARTS.route) }
    LaunchedEffect(state.form, route) {
        if (state.form != null && route != BookKeeperDestination.ADD.route) {
            navController.navigate(BookKeeperDestination.ADD.route) { launchSingleTop = true }
        } else if (state.form == null && route == BookKeeperDestination.ADD.route) {
            navController.navigate(BookKeeperDestination.EXPENSES.route) {
                popUpTo(BookKeeperDestination.EXPENSES.route) { inclusive = true }
                launchSingleTop = true
            }
        }
    }
    LaunchedEffect(pendingDeepLink, family.id, locked) {
        if (pendingDeepLink?.familyId == family.id && !locked) {
            navigate(pendingDeepLink.destination)
            onDeepLinkHandled()
        }
    }
    Scaffold(
        containerColor = palette.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            NavigationBar(containerColor = palette.card, tonalElevation = 0.dp) {
                BookKeeperDestination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = route == destination.route,
                        onClick = { navigate(destination) }, enabled = !locked,
                        icon = { DestinationIcon(destination) },
                        label = { Text(stringResource(destination.label), style = MaterialTheme.typography.labelMedium) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = palette.accent,
                            selectedIconColor = palette.foreground, selectedTextColor = palette.foreground,
                            unselectedIconColor = palette.mutedForeground, unselectedTextColor = palette.mutedForeground),
                        modifier = Modifier.testTag("nav_${destination.route}"),
                    )
                }
            }
        },
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                BookKeeperLogo(Modifier.size(24.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.nav_title), style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(family.name, style = MaterialTheme.typography.bodySmall, color = palette.mutedForeground,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                BookKeeperBadge(stringResource(if (family.role == "owner") R.string.family_owner else R.string.family_member))
                TextButton(onClick = preference.toggle, modifier = Modifier.testTag("toggle_theme")) {
                    Text(stringResource(if (preference.isDark) R.string.nav_light_theme else R.string.nav_dark_theme),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
            HorizontalDivider(color = palette.border)
            Row {
                TextButton(
                    onClick = {
                        when {
                            state.form != null -> viewModel.closeAddExpense()
                            route == CATEGORIES_ROUTE -> navigate(BookKeeperDestination.EXPENSES)
                            else -> onBackToFamilies()
                        }
                    },
                    enabled = !locked, modifier = Modifier.testTag("expenses_back"),
                ) {
                    Text(stringResource(when {
                        state.form != null -> R.string.expenses_cancel
                        route == CATEGORIES_ROUTE -> R.string.categories_back_to_expenses
                        else -> R.string.expenses_back_to_families
                    }))
                }
            }
            NavHost(navController, startDestination = BookKeeperDestination.EXPENSES.route, modifier = Modifier.weight(1f)) {
                composable(BookKeeperDestination.EXPENSES.route) {
                    ExpenseLedgerContent(state, viewModel, onManageCategories = categoriesViewModel?.let {
                        {
                            if (!locked) {
                                if (it.uiState.value.familyId == family.id) it.refresh() else it.startFamily(family.id)
                                navController.navigate(CATEGORIES_ROUTE) { launchSingleTop = true }
                            }
                        }
                    })
                }
                composable(CATEGORIES_ROUTE) {
                    if (categoriesViewModel != null) {
                        CategoriesScreen(categoriesViewModel, onBack = { navigate(BookKeeperDestination.EXPENSES) })
                        BackHandler {
                            if (!locked) navigate(BookKeeperDestination.EXPENSES)
                        }
                    }
                }
                composable(BookKeeperDestination.ADD.route) {
                    ExpenseEditorContent(state, viewModel)
                    // Destination callbacks register after NavHost's own back handler.
                    // Consume Back during unresolved writes; otherwise close the draft
                    // before its non-null state can reopen this destination.
                    BackHandler(enabled = state.form != null) {
                        if (!locked) viewModel.closeAddExpense()
                    }
                }
                composable(BookKeeperDestination.CHARTS.route) {
                    DashboardScreen(
                        filteredSummary = state.filteredSummary, trendSummary = state.trendSummary,
                        isLoading = state.isLoadingSummary, error = state.summaryError,
                        onRetry = { viewModel.refreshDashboard() }, periodLabel = state.filters.label,
                        headerContent = { ExpenseFilterControls(state, viewModel) },
                    )
                }
            }
            BackHandler {
                if (!locked) {
                    when {
                        state.form != null -> viewModel.closeAddExpense()
                        route != BookKeeperDestination.EXPENSES.route -> navigate(BookKeeperDestination.EXPENSES)
                        else -> onBackToFamilies()
                    }
                }
            }
        }
    }
}

private const val CATEGORIES_ROUTE = "categories"

@Composable
private fun DestinationIcon(destination: BookKeeperDestination) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(22.dp)) {
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color,
            Offset(size.width * x1 / 24, size.height * y1 / 24),
            Offset(size.width * x2 / 24, size.height * y2 / 24), strokeWidth = 1.7.dp.toPx())
        when (destination) {
            BookKeeperDestination.CHARTS -> { line(5f, 20f, 5f, 12f); line(12f, 20f, 12f, 4f); line(19f, 20f, 19f, 8f) }
            BookKeeperDestination.EXPENSES -> listOf(6f, 12f, 18f).forEach { line(4f, it, 20f, it) }
            BookKeeperDestination.ADD -> { line(12f, 4f, 12f, 20f); line(4f, 12f, 20f, 12f) }
        }
    }
}
