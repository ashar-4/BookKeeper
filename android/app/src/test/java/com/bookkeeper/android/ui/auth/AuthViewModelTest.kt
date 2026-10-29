package com.bookkeeper.android.ui.auth

import com.bookkeeper.android.data.auth.AuthFailure
import com.bookkeeper.android.data.auth.AuthFailureReason
import com.bookkeeper.android.data.auth.AuthFamily
import com.bookkeeper.android.data.auth.AuthRepository
import com.bookkeeper.android.data.auth.AuthSession
import com.bookkeeper.android.data.auth.AuthUser
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun emptyEmailIsRejectedWithoutCallingRepository() = runTest {
        val repository = FakeAuthRepository()
        val viewModel = AuthViewModel(repository)
        viewModel.updateEmail("   ")
        viewModel.updatePassword("password")

        viewModel.signIn()
        runCurrent()

        assertEquals(AuthUiError.EMAIL_REQUIRED, viewModel.uiState.value.error)
        assertTrue(repository.signInRequests.isEmpty())
        assertFalse(viewModel.uiState.value.isSubmitting)
    }

    @Test
    fun invalidEmailsAreRejectedWithoutCallingRepository() = runTest {
        val repository = FakeAuthRepository()
        val viewModel = AuthViewModel(repository)
        viewModel.updatePassword("password")

        for (email in listOf("member", "@home", "member@", "a@@home", "a b@home", "a@ho me", "a\u00a0b@home")) {
            viewModel.updateEmail(email)
            viewModel.signIn()
            assertEquals(email, AuthUiError.EMAIL_INVALID, viewModel.uiState.value.error)
        }
        runCurrent()

        assertTrue(repository.signInRequests.isEmpty())
    }

    @Test
    fun emptyPasswordIsRejectedWithoutCallingRepository() = runTest {
        val repository = FakeAuthRepository()
        val viewModel = AuthViewModel(repository)
        viewModel.updateEmail("member@home")

        viewModel.signIn()
        runCurrent()

        assertEquals(AuthUiError.PASSWORD_REQUIRED, viewModel.uiState.value.error)
        assertTrue(repository.signInRequests.isEmpty())
    }

    @Test
    fun signInNormalizesEmailWithoutRequiringPublicDomainOrChangingPassword() = runTest {
        val repository = FakeAuthRepository()
        val viewModel = AuthViewModel(repository)
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            viewModel.updateEmail("  I@HOME  ")
            viewModel.updatePassword("  password with spaces  ")

            viewModel.signIn()
            runCurrent()

            assertEquals(listOf("i@home" to "  password with spaces  "), repository.signInRequests)
        } finally {
            Locale.setDefault(previousLocale)
        }
    }

    @Test
    fun whitespacePasswordIsNotSilentlyChanged() = runTest {
        val repository = FakeAuthRepository()
        val viewModel = validViewModel(repository)
        viewModel.updatePassword("   ")

        viewModel.signIn()
        runCurrent()

        assertEquals("   ", repository.signInRequests.single().second)
    }

    @Test
    fun successfulSignInClearsPasswordAndExposesVerifiedSession() = runTest {
        val repository = FakeAuthRepository()
        val viewModel = validViewModel(repository)

        viewModel.signIn()
        assertTrue(viewModel.uiState.value.isSubmitting)
        runCurrent()

        assertEquals(SESSION, viewModel.uiState.value.session)
        assertEquals("", viewModel.uiState.value.password)
        assertFalse(viewModel.uiState.value.isSubmitting)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun duplicateTapsCannotQueueMoreThanOneSignIn() = runTest {
        val response = CompletableDeferred<AuthSession>()
        val repository = FakeAuthRepository().apply { signInAction = { response.await() } }
        val viewModel = validViewModel(repository)

        viewModel.signIn()
        viewModel.signIn()
        runCurrent()
        viewModel.signIn()
        viewModel.updateEmail("changed@home")
        viewModel.updatePassword("changed")
        runCurrent()

        assertTrue(viewModel.uiState.value.isSubmitting)
        assertEquals(1, repository.signInRequests.size)
        assertEquals("member@home", viewModel.uiState.value.email)
        assertEquals("password", viewModel.uiState.value.password)

        response.complete(SESSION)
        runCurrent()
        assertFalse(viewModel.uiState.value.isSubmitting)
        assertEquals(SESSION, viewModel.uiState.value.session)
    }

    @Test
    fun expectedFailuresMapToSafeUiErrorsAndAllowRetry() = runTest {
        val repository = FakeAuthRepository()
        val viewModel = validViewModel(repository)
        val mappings = mapOf(
            AuthFailureReason.INVALID_CREDENTIALS to AuthUiError.INVALID_CREDENTIALS,
            AuthFailureReason.NETWORK to AuthUiError.NETWORK,
            AuthFailureReason.SERVER to AuthUiError.SERVER,
            AuthFailureReason.INVALID_RESPONSE to AuthUiError.INVALID_RESPONSE,
        )

        for ((reason, expectedError) in mappings) {
            repository.signInAction = { throw AuthFailure(reason) }
            viewModel.signIn()
            runCurrent()

            assertEquals(expectedError, viewModel.uiState.value.error)
            assertNull(viewModel.uiState.value.session)
            assertFalse(viewModel.uiState.value.isSubmitting)
        }
        repository.signInAction = { SESSION }
        viewModel.signIn()
        runCurrent()
        assertEquals(SESSION, viewModel.uiState.value.session)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun unexpectedExceptionBecomesGenericServerError() = runTest {
        val repository = FakeAuthRepository().apply {
            signInAction = { error("Sensitive server details must never reach the screen") }
        }
        val viewModel = validViewModel(repository)

        viewModel.signIn()
        runCurrent()

        assertEquals(AuthUiError.SERVER, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isSubmitting)
    }

    @Test
    fun signInCancellationDoesNotBecomeAUserFacingError() = runTest {
        val repository = FakeAuthRepository().apply {
            signInAction = { throw CancellationException("Canceled") }
        }
        val viewModel = validViewModel(repository)

        viewModel.signIn()
        runCurrent()

        assertNull(viewModel.uiState.value.error)
        assertNull(viewModel.uiState.value.session)
        assertFalse(viewModel.uiState.value.isSubmitting)
    }

    @Test
    fun editingInputsAndDismissErrorClearValidationError() = runTest {
        val viewModel = AuthViewModel(FakeAuthRepository())
        viewModel.signIn()
        assertEquals(AuthUiError.EMAIL_REQUIRED, viewModel.uiState.value.error)

        viewModel.updateEmail("member@home")
        assertNull(viewModel.uiState.value.error)
        viewModel.signIn()
        assertEquals(AuthUiError.PASSWORD_REQUIRED, viewModel.uiState.value.error)

        viewModel.updatePassword("password")
        assertNull(viewModel.uiState.value.error)
        viewModel.updateEmail("")
        viewModel.signIn()
        viewModel.dismissError()
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun signOutClearsSessionImmediatelyAndPreventsDuplicateActions() = runTest {
        val response = CompletableDeferred<Unit>()
        val repository = FakeAuthRepository().apply { signOutAction = { response.await() } }
        val viewModel = validViewModel(repository)
        viewModel.signIn()
        runCurrent()
        viewModel.updatePassword("a stale password")

        viewModel.signOut()
        assertNull(viewModel.uiState.value.session)
        assertEquals("", viewModel.uiState.value.email)
        assertEquals("", viewModel.uiState.value.password)
        assertTrue(viewModel.uiState.value.isSigningOut)
        viewModel.signOut()
        viewModel.signIn()
        runCurrent()

        assertEquals(1, repository.signOutCalls)
        assertEquals(1, repository.signInRequests.size)
        response.complete(Unit)
        runCurrent()
        assertEquals(AuthUiState(), viewModel.uiState.value)
    }

    @Test
    fun failedSignOutStillClearsSessionAndCredentials() = runTest {
        val repository = FakeAuthRepository().apply {
            signOutAction = { throw AuthFailure(AuthFailureReason.NETWORK) }
        }
        val viewModel = validViewModel(repository)
        viewModel.signIn()
        runCurrent()
        viewModel.updatePassword("a stale password")

        viewModel.signOut()
        runCurrent()

        assertEquals(AuthUiState(error = AuthUiError.SIGN_OUT_FAILED), viewModel.uiState.value)
    }

    @Test
    fun expiredSessionClearsAccountAndCredentialsAndExplainsWhySignInIsNeeded() = runTest {
        val repository = FakeAuthRepository()
        val viewModel = validViewModel(repository)
        viewModel.signIn()
        runCurrent()

        viewModel.expireSession()

        assertEquals(AuthUiState(error = AuthUiError.SESSION_EXPIRED), viewModel.uiState.value)
    }

    @Test
    fun lateSessionExpirationDoesNotReplaceSignedOutState() = runTest {
        val viewModel = AuthViewModel(FakeAuthRepository())

        viewModel.expireSession()

        assertEquals(AuthUiState(), viewModel.uiState.value)
    }

    @Test
    fun signOutCancellationStillClearsSessionAndCredentials() = runTest {
        val repository = FakeAuthRepository().apply {
            signOutAction = { throw CancellationException("Canceled") }
        }
        val viewModel = validViewModel(repository)
        viewModel.signIn()
        runCurrent()

        viewModel.signOut()
        runCurrent()

        assertEquals(AuthUiState(), viewModel.uiState.value)
    }

    private fun validViewModel(repository: AuthRepository) = AuthViewModel(repository).apply {
        updateEmail("member@home")
        updatePassword("password")
    }
}

private class FakeAuthRepository : AuthRepository {
    val signInRequests = mutableListOf<Pair<String, String>>()
    var signOutCalls = 0
    var signInAction: suspend () -> AuthSession = { SESSION }
    var signOutAction: suspend () -> Unit = {}

    override suspend fun signIn(email: String, password: String): AuthSession {
        signInRequests += email to password
        return signInAction()
    }

    override suspend fun signOut() {
        signOutCalls += 1
        signOutAction()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    private val dispatcher: TestDispatcher = StandardTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}

private val SESSION = AuthSession(
    user = AuthUser(id = 7, email = "member@home"),
    families = listOf(AuthFamily(id = 4, name = "Our home", role = "owner")),
)
