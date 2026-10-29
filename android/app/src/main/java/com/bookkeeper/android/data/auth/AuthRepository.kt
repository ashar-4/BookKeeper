package com.bookkeeper.android.data.auth

interface AuthRepository {
    suspend fun signIn(email: String, password: String): AuthSession
    suspend fun signOut()
}

data class AuthUser(val id: Long, val email: String)

data class AuthFamily(val id: Long, val name: String, val role: String)

data class AuthSession(val user: AuthUser, val families: List<AuthFamily>)

enum class AuthFailureReason {
    INVALID_CREDENTIALS,
    NETWORK,
    SERVER,
    INVALID_RESPONSE,
}

/** Deliberately contains no server response, URL, or submitted credentials. */
class AuthFailure(val reason: AuthFailureReason) : Exception(
    when (reason) {
        AuthFailureReason.INVALID_CREDENTIALS -> "Check your email and password and try again."
        AuthFailureReason.NETWORK -> "Unable to connect. Check your connection and try again."
        AuthFailureReason.SERVER -> "BookKeeper is temporarily unavailable. Try again shortly."
        AuthFailureReason.INVALID_RESPONSE -> "Unable to verify your session. Try signing in again."
    },
)
