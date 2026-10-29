package com.bookkeeper.android.data.auth

import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OkHttpAuthRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var repository: OkHttpAuthRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        repository = newRepository()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `sign in verifies cookie backed status and returns verified family data`(): Unit = runBlocking {
        enqueueSignIn()
        server.enqueue(json(STATUS.replace("Our family", "Verified family")))

        val session = repository.signIn("  owner@example.com  ", " password with spaces ")

        assertEquals(AuthUser(7, "owner@example.com"), session.user)
        assertEquals(listOf(AuthFamily(11, "Verified family", "owner")), session.families)
        val signIn = takeRequest()
        assertEquals("POST", signIn.method)
        assertEquals("/api/auth/signin", signIn.path)
        assertNull(signIn.getHeader("Cookie"))
        val body = JSONObject(signIn.body.readUtf8())
        assertEquals("owner@example.com", body.getString("email"))
        assertEquals(" password with spaces ", body.getString("password"))
        val status = takeRequest()
        assertEquals("GET", status.method)
        assertEquals("/api/auth/status", status.path)
        assertEquals("et_session=session-token", status.getHeader("Cookie"))
    }

    @Test
    fun `incorrect credentials return a safe typed failure without requesting status`(): Unit = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(401)
                .setBody("<html>secret-password owner@example.com</html>"),
        )

        val failure = expectFailure(AuthFailureReason.INVALID_CREDENTIALS) {
            repository.signIn("owner@example.com", "secret-password")
        }

        assertFalse(failure.message.orEmpty().contains("secret-password"))
        assertFalse(failure.message.orEmpty().contains("owner@example.com"))
        assertFalse(failure.message.orEmpty().contains("<html>"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `malformed sign in payload clears any cookie from the response`(): Unit = runBlocking {
        server.enqueue(json("""{"user":{"email":"owner@example.com"},"families":[]}""")
            .addHeader("Set-Cookie", COOKIE))
        expectFailure(AuthFailureReason.INVALID_RESPONSE) {
            repository.signIn("owner@example.com", "password")
        }

        server.enqueue(json("""{"ok":true}"""))
        repository.signOut()

        takeRequest()
        assertNull(takeRequest().getHeader("Cookie"))
    }

    @Test
    fun `non JSON success returns invalid response rather than raw body`(): Unit = runBlocking {
        server.enqueue(json("<html>Proxy error with sensitive content</html>"))
        val failure = expectFailure(AuthFailureReason.INVALID_RESPONSE) {
            repository.signIn("owner@example.com", "password")
        }
        assertFalse(failure.message.orEmpty().contains("sensitive content"))
    }

    @Test
    fun `unverified status rejects sign in and clears the session`(): Unit = runBlocking {
        enqueueSignIn()
        server.enqueue(json("""{"required":true,"authenticated":false}"""))

        expectFailure(AuthFailureReason.INVALID_RESPONSE) {
            repository.signIn("owner@example.com", "password")
        }
        server.enqueue(json("""{"ok":true}"""))
        repository.signOut()

        takeRequest()
        assertEquals("et_session=session-token", takeRequest().getHeader("Cookie"))
        assertNull(takeRequest().getHeader("Cookie"))
    }

    @Test
    fun `secure cookie over HTTP produces a session verification error without weakening cookies`(): Unit = runBlocking {
        server.enqueue(json(SIGN_IN).addHeader("Set-Cookie", "$COOKIE; Secure"))
        server.enqueue(json("""{"required":true,"authenticated":false}"""))

        expectFailure(AuthFailureReason.INVALID_RESPONSE) {
            repository.signIn("owner@example.com", "password")
        }

        assertEquals("/api/auth/signin", takeRequest().path)
        val status = takeRequest()
        assertEquals("/api/auth/status", status.path)
        assertNull(status.getHeader("Cookie"))
        server.enqueue(json("""{"ok":true}"""))
        repository.signOut()
        assertNull(takeRequest().getHeader("Cookie"))
    }

    @Test
    fun `rejected verification status does not report incorrect credentials`(): Unit = runBlocking {
        for (statusCode in listOf(401, 403)) {
            enqueueSignIn()
            server.enqueue(MockResponse().setResponseCode(statusCode).setBody("private status details"))

            expectFailure(AuthFailureReason.INVALID_RESPONSE) {
                repository.signIn("owner@example.com", "password")
            }

            takeRequest()
            assertEquals("et_session=session-token", takeRequest().getHeader("Cookie"))
            server.enqueue(json("""{"ok":true}"""))
            repository.signOut()
            assertNull(takeRequest().getHeader("Cookie"))
        }
    }

    @Test
    fun `sign in bad request and forbidden response are not credential failures`(): Unit = runBlocking {
        for ((statusCode, reason) in listOf(
            400 to AuthFailureReason.INVALID_RESPONSE,
            403 to AuthFailureReason.SERVER,
        )) {
            server.enqueue(MockResponse().setResponseCode(statusCode).setBody("private request details"))

            expectFailure(reason) { repository.signIn("owner@example.com", "password") }

            assertEquals("/api/auth/signin", takeRequest().path)
        }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `success without a session cookie cannot authenticate`(): Unit = runBlocking {
        server.enqueue(json(SIGN_IN))
        server.enqueue(json(STATUS))

        expectFailure(AuthFailureReason.INVALID_RESPONSE) {
            repository.signIn("owner@example.com", "password")
        }

        assertEquals(2, server.requestCount)
        takeRequest()
        assertNull(takeRequest().getHeader("Cookie"))
    }

    @Test
    fun `status for a different account is rejected`(): Unit = runBlocking {
        enqueueSignIn()
        server.enqueue(json(STATUS.replace("\"id\":7", "\"id\":8")))

        expectFailure(AuthFailureReason.INVALID_RESPONSE) {
            repository.signIn("owner@example.com", "password")
        }
    }

    @Test
    fun `sign out sends current cookie and clears it locally`(): Unit = runBlocking {
        signInSuccessfully()
        takeRequest()
        takeRequest()
        server.enqueue(json("""{"ok":true}"""))
        server.enqueue(json("""{"ok":true}"""))

        repository.signOut()
        repository.signOut()

        val first = takeRequest()
        assertEquals("/api/auth/logout", first.path)
        assertEquals("POST", first.method)
        assertEquals("et_session=session-token", first.getHeader("Cookie"))
        assertNull(takeRequest().getHeader("Cookie"))
    }

    @Test
    fun `failed server logout still clears local cookies`(): Unit = runBlocking {
        signInSuccessfully()
        takeRequest()
        takeRequest()
        server.enqueue(MockResponse().setResponseCode(503).setBody("private server failure"))

        expectFailure(AuthFailureReason.SERVER) { repository.signOut() }
        assertEquals("et_session=session-token", takeRequest().getHeader("Cookie"))
        server.enqueue(json("""{"ok":true}"""))
        repository.signOut()
        assertNull(takeRequest().getHeader("Cookie"))
    }

    @Test
    fun `truncated status response clears a newly issued cookie`(): Unit = runBlocking {
        enqueueSignIn()
        // Headers have already arrived, so this verifies failed body consumption
        // without assuming a safe GET cannot recover a dropped idle connection.
        server.enqueue(MockResponse().setBody("{").setHeader("Content-Length", 50)
            .setSocketPolicy(SocketPolicy.DISCONNECT_AT_END))

        expectFailure(AuthFailureReason.NETWORK) {
            repository.signIn("owner@example.com", "password")
        }

        takeRequest()
        takeRequest()
        server.enqueue(json("""{"ok":true}"""))
        repository.signOut()
        assertNull(takeRequest().getHeader("Cookie"))
    }

    @Test
    fun `status read recovers dropped connection without replaying credentials`(): Unit = runBlocking {
        enqueueSignIn()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        server.enqueue(json(STATUS))

        val session = repository.signIn("owner@example.com", "password")

        assertEquals(7L, session.user.id)
        assertEquals(3, server.requestCount)
        val signIn = takeRequest()
        assertEquals("POST", signIn.method)
        assertEquals("/api/auth/signin", signIn.path)
        repeat(2) {
            val status = takeRequest()
            assertEquals("GET", status.method)
            assertEquals("/api/auth/status", status.path)
            assertEquals("et_session=session-token", status.getHeader("Cookie"))
        }
    }

    @Test
    fun `repository instances do not share cookies`(): Unit = runBlocking {
        signInSuccessfully()
        takeRequest()
        takeRequest()
        server.enqueue(json("""{"ok":true}"""))

        newRepository().signOut()

        assertNull(takeRequest().getHeader("Cookie"))
    }

    @Test
    fun `redirects are not followed and cannot leak cookies to a second origin`(): Unit = runBlocking {
        val otherOrigin = MockWebServer()
        otherOrigin.start()
        try {
            server.enqueue(MockResponse().setResponseCode(302)
                .addHeader("Set-Cookie", COOKIE)
                .addHeader("Location", otherOrigin.url("/collect")))

            expectFailure(AuthFailureReason.SERVER) {
                repository.signIn("owner@example.com", "password")
            }

            assertEquals(1, server.requestCount)
            assertNull(otherOrigin.takeRequest(100, TimeUnit.MILLISECONDS))
        } finally {
            otherOrigin.shutdown()
        }
    }

    @Test
    fun `cookie jar accepts only the session cookie`(): Unit = runBlocking {
        server.enqueue(json(SIGN_IN)
            .addHeader("Set-Cookie", COOKIE)
            .addHeader("Set-Cookie", "unrelated=private; Path=/"))
        server.enqueue(json(STATUS))

        repository.signIn("owner@example.com", "password")

        takeRequest()
        assertEquals("et_session=session-token", takeRequest().getHeader("Cookie"))
    }

    @Test
    fun `cleartext requires explicit local development opt in`() {
        val noOptIn = runCatching { OkHttpAuthRepository(server.url("/").toString()) }
        val publicHttp = runCatching {
            OkHttpAuthRepository("http://example.com", allowInsecureLocalhost = true)
        }
        val credentialUrl = runCatching { OkHttpAuthRepository("https://user:secret@example.com") }
        val pathUrl = runCatching { OkHttpAuthRepository("https://example.com/api") }

        assertTrue(noOptIn.exceptionOrNull() is IllegalArgumentException)
        assertTrue(publicHttp.exceptionOrNull() is IllegalArgumentException)
        assertTrue(credentialUrl.exceptionOrNull() is IllegalArgumentException)
        assertTrue(pathUrl.exceptionOrNull() is IllegalArgumentException)
    }

    private fun newRepository() = OkHttpAuthRepository(
        baseUrl = server.url("/").newBuilder().host("127.0.0.1").build().toString(),
        allowInsecureLocalhost = true,
    )

    private fun enqueueSignIn() {
        server.enqueue(json(SIGN_IN).addHeader("Set-Cookie", COOKIE))
    }

    private suspend fun signInSuccessfully() {
        enqueueSignIn()
        server.enqueue(json(STATUS))
        repository.signIn("owner@example.com", "password")
    }

    private fun json(body: String) = MockResponse()
        .addHeader("Content-Type", "application/json")
        .setBody(body)

    private fun takeRequest(): RecordedRequest =
        requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)) { "Expected an HTTP request." }

    private suspend fun expectFailure(
        reason: AuthFailureReason,
        action: suspend () -> Unit,
    ): AuthFailure {
        try {
            action()
        } catch (failure: AuthFailure) {
            assertEquals(reason, failure.reason)
            return failure
        }
        throw AssertionError("Expected AuthFailure: $reason")
    }

    private companion object {
        const val COOKIE = "et_session=session-token; Path=/; HttpOnly; SameSite=Lax"
        const val SIGN_IN = """{"user":{"id":7,"email":"owner@example.com"},"families":[{"id":11,"name":"Our family","user_id":7,"role":"owner"}]}"""
        const val STATUS = """{"required":true,"authenticated":true,"user":{"id":7,"email":"owner@example.com"},"families":[{"id":11,"name":"Our family","user_id":7,"role":"owner"}]}"""
    }
}
