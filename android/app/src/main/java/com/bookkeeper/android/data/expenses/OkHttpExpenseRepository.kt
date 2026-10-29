package com.bookkeeper.android.data.expenses

import com.bookkeeper.android.data.auth.AuthFamily
import com.bookkeeper.android.data.network.BookKeeperApiClient
import com.bookkeeper.android.data.network.InvalidApiResponse
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

class OkHttpExpenseRepository(
    private val api: BookKeeperApiClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ExpenseRepository {
    override suspend fun getFamilies(): List<AuthFamily> = perform {
        val values = JSONArray(request(Request.Builder().url(api.endpoint("api", "families")).get().build()))
        (0 until values.length()).map { index ->
            val family = values.getJSONObject(index)
            AuthFamily(positiveId(family, "id"), nonBlankString(family, "name"), nonBlankString(family, "role"))
        }.also { requireUniqueIds(it.map(AuthFamily::id)) }
    }

    override suspend fun getExpenses(familyId: Long, cursor: String?, filters: ExpenseFilters): ExpensePage = perform {
        validateFamily(familyId)
        if (cursor != null && (cursor.isBlank() || cursor.length > MAX_CURSOR_LENGTH)) invalidInput()
        val url = filteredUrl(familyEndpoint(familyId, "expenses"), filters).newBuilder()
            .addQueryParameter("limit", "50")
            .apply { if (cursor != null) addQueryParameter("cursor", cursor) }
            .build()
        val json = JSONObject(request(Request.Builder().url(url).get().build()))
        val values = json.getJSONArray("items")
        if (values.length() > 50) invalidResponse()
        val items = (0 until values.length()).map { parseExpense(values.getJSONObject(it), familyId) }
        requireUniqueIds(items.map(Expense::id))
        val next = optionalString(json, "nextCursor")
        if (next != null && (next.isBlank() || next.length > MAX_CURSOR_LENGTH)) invalidResponse()
        val total = nonNegativeInt(json, "total")
        // The backend reads totals and rows in separate statements; concurrent
        // inserts can legitimately make this page newer than its count snapshot.
        if (next != null && items.isEmpty()) invalidResponse()
        ExpensePage(items, next, total, decimal(json, "total_amount", allowZero = true), parseYears(json))
    }

    override suspend fun getExpenseSummary(familyId: Long, filters: ExpenseFilters): List<ExpenseSummary> = perform {
        validateFamily(familyId)
        val endpoint = familyEndpoint(familyId, "expenses").newBuilder().addPathSegment("summary").build()
        val values = JSONArray(request(Request.Builder().url(filteredUrl(endpoint, filters)).get().build()))
        val summaries = (0 until values.length()).map { index ->
            val json = values.getJSONObject(index)
            val date = parseDate(json, "date")
            if (date.dayOfMonth != 1) invalidResponse()
            ExpenseSummary(
                date = date,
                categoryId = if (json.isNull("category_id")) null else positiveId(json, "category_id"),
                categoryName = optionalString(json, "category_name"),
                categoryColor = optionalString(json, "category_color"),
                amount = decimal(json, "amount", allowZero = true),
            )
        }
        // The server groups once per month and category. Duplicate buckets would
        // otherwise silently inflate every native chart derived from this data.
        if (summaries.distinctBy { it.date to it.categoryId }.size != summaries.size) invalidResponse()
        summaries
    }

    override suspend fun getExpense(familyId: Long, id: Long): Expense = perform {
        validateFamily(familyId)
        validateId(id)
        val expense = parseExpense(JSONObject(request(
            Request.Builder().url(recordEndpoint(familyId, "expenses", id)).get().build(),
        )), familyId)
        if (expense.id != id) invalidResponse()
        expense
    }

    override suspend fun getCategories(familyId: Long): List<ExpenseCategory> = perform {
        validateFamily(familyId)
        val values = JSONArray(request(Request.Builder().url(familyEndpoint(familyId, "categories")).get().build()))
        (0 until values.length()).map { parseCategory(values.getJSONObject(it), familyId) }
            .also { requireUniqueIds(it.map(ExpenseCategory::id)) }
    }

    override suspend fun createCategory(familyId: Long, name: String, color: String): ExpenseCategory = perform {
        validateFamily(familyId)
        val normalizedName = name.trim()
        if (normalizedName.isBlank() || normalizedName.length > 1000) invalidInput()
        val normalizedColor = validateColor(color)
        val payload = JSONObject().put("name", normalizedName).put("color", normalizedColor)
        val created = parseCategory(JSONObject(request(
            Request.Builder().url(familyEndpoint(familyId, "categories"))
                .post(payload.toString().toRequestBody(JSON))
                .build(),
        )), familyId)
        if (created.name != normalizedName || !created.color.equals(normalizedColor, ignoreCase = true)) invalidResponse()
        created
    }

    override suspend fun updateCategoryColor(familyId: Long, id: Long, color: String): ExpenseCategory = perform {
        validateFamily(familyId)
        validateId(id)
        val normalizedColor = validateColor(color)
        val payload = JSONObject().put("color", normalizedColor)
        val updated = parseCategory(JSONObject(request(
            Request.Builder().url(recordEndpoint(familyId, "categories", id))
                .patch(payload.toString().toRequestBody(JSON)).build(),
        )), familyId)
        if (updated.id != id || !updated.color.equals(normalizedColor, ignoreCase = true)) invalidResponse()
        updated
    }

    override suspend fun deleteCategory(familyId: Long, id: Long): Unit = perform {
        validateFamily(familyId)
        validateId(id)
        requestNoContent(Request.Builder().url(recordEndpoint(familyId, "categories", id)).delete().build())
    }

    override suspend fun createExpense(familyId: Long, input: NewExpense, idempotencyKey: String): Expense = perform {
        validateFamily(familyId)
        if (!IDEMPOTENCY_KEY.matches(idempotencyKey)) invalidInput()
        val payload = expensePayload(input)
        val json = JSONObject(request(
            Request.Builder().url(familyEndpoint(familyId, "expenses"))
                .header("Idempotency-Key", idempotencyKey)
                .post(payload.toString().toRequestBody(JSON))
                .build(),
        ))
        parseExpense(json, familyId)
    }

    override suspend fun updateExpense(familyId: Long, id: Long, input: NewExpense, version: Long): Expense = perform {
        validateFamily(familyId)
        validateId(id)
        validateId(version)
        val payload = expensePayload(input).put("version", version)
        val updated = parseExpense(JSONObject(request(
            Request.Builder().url(recordEndpoint(familyId, "expenses", id))
                .put(payload.toString().toRequestBody(JSON)).build(),
        )), familyId)
        // Another writer can advance it again before the backend's final SELECT;
        // the returned version must at least be newer than the submitted one.
        if (updated.id != id || updated.version <= version) invalidResponse()
        updated
    }

    override suspend fun deleteExpense(familyId: Long, id: Long): Unit = perform {
        validateFamily(familyId)
        validateId(id)
        requestNoContent(Request.Builder().url(recordEndpoint(familyId, "expenses", id)).delete().build())
    }

    private fun expensePayload(input: NewExpense): JSONObject {
        if (input.description.isBlank() ||
            input.description.length > 1000 || input.amount.signum() <= 0 ||
            input.amount > MAX_AMOUNT || input.amount.stripTrailingZeros().scale() > 2 ||
            (input.categoryId != null && input.categoryId <= 0) ||
            (input.notes != null && input.notes.length > 4000) || input.date.year !in 1..9999
        ) invalidInput()
        input.categoryId?.let(::validateId)
        return JSONObject()
            .put("description", input.description.trim())
            // JSON decimal strings preserve cents without passing through binary floating point.
            .put("amount", input.amount.setScale(2).toPlainString())
            .put("date", input.date.toString())
            .put("category_id", input.categoryId ?: JSONObject.NULL)
            .put("notes", input.notes?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
    }

    private fun familyEndpoint(familyId: Long, resource: String): HttpUrl =
        api.endpoint("api", "families", familyId.toString(), resource)

    private fun recordEndpoint(familyId: Long, resource: String, id: Long): HttpUrl =
        familyEndpoint(familyId, resource).newBuilder().addPathSegment(id.toString()).build()

    private fun filteredUrl(url: HttpUrl, filters: ExpenseFilters): HttpUrl {
        val query = filters.query.trim()
        if ((filters.categoryId != null && filters.categoryId <= 0) || query.length > 200 ||
            (filters.from != null && filters.from.year !in 1..9999) ||
            (filters.toExclusive != null && filters.toExclusive.year !in 1..9999) ||
            (filters.from != null && filters.toExclusive != null && !filters.toExclusive.isAfter(filters.from))
        ) invalidInput()
        return url.newBuilder().apply {
            filters.categoryId?.let { addQueryParameter("category_id", it.toString()) }
            filters.from?.let { addQueryParameter("from", it.toString()) }
            filters.toExclusive?.let { addQueryParameter("to", it.toString()) }
            query.takeIf { it.isNotEmpty() }?.let { addQueryParameter("q", it) }
        }.build()
    }

    private suspend fun request(request: Request): String = api.execute(request).use { response ->
        requireSuccessful(response.code)
        api.readBoundedBody(response)
    }

    private suspend fun requestNoContent(request: Request): Unit = api.execute(request).use { response ->
        requireSuccessful(response.code)
        if (response.code != 204) invalidResponse()
    }

    private fun requireSuccessful(code: Int) {
        if (code !in 200..299) {
            throw ExpenseFailure(when (code) {
                400, 413, 422 -> ExpenseFailureReason.VALIDATION
                401 -> ExpenseFailureReason.UNAUTHENTICATED
                403 -> ExpenseFailureReason.FORBIDDEN
                404 -> ExpenseFailureReason.NOT_FOUND
                409 -> ExpenseFailureReason.CONFLICT
                else -> ExpenseFailureReason.SERVER
            })
        }
    }

    private suspend fun <T> perform(action: suspend () -> T): T = withContext(ioDispatcher) {
        try {
            action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            throw ExpenseFailure(ExpenseFailureReason.NETWORK)
        } catch (_: InvalidApiResponse) {
            invalidResponse()
        } catch (_: JSONException) {
            invalidResponse()
        } catch (_: DateTimeParseException) {
            invalidResponse()
        } catch (_: NumberFormatException) {
            invalidResponse()
        }
    }

    private fun parseExpense(json: JSONObject, familyId: Long): Expense {
        val returnedFamily = positiveId(json, "family_id")
        if (returnedFamily != familyId) invalidResponse()
        val categoryId = if (json.isNull("category_id")) null else positiveId(json, "category_id")
        return Expense(
            id = positiveId(json, "id"),
            familyId = returnedFamily,
            description = nonBlankString(json, "description"),
            amount = decimal(json, "amount", allowZero = false),
            date = parseDate(json, "date"),
            categoryId = categoryId,
            categoryName = optionalString(json, "category_name"),
            notes = optionalString(json, "notes"),
            categoryColor = optionalString(json, "category_color"),
            version = positiveId(json, "version"),
        )
    }

    private fun parseCategory(json: JSONObject, familyId: Long): ExpenseCategory {
        val returnedFamily = positiveId(json, "family_id")
        if (returnedFamily != familyId) invalidResponse()
        return ExpenseCategory(
            positiveId(json, "id"), returnedFamily, nonBlankString(json, "name"),
            optionalString(json, "color")?.takeIf { it.isNotBlank() } ?: "#6b7280",
        )
    }

    private fun parseDate(json: JSONObject, key: String): LocalDate {
        val representation = nonBlankString(json, key)
        if (!DATE.matches(representation)) invalidResponse()
        return LocalDate.parse(representation).also { if (it.year !in 1..9999) invalidResponse() }
    }

    private fun parseYears(json: JSONObject): List<Int> {
        val years = json.getJSONArray("years")
        return (0 until years.length()).map { index ->
            val raw = years.opt(index)
            val year = if (raw is Number) raw.toString().toIntOrNull() else null
            year?.takeIf { it in 1..9999 } ?: invalidResponse()
        }.distinct().sortedDescending()
    }

    private fun positiveId(json: JSONObject, key: String): Long {
        val raw = json.opt(key)
        val value = if (raw is Number) raw.toString().toLongOrNull() else null
        return value?.takeIf { it in 1..MAX_SAFE_INTEGER } ?: invalidResponse()
    }

    private fun nonNegativeInt(json: JSONObject, key: String): Int {
        val raw = json.opt(key)
        val value = if (raw is Number) raw.toString().toIntOrNull() else null
        return value?.takeIf { it >= 0 } ?: invalidResponse()
    }

    private fun nonBlankString(json: JSONObject, key: String): String =
        (json.opt(key) as? String)?.takeIf { it.isNotBlank() } ?: invalidResponse()

    private fun optionalString(json: JSONObject, key: String): String? = when (val raw = json.opt(key)) {
        null, JSONObject.NULL -> null
        is String -> raw
        else -> invalidResponse()
    }

    private fun decimal(json: JSONObject, key: String, allowZero: Boolean): BigDecimal {
        val raw = json.opt(key)
        if (raw !is String && raw !is Number) invalidResponse()
        val representation = raw.toString()
        if (representation.length > 128) invalidResponse()
        val value = representation.toBigDecimal()
        if (value.signum() < 0 || (!allowZero && value.signum() == 0) ||
            value.stripTrailingZeros().scale() > 2 || value.precision() > 32 || value.scale() !in -32..128
        ) invalidResponse()
        return value
    }

    private fun requireUniqueIds(ids: List<Long>) {
        if (ids.distinct().size != ids.size) invalidResponse()
    }

    private fun validateFamily(familyId: Long) {
        validateId(familyId)
    }

    private fun validateId(id: Long) {
        if (id !in 1..MAX_SAFE_INTEGER) invalidInput()
    }

    private fun validateColor(color: String): String {
        if (!COLOR.matches(color)) invalidInput()
        return color.lowercase(Locale.ROOT)
    }

    private fun invalidInput(): Nothing = throw ExpenseFailure(ExpenseFailureReason.VALIDATION)
    private fun invalidResponse(): Nothing = throw ExpenseFailure(ExpenseFailureReason.INVALID_RESPONSE)

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")
        val COLOR = Regex("#[a-fA-F0-9]{6}")
        val IDEMPOTENCY_KEY = Regex("[a-zA-Z0-9_-]{8,128}")
        val MAX_AMOUNT = BigDecimal("10000000000")
        const val MAX_CURSOR_LENGTH = 8192
        const val MAX_SAFE_INTEGER = 9_007_199_254_740_991L
    }
}
