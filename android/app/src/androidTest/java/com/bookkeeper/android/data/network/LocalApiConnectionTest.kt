package com.bookkeeper.android.data.network

import androidx.test.platform.app.InstrumentationRegistry
import com.bookkeeper.android.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Explicit local-development check: no login, account changes, or expense writes. */
class LocalApiConnectionTest {
    @Test
    fun concurrentReadsRecoverAfterLocalServerClosesIdleConnections(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("bookkeeper.localApiCheck") == "true")
        assumeTrue(BuildConfig.API_BASE_URL == "http://10.0.2.2:4000")
        val api = BookKeeperApiClient(BuildConfig.API_BASE_URL, allowInsecureLocalhost = true)
        suspend fun readHealthInParallel() = coroutineScope {
            List(2) {
                async(Dispatchers.IO) {
                    api.execute(Request.Builder().url(api.endpoint("api", "health")).get().build()).use { response ->
                        assertEquals(200, response.code)
                        assertTrue(JSONObject(api.readBoundedBody(response)).getBoolean("ok"))
                    }
                }
            }.awaitAll()
        }
        withTimeout(40_000) {
            readHealthInParallel()
            repeat(2) {
                // Exceed Node's default keep-alive timeout and its close buffer.
                delay(6_500)
                readHealthInParallel()
            }
        }
    }
}
