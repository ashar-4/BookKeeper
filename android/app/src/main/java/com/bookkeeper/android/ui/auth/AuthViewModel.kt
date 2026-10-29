package com.bookkeeper.android.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.bookkeeper.android.data.auth.AuthFailure
import com.bookkeeper.android.data.auth.AuthFailureReason
import com.bookkeeper.android.data.auth.AuthRepository
import com.bookkeeper.android.data.auth.AuthSession
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AuthUiError {
    EMAIL_REQUIRED,
    EMAIL_INVALID,
    PASSWORD_REQUIRED,
    INVALID_CREDENTIALS,
    NETWORK,
    SERVER,
    INVALID_RESPONSE,
    SIGN_OUT_FAILED,
    SESSION_EXPIRED,
}

data class AuthUiState(
    val email: String = "",
    val password: String = "",
    val isSubmitting: Boolean = false,
    val isSigningOut: Boolean = false,
    val session: AuthSession? = null,
    val error: AuthUiError? = null,
)

/** Credentials live only in memory; passwords are never stored in saved instance state. */
class AuthViewModel(private val repository: AuthRepository) : ViewModel() {
    private val mutableUiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = mutableUiState.asStateFlow()

    fun updateEmail(email: String) {
        if (isBusy()) return
        mutableUiState.update { it.copy(email = email, error = null) }
    }

    fun updatePassword(password: String) {
        if (isBusy()) return
        mutableUiState.update { it.copy(password = password, error = null) }
    }

    fun dismissError() {
        mutableUiState.update { it.copy(error = null) }
    }

    fun expireSession() {
        if (mutableUiState.value.session != null) {
            mutableUiState.value = AuthUiState(error = AuthUiError.SESSION_EXPIRED)
        }
    }

    fun signIn() {
        val current = mutableUiState.value
        if (isBusy() || current.session != null) return

        val email = current.email.trim().lowercase(Locale.ROOT)
        val validationError = when {
            email.isEmpty() -> AuthUiError.EMAIL_REQUIRED
            !EMAIL_PATTERN.matches(email) || email.any { it.isWhitespace() } -> AuthUiError.EMAIL_INVALID
            current.password.isEmpty() -> AuthUiError.PASSWORD_REQUIRED
            else -> null
        }
        if (validationError != null) {
            mutableUiState.update { it.copy(email = email, error = validationError) }
            return
        }

        // Set the guard before scheduling work so consecutive taps cannot enqueue two requests.
        mutableUiState.update { it.copy(email = email, isSubmitting = true, error = null) }
        viewModelScope.launch {
            try {
                val session = repository.signIn(email, current.password)
                mutableUiState.update { it.copy(session = session, password = "", error = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: AuthFailure) {
                mutableUiState.update { it.copy(error = failure.reason.toUiError()) }
            } catch (_: Exception) {
                // Never display exception messages: they may contain credentials or server details.
                mutableUiState.update { it.copy(error = AuthUiError.SERVER) }
            } finally {
                mutableUiState.update { it.copy(isSubmitting = false) }
            }
        }
    }

    fun signOut() {
        if (isBusy()) return

        // Clear the visible session and credentials immediately, even without a network connection.
        mutableUiState.value = AuthUiState(isSigningOut = true)
        viewModelScope.launch {
            var failed = false
            try {
                repository.signOut()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                // The repository also clears its local cookie in finally.
                mutableUiState.value = AuthUiState(
                    error = if (failed) AuthUiError.SIGN_OUT_FAILED else null,
                )
            }
        }
    }

    private fun isBusy(): Boolean = mutableUiState.value.let { it.isSubmitting || it.isSigningOut }

    companion object {
        private val EMAIL_PATTERN = Regex("[^\\s@]+@[^\\s@]+")

        fun factory(repository: AuthRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(AuthViewModel::class.java))
                    @Suppress("UNCHECKED_CAST")
                    return AuthViewModel(repository) as T
                }
            }
    }
}

private fun AuthFailureReason.toUiError(): AuthUiError = when (this) {
    AuthFailureReason.INVALID_CREDENTIALS -> AuthUiError.INVALID_CREDENTIALS
    AuthFailureReason.NETWORK -> AuthUiError.NETWORK
    AuthFailureReason.SERVER -> AuthUiError.SERVER
    AuthFailureReason.INVALID_RESPONSE -> AuthUiError.INVALID_RESPONSE
}
