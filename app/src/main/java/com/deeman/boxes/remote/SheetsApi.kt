package com.deeman.boxes.remote

import android.net.Uri
import com.deeman.boxes.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class SheetsApiException(val statusCode: Int, override val message: String) : Exception(message) {
    val retryable: Boolean get() = statusCode >= 500 || statusCode == 429
}

class SheetsNetworkException(override val message: String, cause: Throwable? = null) : Exception(message, cause)

class TokenUnavailableException : Exception("Нет действующего токена доступа Google")

data class TabMeta(val title: String, val sheetId: Int, val rowCount: Int)

data class SpreadsheetMeta(
    val spreadsheetId: String,
    val title: String,
    val tabs: List<TabMeta>,
    val protectionDescriptions: Set<String>,
) {
    fun tab(title: String): TabMeta? = tabs.firstOrNull { it.title == title }
    val titles: Set<String> get() = tabs.map { it.title }.toSet()
}

data class ValueUpdate(val range: String, val values: List<List<String>>)

/**
 * Minimal, dependency-light Google Sheets v4 client (REST + OkHttp).
 * Only the calls the app needs are implemented; no Google API client libraries, no background
 * service accounts, no bundled secrets.
 */
class SheetsApi(
    private val http: OkHttpClient,
    private val json: Json,
    private val tokenProvider: () -> String?,
) {
    private val baseUrl = "https://sheets.googleapis.com/v4/spreadsheets"
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun getMeta(spreadsheetId: String): SpreadsheetMeta {
        val url = url("$spreadsheetId", mapOf(
            "fields" to "properties.title,sheets.properties,sheets.protectedRanges.description",
            "includeGridData" to "false",
        ))
        val body = execute(Request.Builder().url(url).get().build(), requireAuth = true).jsonObject
        val title = body["properties"]?.jsonObject?.get("title")?.jsonPrimitive?.content ?: ""
        val tabs = mutableListOf<TabMeta>()
        val protections = mutableSetOf<String>()
        body["sheets"]?.jsonArray?.forEach { sheetElement ->
            val sheet = sheetElement.jsonObject
            val props = sheet["properties"]?.jsonObject ?: return@forEach
            val tabTitle = props["title"]?.jsonPrimitive?.content ?: return@forEach
            val sheetId = props["sheetId"]?.jsonPrimitive?.intOrZero() ?: 0
            val rowCount = props["gridProperties"]?.jsonObject?.get("rowCount")?.jsonPrimitive?.intOrZero() ?: 1000
            tabs += TabMeta(tabTitle, sheetId, rowCount)
            sheet["protectedRanges"]?.jsonArray?.forEach { range ->
                range.jsonObject["description"]?.jsonPrimitive?.contentOrNullSafe()?.let { protections += it }
            }
        }
        return SpreadsheetMeta(spreadsheetId, title, tabs, protections)
    }

    /** Returns raw rows of the requested range; empty list when the range has no values. */
    suspend fun getValues(spreadsheetId: String, range: String): List<List<String?>> {
        val url = url("$spreadsheetId/values/${Uri.encode(range)}", mapOf(
            "valueRenderOption" to "UNFORMATTED_VALUE",
            "dateTimeRenderOption" to "SERIAL_NUMBER",
            "majorDimension" to "ROWS",
        ))
        val body = execute(Request.Builder().url(url).get().build(), requireAuth = true)
        if (body is JsonNull) return emptyList()
        val rows = body.jsonObject["values"]?.jsonArray ?: return emptyList()
        return rows.map { row ->
            row.jsonArray.map { cell -> cellToString(cell) }
        }
    }

    suspend fun batchUpdateValues(spreadsheetId: String, updates: List<ValueUpdate>) {
        if (updates.isEmpty()) return
        val payload = buildJsonObject {
            put("valueInputOption", "RAW")
            put("data", buildJsonArray {
                updates.forEach { update ->
                    addJsonObject {
                        put("range", update.range)
                        put("majorDimension", "ROWS")
                        put("values", rowsToJson(update.values))
                    }
                }
            })
        }
        val url = url("$spreadsheetId/values:batchUpdate")
        execute(
            Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMediaType)).build(),
            requireAuth = true,
        )
    }

    suspend fun appendValues(spreadsheetId: String, range: String, rows: List<List<String>>) {
        if (rows.isEmpty()) return
        val payload = buildJsonObject {
            put("valueInputOption", "RAW")
            put("majorDimension", "ROWS")
            put("values", rowsToJson(rows))
        }
        val url = url(
            "$spreadsheetId/values/${Uri.encode(range)}:append",
            mapOf("valueInputOption" to "RAW", "insertDataOption" to "INSERT_ROWS"),
        )
        execute(
            Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMediaType)).build(),
            requireAuth = true,
        )
    }

    suspend fun batchUpdate(spreadsheetId: String, requests: JsonArray) {
        if (requests.isEmpty()) return
        val payload = buildJsonObject { put("requests", requests) }
        val url = url("$spreadsheetId:batchUpdate")
        execute(
            Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMediaType)).build(),
            requireAuth = true,
        )
    }

    // ---------------------------------------------------------------- internals

    private fun url(path: String, query: Map<String, String> = emptyMap()): HttpUrl {
        val builder = "$baseUrl/$path".toHttpUrl().newBuilder()
        query.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build()
    }

    private fun rowsToJson(rows: List<List<String>>): JsonArray = buildJsonArray {
        rows.forEach { row ->
            add(buildJsonArray { row.forEach { cell -> add(JsonPrimitive(cell)) } })
        }
    }

    private fun cellToString(cell: JsonElement): String? = when (cell) {
        is JsonNull -> null
        is JsonPrimitive -> when {
            // Text cells must stay untouched: "007" is a code, not the number 7.
            cell.isString -> cell.content
            cell.booleanOrNull != null -> if (cell.booleanOrNull == true) "TRUE" else "FALSE"
            cell.doubleOrNull != null -> {
                val value = cell.doubleOrNull!!
                if (value == kotlin.math.floor(value) && kotlin.math.abs(value) < 1e15) {
                    value.toLong().toString()
                } else {
                    cell.content
                }
            }
            else -> cell.content
        }
        else -> cell.toString()
    }

    private suspend fun execute(request: Request, requireAuth: Boolean): JsonElement = withContext(Dispatchers.IO) {
        val token = if (requireAuth) tokenProvider() else null
        if (requireAuth && token.isNullOrBlank()) throw TokenUnavailableException()

        val builder = request.newBuilder()
            .header("Accept", "application/json")
            .header("X-Android-Package", BuildConfig.APPLICATION_ID)
        if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer $token")

        val response = try {
            http.newCall(builder.build()).execute()
        } catch (io: IOException) {
            throw SheetsNetworkException("Нет связи с Google Таблицами: ${io.message}", io)
        }

        response.use { result ->
            val body = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val message = runCatching {
                    json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")
                        ?.jsonPrimitive?.content
                }.getOrNull() ?: "HTTP ${result.code}"
                throw SheetsApiException(result.code, message)
            }
            if (body.isBlank()) JsonNull else runCatching { json.parseToJsonElement(body) }.getOrDefault(JsonNull)
        }
    }

    companion object {
        fun httpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .writeTimeout(40, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}

private fun JsonPrimitive.intOrZero(): Int = (doubleOrNull ?: content.toDoubleOrNull())?.toInt() ?: 0

private fun JsonPrimitive.contentOrNullSafe(): String? =
    if (this is JsonNull) null else content.takeIf { it.isNotBlank() }
