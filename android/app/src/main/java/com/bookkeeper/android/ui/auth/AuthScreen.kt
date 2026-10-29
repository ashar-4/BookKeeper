package com.bookkeeper.android.ui.auth

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bookkeeper.android.R
import com.bookkeeper.android.data.auth.AuthSession
import com.bookkeeper.android.data.auth.AuthFamily
import com.bookkeeper.android.ui.expenses.ExpenseUiState
import com.bookkeeper.android.ui.expenses.ExpenseUiError
import com.bookkeeper.android.ui.expenses.ExpensesScreen
import com.bookkeeper.android.ui.expenses.ExpensesViewModel
import com.bookkeeper.android.ui.theme.BookKeeperTheme
import com.bookkeeper.android.ui.navigation.BookKeeperDeepLink
import com.bookkeeper.android.ui.navigation.BookKeeperNavHost
import com.bookkeeper.android.ui.categories.CategoriesViewModel

@Composable
fun BookKeeperApp(
    viewModel: AuthViewModel,
    expensesViewModel: ExpensesViewModel,
    pendingDeepLink: BookKeeperDeepLink? = null,
    categoriesViewModel: CategoriesViewModel? = null,
    onDeepLinkHandled: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val expenses by expensesViewModel.uiState.collectAsStateWithLifecycle()
    val categories = categoriesViewModel?.uiState?.collectAsStateWithLifecycle()?.value
    val session = state.session
    val navigationLocked = expenses.isMutationLocked || categories?.isBusy == true
    LaunchedEffect(session?.user?.id, expenses.selectedFamily?.id) {
        if (session == null || expenses.selectedFamily == null ||
            categoriesViewModel?.uiState?.value?.familyId != expenses.selectedFamily?.id) categoriesViewModel?.reset()
    }
    LaunchedEffect(categories?.sessionExpired, categories?.accessLost) {
        if (categories?.sessionExpired == true || categories?.accessLost == true) {
            expensesViewModel.onCategoryAccessFailure(categories.sessionExpired)
            categoriesViewModel?.reset()
        }
    }
    LaunchedEffect(categories?.changeRevision, expenses.selectedFamily?.id) {
        if (categories != null && categories.changeRevision > 0 && categories.familyId == expenses.selectedFamily?.id) {
            expensesViewModel.categoriesChanged()
        }
    }
    LaunchedEffect(session?.user?.id) {
        if (session == null) expensesViewModel.reset()
        else expensesViewModel.startSession(session.families)
    }
    LaunchedEffect(expenses.sessionExpired) {
        if (expenses.sessionExpired) {
            expensesViewModel.reset()
            viewModel.expireSession()
        }
    }
    LaunchedEffect(session?.user?.id, pendingDeepLink, expenses.hasLoadedFamilies, expenses.isLoadingFamilies, navigationLocked) {
        if (session != null && pendingDeepLink != null && expenses.hasLoadedFamilies && !expenses.isLoadingFamilies && !navigationLocked) {
            val family = expenses.families.firstOrNull { it.id == pendingDeepLink.familyId }
            if (family == null) {
                expensesViewModel.rejectFamilyLink()
                onDeepLinkHandled()
            } else expensesViewModel.selectFamily(family)
        }
    }
    if (session == null) {
        SignInScreen(state, viewModel::updateEmail, viewModel::updatePassword, viewModel::signIn)
    } else if (expenses.selectedFamily != null) {
        key(session.user.id, expenses.selectedFamily!!.id) {
            BookKeeperNavHost(expensesViewModel, expensesViewModel::backToFamilies, pendingDeepLink, onDeepLinkHandled, categoriesViewModel)
        }
    } else {
        AccountScreen(
            session = session,
            expenses = expenses,
            onSelectFamily = expensesViewModel::selectFamily,
            onRefresh = expensesViewModel::refreshFamilies,
            onSignOut = {
                expensesViewModel.reset()
                viewModel.signOut()
            },
        )
    }
}

