package com.bookkeeper.android.data.network

import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BookKeeperApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var api: BookKeeperApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        // Explicit IPv4 keeps injected connection failures independent of DNS
        // switching localhost to an address family the fixture is not serving.
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        val origin = server.url("/").newBuilder().host("127.0.0.1").build()
        api = BookKeeperApiClient(origin.toString(), allowInsecureLocalhost = true)
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun `client rejects another port even on same host before making request`(): Unit = runBlocking {
        val other = MockWebServer()
        other.start()
        try {
            val failure = runCatching { api.execute(Request.Builder().url(other.url("/collect")).build()) }
            assertTrue(failure.exceptionOrNull() is IllegalArgumentException)
            assertNull(other.takeRequest(100, TimeUnit.MILLISECONDS))
            assertEquals(0, server.requestCount)
        } finally {
            other.shutdown()
        }
    }

    @Test
    fun `cancellation stays cancellation and cancels pending network call`(): Unit = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        val failure = runCatching {
            withTimeout(500) { api.execute(Request.Builder().url(api.endpoint("api", "families")).build()) }
        }

        assertTrue(failure.exceptionOrNull() is TimeoutCancellationException)
        assertEquals("/api/families", requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)).path)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `GET recovers when a previously successful pooled connection closes`(): Unit = runBlocking {
        warmReusableConnection()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        server.enqueue(MockResponse().setBody("{\"ok\":true}"))

        api.execute(Request.Builder().url(api.endpoint("api", "health")).get().build()).use { response ->
            assertEquals(200, response.code)
            assertEquals("{\"ok\":true}", api.readBoundedBody(response))
        }

        assertEquals(3, server.requestCount)
        repeat(2) { attempt ->
            val request = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
            assertEquals("GET", request.method)
            assertEquals("/api/health", request.path)
            assertEquals(if (attempt == 0) 1 else 0, request.sequenceNumber)
        }
    }

    @Test
    fun `HEAD recovers when a previously successful pooled connection closes`(): Unit = runBlocking {
        warmReusableConnection()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        server.enqueue(MockResponse().setResponseCode(200))

        api.execute(Request.Builder().url(api.endpoint("api", "health")).head().build()).use { response ->
            assertEquals(200, response.code)
        }

        assertEquals(3, server.requestCount)
        repeat(2) { attempt ->
            val request = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
            assertEquals("HEAD", request.method)
            assertEquals("/api/health", request.path)
            assertEquals(if (attempt == 0) 1 else 0, request.sequenceNumber)
        }
    }

    @Test
    fun `endpoint escapes segments instead of accepting injected paths or queries`() {
        val url = api.endpoint("api", "families", "11/expenses?other=secret")
        assertEquals(listOf("api", "families", "11/expenses?other=secret"), url.pathSegments)
        assertNull(url.query)
    }

    @Test
    fun `PUT is not repeated after Retry After zero`() = runBlocking {
        assertWriteNotReplayed("PUT")
    }

    @Test
    fun `PATCH is not repeated after Retry After zero`() = runBlocking {
        assertWriteNotReplayed("PATCH")
    }

    @Test
    fun `bodyless DELETE is not repeated after Retry After zero`() = runBlocking {
        assertWriteNotReplayed("DELETE")
    }

    @Test
    fun `writes on successful pooled connections are not replayed after lost responses`(): Unit = runBlocking {
        for (method in listOf("PUT", "PATCH", "DELETE")) {
            warmReusableConnection()
            val before = server.requestCount
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
            val body = if (method == "DELETE") null else "{}".toRequestBody()

            val result = runCatching {
                api.execute(Request.Builder().url(api.endpoint("api", "record")).method(method, body).build()).close()
            }

            assertTrue(result.exceptionOrNull() is IOException)
            assertEquals(before + 1, server.requestCount)
            val request = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
            assertEquals(method, request.method)
            assertEquals(1, request.sequenceNumber)
        }
    }

    private suspend fun assertWriteNotReplayed(method: String) {
        warmReusableConnection()
        server.enqueue(MockResponse().setResponseCode(503).addHeader("Retry-After", "0"))
        server.enqueue(MockResponse().setResponseCode(204))
        val body = if (method == "DELETE") null else "{}".toRequestBody()

        api.execute(Request.Builder().url(api.endpoint("api", "record")).method(method, body).build()).use { response ->
            assertEquals(503, response.code)
        }

        assertEquals(2, server.requestCount)
        val request = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertEquals(method, request.method)
        if (method == "DELETE") assertEquals(0L, request.bodySize)
    }

    private suspend fun warmReusableConnection() {
        // Match the observed fault: the server closes a connection that already
        // served a successful request, rather than failing its first exchange.
        server.enqueue(MockResponse().setBody("{\"ok\":true}"))
        api.execute(Request.Builder().url(api.endpoint("api", "health")).get().build()).use { response ->
            assertEquals(200, response.code)
            assertEquals("{\"ok\":true}", api.readBoundedBody(response))
        }
        assertEquals(0, requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)).sequenceNumber)
    }
}
