package com.bookkeeper.android.data.auth

import com.bookkeeper.android.data.network.BookKeeperApiClient
import com.bookkeeper.android.data.network.InvalidApiResponse
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject

/**
 * A session belongs to the shared API client and is never written to disk.
 * Recreating the app process requires signing in again for this first milestone.
 */
class OkHttpAuthRepository(
    private val api: BookKeeperApiClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AuthRepository {
    constructor(
        baseUrl: String,
        allowInsecureLocalhost: Boolean = false,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) : this(BookKeeperApiClient(baseUrl, allowInsecureLocalhost), ioDispatcher)

    private val authMutex = Mutex()

    override suspend fun signIn(email: String, password: String): AuthSession =
        withContext(ioDispatcher) {
            authMutex.withLock {
                api.clearSession()
                try {
                    if (email.isBlank() || password.isEmpty()) {
                        throw AuthFailure(AuthFailureReason.INVALID_CREDENTIALS)
                    }
                    val payload = JSONObject().put("email", email.trim()).put("password", password)
                    val signedIn = parseSession(
                        requestJson(
                            Request.Builder()
                                .url(endpoint("signin"))
                                .post(payload.toString().toRequestBody(JSON))
                                .build(),
                            AuthRequestStage.SIGN_IN,
                        ),
                    )
                    // A successful POST is insufficient: verify that the server accepts its cookie.
                    val statusUrl = endpoint("status")
                    val status = requestJson(
                        Request.Builder().url(statusUrl).get().build(),
                        AuthRequestStage.VERIFY_SESSION,
                    )
                    if (status.opt("required") != true || status.opt("authenticated") !is Boolean) {
                        throw AuthFailure(AuthFailureReason.INVALID_RESPONSE)
                    }
                    if (status.opt("authenticated") != true) {
                        throw AuthFailure(AuthFailureReason.INVALID_RESPONSE)
                    }
                    val verified = parseSession(status)
                    if (verified.user.id != signedIn.user.id || !api.hasSession(statusUrl)) {
                        throw AuthFailure(AuthFailureReason.INVALID_RESPONSE)
                    }
                    verified
                } catch (cancelled: CancellationException) {
                    api.clearSession()
                    throw cancelled
                } catch (failure: AuthFailure) {
                    api.clearSession()
                    throw failure
                } catch (_: IOException) {
                    api.clearSession()
                    throw AuthFailure(AuthFailureReason.NETWORK)
                } catch (_: InvalidApiResponse) {
                    api.clearSession()
                    throw AuthFailure(AuthFailureReason.INVALID_RESPONSE)
                } catch (_: JSONException) {
                    api.clearSession()
                    throw AuthFailure(AuthFailureReason.INVALID_RESPONSE)
                }
            }
        }

    override suspend fun signOut() = withContext(ioDispatcher) {
        authMutex.withLock {
            try {
                val result = requestJson(
                    Request.Builder()
                        .url(endpoint("logout"))
                        .post("{}".toRequestBody(JSON))
                        .build(),
                    AuthRequestStage.SIGN_OUT,
                )
                if (result.opt("ok") != true) {
                    throw AuthFailure(AuthFailureReason.INVALID_RESPONSE)
                }
            } catch (_: IOException) {
                throw AuthFailure(AuthFailureReason.NETWORK)
            } catch (_: InvalidApiResponse) {
                throw AuthFailure(AuthFailureReason.INVALID_RESPONSE)
            } catch (_: JSONException) {
                throw AuthFailure(AuthFailureReason.INVALID_RESPONSE)
            } finally {
                // Local logout is unconditional, including network errors and cancellation.
                api.clearSession()
            }
        }
    }

    private fun endpoint(action: String): HttpUrl = api.endpoint("api", "auth", action)

    private suspend fun requestJson(request: Request, stage: AuthRequestStage): JSONObject =
        api.execute(request).use { response ->
            if (!response.isSuccessful) {
                throw AuthFailure(
                    when {
                        stage == AuthRequestStage.SIGN_IN && response.code == 401 ->
                            AuthFailureReason.INVALID_CREDENTIALS
                        response.code == 400 -> AuthFailureReason.INVALID_RESPONSE
                        stage == AuthRequestStage.VERIFY_SESSION && response.code in setOf(401, 403) ->
                            AuthFailureReason.INVALID_RESPONSE
                        else -> AuthFailureReason.SERVER
                    },
                )
            }
            JSONObject(api.readBoundedBody(response))
        }

    private enum class AuthRequestStage { SIGN_IN, VERIFY_SESSION, SIGN_OUT }

    private fun parseSession(json: JSONObject): AuthSession {
        val user = json.getJSONObject("user")
        val families = json.getJSONArray("families")
        val parsedFamilies = (0 until families.length()).map { index ->
            val family = families.getJSONObject(index)
            AuthFamily(
                id = positiveId(family, "id"),
                name = nonBlankString(family, "name"),
                role = nonBlankString(family, "role"),
            )
        }
        if (parsedFamilies.distinctBy { it.id }.size != parsedFamilies.size) {
            throw AuthFailure(AuthFailureReason.INVALID_RESPONSE)
        }
        return AuthSession(
            user = AuthUser(positiveId(user, "id"), nonBlankString(user, "email")),
            families = parsedFamilies,
        )
    }

    private fun positiveId(json: JSONObject, key: String): Long {
        val raw = json.opt(key)
        val value = if (raw is Number) raw.toString().toLongOrNull() else null
        return value?.takeIf { it > 0 } ?: throw AuthFailure(AuthFailureReason.INVALID_RESPONSE)
    }

    private fun nonBlankString(json: JSONObject, key: String): String =
        (json.opt(key) as? String)?.takeIf { it.isNotBlank() }
            ?: throw AuthFailure(AuthFailureReason.INVALID_RESPONSE)

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
