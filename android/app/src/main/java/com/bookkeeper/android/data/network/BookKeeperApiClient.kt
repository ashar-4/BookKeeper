package com.bookkeeper.android.data.network

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink

/** Shared only by repositories belonging to one app session; cookies never reach disk. */
class BookKeeperApiClient(baseUrl: String, allowInsecureLocalhost: Boolean = false) {
    private val origin = requireOrigin(baseUrl, allowInsecureLocalhost)
    private val cookies = SessionCookieJar(origin)
    private val client = OkHttpClient.Builder()
        .cookieJar(cookies)
        .followRedirects(false)
        .followSslRedirects(false)
        // Writes require an explicit retry or reconciliation after a lost response.
        .retryOnConnectionFailure(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()
    // Servers can close idle keep-alive sockets just before the next request.
    // Only reads may recover transparently; this builder shares the session jar,
    // connection pool, and dispatcher with the client used for writes.
    private val readClient = client.newBuilder()
        .retryOnConnectionFailure(true)
        .build()

    fun endpoint(vararg segments: String): HttpUrl = origin.newBuilder().apply {
        segments.forEach { addPathSegment(it) }
    }.build()

    fun clearSession() = cookies.clear()

    fun hasSession(url: HttpUrl): Boolean = cookies.hasSession(url)

    suspend fun execute(request: Request): Response {
        // Callers cannot accidentally send credentials or cookies outside the configured origin.
        require(request.url.sameOrigin(origin)) { "Requests must target the configured API origin." }
        // OkHttp can otherwise repeat writes after a 503 with Retry-After: 0,
        // even when connection retries are disabled. An empty one-shot body also
        // protects DELETE requests that originally had no body.
        val isRead = request.method == "GET" || request.method == "HEAD"
        val guardedRequest = if (!isRead) {
            request.newBuilder().method(request.method, OneShotBody(request.body ?: EMPTY_BODY)).build()
        } else {
            request
        }
        return suspendCancellableCoroutine { continuation ->
            val requestClient = if (isRead) readClient else client
            val call = requestClient.newCall(guardedRequest)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isCancelled) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    continuation.resume(response, onCancellation = { _, value, _ -> value.close() })
                }
            })
        }
    }

    /** Call on an I/O dispatcher and close the response in the caller. */
    fun readBoundedBody(response: Response): String {
        val source = response.body?.source() ?: throw InvalidApiResponse()
        if (source.request(MAX_RESPONSE_BYTES + 1)) throw InvalidApiResponse()
        return source.buffer.readUtf8()
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 1_048_576L
        val EMPTY_BODY = ByteArray(0).toRequestBody()

        fun requireOrigin(value: String, allowInsecureLocalhost: Boolean): HttpUrl {
            val url = requireNotNull(value.toHttpUrlOrNull()) { "A valid API origin is required." }
            val localDevelopment = allowInsecureLocalhost && url.scheme == "http" &&
                url.host in setOf("10.0.2.2", "127.0.0.1", "localhost", "::1")
            require(url.isHttps || localDevelopment) { "The API requires HTTPS." }
            require(
                url.username.isEmpty() && url.password.isEmpty() && url.encodedPath == "/" &&
                    url.query == null && url.fragment == null,
            ) { "Configure the API origin without credentials, a path, a query, or a fragment." }
            return url
        }
    }
}

/** Safe marker: contains no response body or submitted request data. */
class InvalidApiResponse : Exception()

private class OneShotBody(private val delegate: RequestBody) : RequestBody() {
    override fun contentType() = delegate.contentType()
    override fun contentLength() = delegate.contentLength()
    override fun writeTo(sink: BufferedSink) = delegate.writeTo(sink)
    override fun isOneShot() = true
}

/** Accept only the backend session cookie, and only for the exact configured origin. */
private class SessionCookieJar(private val origin: HttpUrl) : CookieJar {
    private val stored = mutableListOf<Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (!url.sameOrigin(origin)) return
        for (cookie in cookies.filter { it.name == "et_session" }) {
            stored.removeAll {
                it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path
            }
            if (cookie.expiresAt > System.currentTimeMillis()) stored.add(cookie)
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        stored.removeAll { it.expiresAt <= System.currentTimeMillis() }
        if (!url.sameOrigin(origin)) return emptyList()
        return stored.filter { it.matches(url) }
    }

    @Synchronized
    fun hasSession(url: HttpUrl): Boolean = loadForRequest(url).isNotEmpty()

    @Synchronized
    fun clear() = stored.clear()
}

private fun HttpUrl.sameOrigin(other: HttpUrl): Boolean =
    scheme == other.scheme && host == other.host && port == other.port