@Composable
fun SignInScreen(
    state: AuthUiState,
    onEmailChanged: (String) -> Unit,
    onPasswordChanged: (String) -> Unit,
    onSignIn: () -> Unit,
) {
    val busy = state.isSubmitting || state.isSigningOut
    var passwordVisible by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val submit = { keyboard?.hide(); focusManager.clearFocus(); onSignIn() }
    val visibilityDescription = stringResource(
        if (passwordVisible) R.string.auth_hide_password_description else R.string.auth_show_password_description,
    )

    AuthLayout(Modifier.testTag("sign_in_screen")) {
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.auth_title), style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(R.string.auth_subtitle),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = state.email,
            onValueChange = onEmailChanged,
            modifier = Modifier.fillMaxWidth().testTag("email").semantics { contentType = ContentType.EmailAddress },
            enabled = !busy,
            label = { Text(stringResource(R.string.auth_email)) },
            singleLine = true,
            isError = state.error == AuthUiError.EMAIL_REQUIRED || state.error == AuthUiError.EMAIL_INVALID,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
        )
        OutlinedTextField(
            value = state.password,
            onValueChange = onPasswordChanged,
            modifier = Modifier.fillMaxWidth().testTag("password").semantics { contentType = ContentType.Password },
            enabled = !busy,
            label = { Text(stringResource(R.string.auth_password)) },
            singleLine = true,
            isError = state.error == AuthUiError.PASSWORD_REQUIRED,
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (!busy) submit() }),
            trailingIcon = {
                TextButton(
                    onClick = { passwordVisible = !passwordVisible },
                    enabled = !busy,
                    modifier = Modifier.semantics { contentDescription = visibilityDescription },
                ) {
                    Text(stringResource(if (passwordVisible) R.string.auth_hide_password else R.string.auth_show_password))
                }
            },
        )
        state.error?.let { error ->
            Text(
                text = stringResource(error.messageResource()),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("auth_error").semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Button(
            onClick = submit,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().testTag("sign_in"),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(stringResource(when {
                    state.isSigningOut -> R.string.auth_signing_out
                    state.isSubmitting -> R.string.auth_signing_in
                    else -> R.string.auth_sign_in
                }))
            }
        }
        Text(
            stringResource(R.string.auth_session_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AccountScreen(
    session: AuthSession,
    expenses: ExpenseUiState,
    onSelectFamily: (AuthFamily) -> Unit,
    onRefresh: () -> Unit,
    onSignOut: () -> Unit,
) {
    AuthLayout(Modifier.testTag("account_screen")) {
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.account_heading), style = MaterialTheme.typography.titleMedium)
        Text(session.user.email, style = MaterialTheme.typography.bodyLarge)
        OutlinedButton(onClick = onSignOut, modifier = Modifier.testTag("sign_out")) {
            Text(stringResource(R.string.auth_sign_out))
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.families_heading), style = MaterialTheme.typography.titleLarge)
        OutlinedButton(
            onClick = onRefresh,
            enabled = !expenses.isLoadingFamilies,
            modifier = Modifier.testTag("refresh_families"),
        ) { Text(stringResource(R.string.families_refresh)) }
        if (expenses.isLoadingFamilies) {
            CircularProgressIndicator(Modifier.size(24.dp))
            Text(stringResource(R.string.families_loading))
        }
        if (expenses.familiesError != null) {
            Text(
                stringResource(
                    if (expenses.familiesError == ExpenseUiError.ACCESS_LOST) R.string.families_access_lost
                    else R.string.families_load_error,
                ),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("families_error").semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (expenses.families.isEmpty() && !expenses.isLoadingFamilies && expenses.familiesError == null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.family_empty_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.family_empty_description))
                }
            }
        }
        expenses.families.forEach { family ->
            Card(
                onClick = { onSelectFamily(family) },
                modifier = Modifier.fillMaxWidth().testTag("family_${family.id}"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            ) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(family.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(if (family.role == "owner") R.string.family_owner else R.string.family_member),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(stringResource(R.string.family_open_expenses), color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun AuthLayout(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background, contentWindowInsets = WindowInsets.safeDrawing) { insets ->
        Column(
            modifier = modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets)
                .imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(R.string.home_tagline),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                content()
            }
        }
    }
}

@StringRes
private fun AuthUiError.messageResource(): Int = when (this) {
    AuthUiError.EMAIL_REQUIRED -> R.string.auth_email_required
    AuthUiError.EMAIL_INVALID -> R.string.auth_email_invalid
    AuthUiError.PASSWORD_REQUIRED -> R.string.auth_password_required
    AuthUiError.INVALID_CREDENTIALS -> R.string.auth_invalid_credentials
    AuthUiError.NETWORK -> R.string.auth_network_error
    AuthUiError.SERVER -> R.string.auth_server_error
    AuthUiError.INVALID_RESPONSE -> R.string.auth_invalid_response
    AuthUiError.SIGN_OUT_FAILED -> R.string.auth_sign_out_failed
    AuthUiError.SESSION_EXPIRED -> R.string.auth_session_expired
}

@Preview(showBackground = true, widthDp = 360, heightDp = 760)
@Composable
private fun SignInLightPreview() {
    BookKeeperTheme(darkTheme = false) { SignInScreen(AuthUiState(), {}, {}, {}) }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 760)
@Composable
private fun SignInDarkPreview() {
    BookKeeperTheme(darkTheme = true) { SignInScreen(AuthUiState(), {}, {}, {}) }
}
