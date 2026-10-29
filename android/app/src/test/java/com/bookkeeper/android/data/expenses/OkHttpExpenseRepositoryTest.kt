package com.bookkeeper.android.data.expenses

import com.bookkeeper.android.data.auth.AuthFamily
import com.bookkeeper.android.data.auth.OkHttpAuthRepository
import com.bookkeeper.android.data.network.BookKeeperApiClient
import java.math.BigDecimal
import java.net.InetAddress
import java.time.LocalDate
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

class OkHttpExpenseRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var api: BookKeeperApiClient
    private lateinit var repository: OkHttpExpenseRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        // A deliberate connection failure must not make a subsequent retry choose
        // localhost's other address family, where this server is not listening.
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        val origin = server.url("/").newBuilder().host("127.0.0.1").build()
        api = BookKeeperApiClient(origin.toString(), allowInsecureLocalhost = true)
        repository = OkHttpExpenseRepository(api)
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun `auth and expenses share session and logout removes it from family reads`(): Unit = runBlocking {
        val auth = OkHttpAuthRepository(api)
        val session = """{"user":{"id":7,"email":"fixture@example.com"},"families":[]}"""
        server.enqueue(json(session).addHeader("Set-Cookie", "et_session=fixture; Path=/; HttpOnly"))
        server.enqueue(json("""{"required":true,"authenticated":true,"user":{"id":7,"email":"fixture@example.com"},"families":[]}"""))
        server.enqueue(json("""[{"id":11,"name":"Updated family","role":"owner"}]"""))
        server.enqueue(json(page()))
        server.enqueue(json("""{"ok":true}"""))
        server.enqueue(json("[]"))

        auth.signIn("fixture@example.com", "fixture-password")
        assertEquals(listOf(AuthFamily(11, "Updated family", "owner")), repository.getFamilies())
        repository.getExpenses(11)
        auth.signOut()
        repository.getFamilies()

        assertNull(takeRequest().getHeader("Cookie"))
        assertEquals("et_session=fixture", takeRequest().getHeader("Cookie"))
        val families = takeRequest()
        assertEquals("/api/families", families.path)
        assertEquals("et_session=fixture", families.getHeader("Cookie"))
        assertEquals("et_session=fixture", takeRequest().getHeader("Cookie"))
        assertEquals("et_session=fixture", takeRequest().getHeader("Cookie"))
        assertNull(takeRequest().getHeader("Cookie"))
    }

    @Test
    fun `expense page uses family scope bounded page size and encoded opaque cursor`(): Unit = runBlocking {
        server.enqueue(json(page(nextCursor = "next-cursor")))

        val result = repository.getExpenses(11, "opaque+/cursor==")

        val url = requireNotNull(takeRequest().requestUrl)
        assertEquals("/api/families/11/expenses", url.encodedPath)
        assertEquals("50", url.queryParameter("limit"))
        assertEquals("opaque+/cursor==", url.queryParameter("cursor"))
        assertEquals("next-cursor", result.nextCursor)
        assertEquals(1, result.total)
        assertEquals(BigDecimal("123.45"), result.totalAmount)
        assertEquals(LocalDate.of(2026, 10, 29), result.items.single().date)
        assertEquals(BigDecimal("123.45"), result.items.single().amount)
        assertEquals(11L, result.items.single().familyId)
        assertEquals("Food", result.items.single().categoryName)
        assertEquals("#ef4444", result.items.single().categoryColor)
        assertEquals(7L, result.items.single().version)
        assertEquals(listOf(2026, 2025), result.years)
    }

    @Test
    fun `ledger pagination and summary use identical encoded filters`(): Unit = runBlocking {
        val filters = ExpenseFilters(
            categoryId = 2,
            from = LocalDate.of(2026, 10, 1),
            toExclusive = LocalDate.of(2026, 11, 1),
            query = "  lunch + café & literal=%_\\  ",
        )
        server.enqueue(json(page("page-two")))
        server.enqueue(json(page()))
        server.enqueue(json("[$SUMMARY]"))

        repository.getExpenses(11, filters = filters)
        repository.getExpenses(11, cursor = "page-two", filters = filters)
        repository.getExpenseSummary(11, filters)

        repeat(3) { index ->
            val request = takeRequest()
            val url = requireNotNull(request.requestUrl)
            assertEquals("GET", request.method)
            assertEquals(if (index == 2) "/api/families/11/expenses/summary" else "/api/families/11/expenses", url.encodedPath)
            assertEquals("2", url.queryParameter("category_id"))
            assertEquals("2026-10-01", url.queryParameter("from"))
            assertEquals("2026-11-01", url.queryParameter("to"))
            assertEquals("lunch + café & literal=%_\\", url.queryParameter("q"))
            assertNull(url.queryParameter("month"))
            assertEquals(if (index == 2) null else "50", url.queryParameter("limit"))
            assertEquals(if (index == 1) "page-two" else null, url.queryParameter("cursor"))
        }
    }

    @Test
    fun `summary returns monthly projections with exact aggregate amounts and uncategorized buckets`(): Unit = runBlocking {
        val uncategorized = """{"date":"2026-09-01","category_id":null,"category_name":null,"category_color":null,"amount":"10000000001.01"}"""
        server.enqueue(json("[$uncategorized,$SUMMARY]"))

        val result = repository.getExpenseSummary(11)

        assertEquals(listOf(
            ExpenseSummary(LocalDate.of(2026, 9, 1), null, null, null, BigDecimal("10000000001.01")),
            ExpenseSummary(LocalDate.of(2026, 10, 1), 2, "Food", "#ef4444", BigDecimal("123.45")),
        ), result)
        val url = requireNotNull(takeRequest().requestUrl)
        assertEquals("/api/families/11/expenses/summary", url.encodedPath)
        assertNull(url.query)
    }

    @Test
    fun `empty summary is valid and whitespace search is omitted`(): Unit = runBlocking {
        server.enqueue(json("[]"))

        assertTrue(repository.getExpenseSummary(11, ExpenseFilters(query = " \t ")).isEmpty())

        assertNull(requireNotNull(takeRequest().requestUrl).query)
    }

    @Test
    fun `invalid filters are rejected locally for ledger and summary`(): Unit = runBlocking {
        val from = LocalDate.of(2026, 10, 1)
        for (filters in listOf(
            ExpenseFilters(categoryId = 0),
            ExpenseFilters(query = "x".repeat(201)),
            ExpenseFilters(from = from, toExclusive = from),
            ExpenseFilters(from = from, toExclusive = from.minusDays(1)),
            ExpenseFilters(from = LocalDate.of(0, 1, 1)),
            ExpenseFilters(toExclusive = LocalDate.of(10000, 1, 1)),
        )) {
            expectFailure(ExpenseFailureReason.VALIDATION) { repository.getExpenses(11, filters = filters) }
            expectFailure(ExpenseFailureReason.VALIDATION) { repository.getExpenseSummary(11, filters) }
        }

        assertEquals(0, server.requestCount)
    }

    @Test
    fun `summary rejects invalid bucket dates amounts IDs and duplicate month categories`(): Unit = runBlocking {
        for (body in listOf(
            "[${SUMMARY.replace("2026-10-01", "2026-10-02")}]",
            "[${SUMMARY.replace("2026-10-01", "2026-02-30")}]",
            "[${SUMMARY.replace("\"category_id\":2", "\"category_id\":\"2\"")}]",
            "[${SUMMARY.replace("123.45", "-1")}]",
            "[${SUMMARY.replace("123.45", "1.001")}]",
            "[$SUMMARY,$SUMMARY]",
            "{\"items\":[]}",
        )) {
            server.enqueue(json(body))

            expectFailure(ExpenseFailureReason.INVALID_RESPONSE) { repository.getExpenseSummary(11) }
        }
    }

    @Test
    fun `summary errors remain typed safe and bounded`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("private category and expense details"))
        val failure = expectFailure(ExpenseFailureReason.UNAUTHENTICATED) { repository.getExpenseSummary(11) }
        assertFalse(failure.message.orEmpty().contains("private"))
        server.enqueue(json(" ".repeat(1_048_577)))

        expectFailure(ExpenseFailureReason.INVALID_RESPONSE) { repository.getExpenseSummary(11) }
    }

    @Test
    fun `family years are distinct descending and not derived from filtered expense dates`(): Unit = runBlocking {
        server.enqueue(json(page().replace("\"years\":[2026,2025]", "\"years\":[2024,2026,2024]")))

        val result = repository.getExpenses(11, filters = ExpenseFilters(from = LocalDate.of(2026, 10, 1)))

        assertEquals(listOf(2026, 2024), result.years)
        assertEquals(listOf(2026), result.items.map { it.date.year })
    }

    @Test
    fun `missing or invalid wire versions are rejected instead of inventing edit versions`(): Unit = runBlocking {
        for (body in listOf(
            page().replace(",\"version\":7", ""),
            page().replace("\"version\":7", "\"version\":0"),
            page().replace("\"version\":7", "\"version\":-1"),
            page().replace("\"version\":7", "\"version\":1.5"),
            page().replace("\"version\":7", "\"version\":\"7\""),
        )) {
            server.enqueue(json(body))

            expectFailure(ExpenseFailureReason.INVALID_RESPONSE) { repository.getExpenses(11) }
        }
    }

    @Test
    fun `invalid or missing family years are rejected`(): Unit = runBlocking {
        for (body in listOf(
            page().replace(",\"years\":[2026,2025]", ""),
            page().replace("\"years\":[2026,2025]", "\"years\":null"),
            page().replace("\"years\":[2026,2025]", "\"years\":[\"2026\"]"),
            page().replace("\"years\":[2026,2025]", "\"years\":[0]"),
            page().replace("\"years\":[2026,2025]", "\"years\":[10000]"),
        )) {
            server.enqueue(json(body))

            expectFailure(ExpenseFailureReason.INVALID_RESPONSE) { repository.getExpenses(11) }
        }
    }

    @Test
    fun `category colors preserve server values and use gray when omitted`(): Unit = runBlocking {
        server.enqueue(json("""[{"id":2,"family_id":11,"name":"Food","color":"#ef4444"},{"id":3,"family_id":11,"name":"Travel"},{"id":4,"family_id":11,"name":"Other","color":"unrecognized display color"}]"""))

        val categories = repository.getCategories(11)

        assertEquals(listOf("#ef4444", "#6b7280", "unrecognized display color"), categories.map { it.color })
    }

    @Test
    fun `categories are scoped to the requested family`(): Unit = runBlocking {
        server.enqueue(json("""[{"id":2,"family_id":11,"name":"Food"}]"""))

        assertEquals(listOf(ExpenseCategory(2, 11, "Food")), repository.getCategories(11))
        assertEquals("/api/families/11/categories", takeRequest().path)
    }

    @Test
    fun `category creation shares the signed in session and sends trimmed name and default color`(): Unit = runBlocking {
        val auth = OkHttpAuthRepository(api)
        server.enqueue(json("""{"user":{"id":7,"email":"fixture@example.com"},"families":[]}""")
            .addHeader("Set-Cookie", "et_session=fixture; Path=/; HttpOnly"))
        server.enqueue(json("""{"required":true,"authenticated":true,"user":{"id":7,"email":"fixture@example.com"},"families":[]}"""))
        server.enqueue(json(CATEGORY).setResponseCode(201))
        auth.signIn("fixture@example.com", "fixture-password")

        assertEquals(ExpenseCategory(2, 11, "Food"), repository.createCategory(11, "  Food  "))

        takeRequest()
        takeRequest()
        val request = takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/families/11/categories", request.path)
        assertEquals("et_session=fixture", request.getHeader("Cookie"))
        assertNull(request.getHeader("Idempotency-Key"))
        val body = JSONObject(request.body.readUtf8())
        assertEquals(2, body.length())
        assertEquals("Food", body.getString("name"))
        assertEquals("#6b7280", body.getString("color"))
    }

    @Test
    fun `category creation accepts an explicit canonical color and normalizes hex case`(): Unit = runBlocking {
        server.enqueue(json(CATEGORY.replace("#6b7280", "#12abef")).setResponseCode(201))

        val created = repository.createCategory(11, "Food", "#12ABEF")

        assertEquals("#12abef", created.color)
        assertEquals("#12abef", JSONObject(takeRequest().body.readUtf8()).getString("color"))
    }

    @Test
    fun `category color update uses scoped PATCH and returns the verified category`(): Unit = runBlocking {
        server.enqueue(json(CATEGORY.replace("#6b7280", "#12abef")))

        assertEquals(ExpenseCategory(2, 11, "Food", "#12abef"), repository.updateCategoryColor(11, 2, "#12ABEF"))

        val request = takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/families/11/categories/2", request.path)
        val body = JSONObject(request.body.readUtf8())
        assertEquals(1, body.length())
        assertEquals("#12abef", body.getString("color"))
    }

    @Test
    fun `category writes reject invalid input colors without networking`(): Unit = runBlocking {
        for (color in listOf("", "red", "#fff", "#12345678", " #123456", "#12345g")) {
            expectFailure(ExpenseFailureReason.VALIDATION) { repository.createCategory(11, "Food", color) }
            expectFailure(ExpenseFailureReason.VALIDATION) { repository.updateCategoryColor(11, 2, color) }
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `category color update rejects wrong record family or returned color`(): Unit = runBlocking {
        for (body in listOf(
            CATEGORY.replace("\"id\":2", "\"id\":3"),
            CATEGORY.replace("\"family_id\":11", "\"family_id\":12"),
            CATEGORY.replace("#6b7280", "#123456"),
        )) {
            server.enqueue(json(body))

            expectFailure(ExpenseFailureReason.INVALID_RESPONSE) { repository.updateCategoryColor(11, 2, "#6b7280") }
        }
    }

    @Test
    fun `single expense read update and delete share the session and preserve the edit version`(): Unit = runBlocking {
        signInFixture()
        server.enqueue(json(EXPENSE))
        server.enqueue(json(EXPENSE.replace("\"version\":7", "\"version\":8")))
        server.enqueue(MockResponse().setResponseCode(204))

        assertEquals(7L, repository.getExpense(11, 3).version)
        assertEquals(8L, repository.updateExpense(11, 3, newExpense(), 7).version)
        repository.deleteExpense(11, 3)

        for (method in listOf("GET", "PUT", "DELETE")) {
            val request = takeRequest()
            assertEquals(method, request.method)
            assertEquals("/api/families/11/expenses/3", request.path)
            assertEquals("et_session=fixture", request.getHeader("Cookie"))
            if (method == "PUT") {
                val body = JSONObject(request.body.readUtf8())
                assertEquals(7L, body.getLong("version"))
                assertEquals("123.45", body.get("amount"))
                assertEquals("Lunch", body.getString("description"))
                assertEquals("2026-10-29", body.getString("date"))
                assertEquals(" Shared lunch ", body.getString("notes"))
                assertFalse(body.has("id"))
                assertFalse(body.has("family_id"))
            }
        }
    }

    @Test
    fun `single expense read rejects mismatched identity family and invalid version`(): Unit = runBlocking {
        for (body in listOf(
            EXPENSE.replace("\"id\":3", "\"id\":4"),
            EXPENSE.replace("\"family_id\":11", "\"family_id\":12"),
            EXPENSE.replace("\"version\":7", "\"version\":0"),
        )) {
            server.enqueue(json(body))

            expectFailure(ExpenseFailureReason.INVALID_RESPONSE) { repository.getExpense(11, 3) }
        }
    }

    @Test
    fun `expense update requires matching identity family and an advanced version`(): Unit = runBlocking {
        for (body in listOf(
            EXPENSE.replace("\"id\":3", "\"id\":4").replace("\"version\":7", "\"version\":8"),
            EXPENSE.replace("\"family_id\":11", "\"family_id\":12").replace("\"version\":7", "\"version\":8"),
            EXPENSE,
            EXPENSE.replace("\"version\":7", "\"version\":6"),
        )) {
            server.enqueue(json(body))

            expectFailure(ExpenseFailureReason.INVALID_RESPONSE) { repository.updateExpense(11, 3, newExpense(), 7) }
        }
        server.enqueue(json(EXPENSE.replace("\"version\":7", "\"version\":9")))
        assertEquals(9L, repository.updateExpense(11, 3, newExpense(), 7).version)
    }

    @Test
    fun `expense and category deletes require 204 and keep missing responses typed`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(MockResponse().setResponseCode(204))
        repository.deleteExpense(11, 3)
        repository.deleteCategory(11, 2)
        assertEquals("DELETE", takeRequest().method)
        val categoryDelete = takeRequest()
        assertEquals("DELETE", categoryDelete.method)
        assertEquals("/api/families/11/categories/2", categoryDelete.path)

        server.enqueue(MockResponse().setResponseCode(404).setBody("private absent expense details"))
        server.enqueue(MockResponse().setResponseCode(404).setBody("private absent category details"))
        expectFailure(ExpenseFailureReason.NOT_FOUND) { repository.deleteExpense(11, 3) }
        expectFailure(ExpenseFailureReason.NOT_FOUND) { repository.deleteCategory(11, 2) }
        server.enqueue(json("{\"ok\":true,\"private\":\"unexpected body\"}"))
        expectFailure(ExpenseFailureReason.INVALID_RESPONSE) { repository.deleteExpense(11, 3) }
    }

    @Test
    fun `edit conflict is safe and does not trigger automatic read or write retries`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(409).setBody("private concurrent editor details"))

        val failure = expectFailure(ExpenseFailureReason.CONFLICT) { repository.updateExpense(11, 3, newExpense(), 7) }

        assertFalse(failure.message.orEmpty().contains("private"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `413 rejected writes remain validation failures even with oversized private error bodies`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(413).setBody("private rejected draft details ".repeat(50_000)))
        server.enqueue(MockResponse().setResponseCode(413).setBody("private rejected create details"))

        val editFailure = expectFailure(ExpenseFailureReason.VALIDATION) {
            repository.updateExpense(11, 3, newExpense(), 7)
        }
        val createFailure = expectFailure(ExpenseFailureReason.VALIDATION) {
            repository.createExpense(11, newExpense(), "request-key-123")
        }

        assertFalse(editFailure.message.orEmpty().contains("private"))
        assertFalse(createFailure.message.orEmpty().contains("private"))
        assertEquals(2, server.requestCount)
        assertEquals("PUT", takeRequest().method)
        assertEquals("POST", takeRequest().method)
    }

    @Test
    fun `record reads and update responses retain the bounded allocation limit`(): Unit = runBlocking {
        server.enqueue(json(" ".repeat(1_048_577)))
        expectFailure(ExpenseFailureReason.INVALID_RESPONSE) { repository.getExpense(11, 3) }
        server.enqueue(json(" ".repeat(1_048_577)))
        expectFailure(ExpenseFailureReason.INVALID_RESPONSE) { repository.updateExpense(11, 3, newExpense(), 7) }
    }

    @Test
    fun `invalid record identity or edit payload never reaches the server`(): Unit = runBlocking {
        for (id in listOf(0L, -1L, 9_007_199_254_740_992L)) {
            expectFailure(ExpenseFailureReason.VALIDATION) { repository.getExpense(11, id) }
            expectFailure(ExpenseFailureReason.VALIDATION) { repository.updateExpense(11, id, newExpense(), 7) }
            expectFailure(ExpenseFailureReason.VALIDATION) { repository.deleteExpense(11, id) }
            expectFailure(ExpenseFailureReason.VALIDATION) { repository.updateCategoryColor(11, id, "#6b7280") }
            expectFailure(ExpenseFailureReason.VALIDATION) { repository.deleteCategory(11, id) }
            expectFailure(ExpenseFailureReason.VALIDATION) { repository.updateExpense(11, 3, newExpense(), id) }
        }
        expectFailure(ExpenseFailureReason.VALIDATION) {
            repository.updateExpense(11, 3, newExpense().copy(amount = BigDecimal("1.001")), 7)
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `category name accepts the trimmed thousand character boundary`(): Unit = runBlocking {
        val name = "x".repeat(1000)
        server.enqueue(json(JSONObject().put("id", 2).put("family_id", 11).put("name", name).toString())
            .setResponseCode(201))

        assertEquals(name, repository.createCategory(11, " $name ").name)

        assertEquals(name, JSONObject(takeRequest().body.readUtf8()).getString("name"))
    }

    @Test
    fun `invalid category name or family is rejected without sending a request`(): Unit = runBlocking {
        for (name in listOf("", " \t\n ", "x".repeat(1001))) {
            expectFailure(ExpenseFailureReason.VALIDATION) { repository.createCategory(11, name) }
        }
        expectFailure(ExpenseFailureReason.VALIDATION) { repository.createCategory(0, "Food") }

        assertEquals(0, server.requestCount)
    }

    @Test
    fun `created category rejects foreign family malformed IDs and unexpected names`(): Unit = runBlocking {
        for (body in listOf(
            CATEGORY.replace("\"family_id\":11", "\"family_id\":12"),
            CATEGORY.replace("\"id\":2", "\"id\":\"2\""),
            CATEGORY.replace("\"id\":2", "\"id\":0"),
            CATEGORY.replace("\"name\":\"Food\"", "\"name\":null"),
            CATEGORY.replace("\"name\":\"Food\"", "\"name\":\"Unexpected category\""),
        )) {
            server.enqueue(json(body).setResponseCode(201))

            expectFailure(ExpenseFailureReason.INVALID_RESPONSE) { repository.createCategory(11, "Food") }

            assertEquals("/api/families/11/categories", takeRequest().path)
        }
    }

    @Test
    fun `duplicate category failure is classified safely without automatic reconciliation`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(400).setBody("private category details: already exists"))

        val failure = expectFailure(ExpenseFailureReason.VALIDATION) { repository.createCategory(11, "Food") }

        assertFalse(failure.message.orEmpty().contains("private"))
        assertFalse(failure.message.orEmpty().contains("already exists"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `lost category POST response is not replayed or reconciled automatically`(): Unit = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        server.enqueue(json(CATEGORY).setResponseCode(201))

        expectFailure(ExpenseFailureReason.NETWORK) { repository.createCategory(11, "Food") }

        assertEquals(1, server.requestCount)
        assertEquals("POST", takeRequest().method)
    }

    @Test
    fun `items remain valid when a concurrent insert makes the count snapshot older`(): Unit = runBlocking {
        server.enqueue(json(page().replace("\"total\":1", "\"total\":0")
            .replace("\"total_amount\":\"123.45\"", "\"total_amount\":\"0\"")))

        val result = repository.getExpenses(11)

        assertEquals(1, result.items.size)
        assertEquals(0, result.total)
        assertEquals(BigDecimal.ZERO, result.totalAmount)
        assertEquals(11L, result.items.single().familyId)
    }

    @Test
    fun `create sends exact decimal amount date and original idempotency key`(): Unit = runBlocking {
        server.enqueue(json(EXPENSE.replace("123.45", "9999999999.99")).setResponseCode(201))
        val input = newExpense().copy(amount = BigDecimal("9999999999.99"))

        val created = repository.createExpense(11, input, "stable-request-key")

        assertEquals(BigDecimal("9999999999.99"), created.amount)
        val request = takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/families/11/expenses", request.path)
        assertEquals("stable-request-key", request.getHeader("Idempotency-Key"))
        val body = JSONObject(request.body.readUtf8())
        assertEquals("9999999999.99", body.get("amount"))
        assertEquals("Lunch", body.getString("description"))
        assertEquals("2026-10-29", body.getString("date"))
        assertEquals(2, body.getInt("category_id"))
        assertEquals(" Shared lunch ", body.getString("notes"))
        assertFalse(body.has("family_id"))
    }

    @Test
    fun `uncategorized expense sends explicit nulls and accepts idempotent replay success`(): Unit = runBlocking {
        server.enqueue(json(EXPENSE.replace("\"category_id\":2", "\"category_id\":null")
            .replace("\"category_name\":\"Food\"", "\"category_name\":null")))

        repository.createExpense(11, newExpense().copy(categoryId = null, notes = null), "request-key-123")

        val body = JSONObject(takeRequest().body.readUtf8())
        assertTrue(body.isNull("category_id"))
        assertTrue(body.isNull("notes"))
        assertEquals("123.45", body.getString("amount"))
    }

    @Test
    fun `lost POST response is not replayed and explicit retry reuses caller key`(): Unit = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))

        expectFailure(ExpenseFailureReason.NETWORK) {
            repository.createExpense(11, newExpense(), "retry-key-123")
        }
        assertEquals(1, server.requestCount)
        val first = takeRequest()
        server.enqueue(json(EXPENSE))

        repository.createExpense(11, newExpense(), "retry-key-123")

        val retry = takeRequest()
        assertEquals(first.getHeader("Idempotency-Key"), retry.getHeader("Idempotency-Key"))
        assertEquals(first.body.readUtf8(), retry.body.readUtf8())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `retry after zero does not automatically repeat a POST`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503).addHeader("Retry-After", "0"))
        server.enqueue(json(EXPENSE))

        expectFailure(ExpenseFailureReason.SERVER) {
            repository.createExpense(11, newExpense(), "request-key-123")
        }

        assertEquals(1, server.requestCount)
        assertEquals("request-key-123", takeRequest().getHeader("Idempotency-Key"))
    }

    @Test
    fun `HTTP errors have safe precise classifications`(): Unit = runBlocking {
        for ((code, reason) in listOf(
            400 to ExpenseFailureReason.VALIDATION,
            401 to ExpenseFailureReason.UNAUTHENTICATED,
            403 to ExpenseFailureReason.FORBIDDEN,
            404 to ExpenseFailureReason.NOT_FOUND,
            409 to ExpenseFailureReason.CONFLICT,
            413 to ExpenseFailureReason.VALIDATION,
            422 to ExpenseFailureReason.VALIDATION,
            503 to ExpenseFailureReason.SERVER,
        )) {
            server.enqueue(MockResponse().setResponseCode(code).setBody("private expense or credential details"))
            val failure = expectFailure(reason) { repository.getExpenses(11) }
            assertFalse(failure.message.orEmpty().contains("private"))
            takeRequest()
        }
    }

    @Test
    fun `foreign family expenses and categories are rejected before exposure`(): Unit = runBlocking {
        server.enqueue(json(page().replace("\"family_id\":11", "\"family_id\":12")))
        expectFailure(ExpenseFailureReason.INVALID_RESPONSE) { repository.getExpenses(11) }
        server.enqueue(json("""[{"id":2,"family_id":12,"name":"Foreign"}]"""))
        expectFailure(ExpenseFailureReason.INVALID_RESPONSE) { repository.getCategories(11) }
        server.enqueue(json(EXPENSE.replace("\"family_id\":11", "\"family_id\":12")))
        expectFailure(ExpenseFailureReason.INVALID_RESPONSE) {
            repository.createExpense(11, newExpense(), "request-key-123")
        }
    }

    @Test
    fun `malformed IDs dates amounts and pagination are rejected`(): Unit = runBlocking {
        for (body in listOf(
            page().replace("\"id\":3", "\"id\":\"3\""),
            page().replace("2026-10-29", "2026-02-30"),
            page().replace("123.45", "123.456"),
            page().replace("\"total\":1", "\"total\":-1"),
            page().replace("\"nextCursor\":null", "\"nextCursor\":3"),
            "<html>unexpected proxy response</html>",
        )) {
            server.enqueue(json(body))
            expectFailure(ExpenseFailureReason.INVALID_RESPONSE) { repository.getExpenses(11) }
        }
    }

    @Test
    fun `duplicate record IDs and oversized response are rejected`(): Unit = runBlocking {
        server.enqueue(json("""{"items":[$EXPENSE,$EXPENSE],"nextCursor":null,"total":2,"total_amount":246.90,"years":[2026]}"""))
        expectFailure(ExpenseFailureReason.INVALID_RESPONSE) { repository.getExpenses(11) }
        server.enqueue(json(" ".repeat(1_048_577)))
        expectFailure(ExpenseFailureReason.INVALID_RESPONSE) { repository.getFamilies() }
    }

    @Test
    fun `invalid local create input never sends a request`(): Unit = runBlocking {
        for (input in listOf(
            newExpense().copy(description = " "),
            newExpense().copy(amount = BigDecimal("0")),
            newExpense().copy(amount = BigDecimal("1.001")),
            newExpense().copy(categoryId = -1),
            newExpense().copy(notes = "x".repeat(4001)),
        )) {
            expectFailure(ExpenseFailureReason.VALIDATION) {
                repository.createExpense(11, input, "request-key-123")
            }
        }
        expectFailure(ExpenseFailureReason.VALIDATION) {
            repository.createExpense(11, newExpense(), "bad")
        }
        expectFailure(ExpenseFailureReason.VALIDATION) { repository.getExpenses(-1) }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `redirect never follows an expense request to a different origin`(): Unit = runBlocking {
        val other = MockWebServer()
        other.start()
        try {
            server.enqueue(MockResponse().setResponseCode(307).addHeader("Location", other.url("/capture")))
            expectFailure(ExpenseFailureReason.SERVER) {
                repository.createExpense(11, newExpense(), "request-key-123")
            }
            assertEquals(1, server.requestCount)
            assertNull(other.takeRequest(100, TimeUnit.MILLISECONDS))
        } finally {
            other.shutdown()
        }
    }

    private fun newExpense() = NewExpense(
        description = " Lunch ", amount = BigDecimal("123.45"),
        date = LocalDate.of(2026, 10, 29), categoryId = 2, notes = " Shared lunch ",
    )

    private suspend fun signInFixture() {
        server.enqueue(json("""{"user":{"id":7,"email":"fixture@example.com"},"families":[]}""")
            .addHeader("Set-Cookie", "et_session=fixture; Path=/; HttpOnly"))
        server.enqueue(json("""{"required":true,"authenticated":true,"user":{"id":7,"email":"fixture@example.com"},"families":[]}"""))
        OkHttpAuthRepository(api).signIn("fixture@example.com", "fixture-password")
        takeRequest()
        takeRequest()
    }

    private fun page(nextCursor: String? = null): String =
        """{"items":[$EXPENSE],"nextCursor":${nextCursor?.let { "\"$it\"" } ?: "null"},"total":1,"total_amount":"123.45","years":[2026,2025]}"""

    private fun json(body: String) = MockResponse().addHeader("Content-Type", "application/json").setBody(body)

    private fun takeRequest(): RecordedRequest =
        requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)) { "Expected an HTTP request." }

    private suspend fun expectFailure(reason: ExpenseFailureReason, action: suspend () -> Unit): ExpenseFailure {
        try {
            action()
        } catch (failure: ExpenseFailure) {
            assertEquals(reason, failure.reason)
            return failure
        }
        throw AssertionError("Expected ExpenseFailure: $reason")
    }

    private companion object {
        const val CATEGORY = """{"id":2,"family_id":11,"name":"Food","color":"#6b7280"}"""
        const val EXPENSE = """{"id":3,"family_id":11,"description":"Lunch","amount":123.45,"date":"2026-10-29","category_id":2,"category_name":"Food","notes":"Shared lunch","category_color":"#ef4444","version":7}"""
        const val SUMMARY = """{"date":"2026-10-01","category_id":2,"category_name":"Food","category_color":"#ef4444","amount":"123.45"}"""
    }
}
