package com.vortex.lifeline.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class ApiException(val status: Int, message: String) : Exception(message)

data class LoginResult(val token: String, val mustChangePassword: Boolean)

/**
 * Minimal client for the Vortex LifeLine backend (backend/src/api-server.js).
 * Plain HttpURLConnection + org.json, so there is no extra dependency to configure.
 * Network failures surface as java.io.IOException; HTTP errors as ApiException.
 */
class Api(baseUrl: String, private val token: String? = null) {
    private val base = baseUrl.trim().trimEnd('/')

    private suspend fun call(method: String, path: String, body: JSONObject? = null): Any? = withContext(Dispatchers.IO) {
        val conn = URL(base + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            // Free hosting (Render) can take ~30 s to wake up, so be patient.
            conn.connectTimeout = 20_000
            conn.readTimeout = 40_000
            conn.setRequestProperty("Accept", "application/json")
            if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message = runCatching { JSONObject(text).optString("error") }.getOrNull().orEmpty()
                throw ApiException(code, message.ifBlank { "Request failed (HTTP $code)" })
            }
            if (text.isBlank()) null else if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    suspend fun login(boxId: String, password: String): LoginResult {
        val r = call("POST", "/api/login", JSONObject().put("box_id", boxId).put("password", password)) as JSONObject
        return LoginResult(r.getString("access_token"), r.optBoolean("must_change_password", false))
    }

    suspend fun household(boxId: String): JSONObject =
        call("GET", "/api/households/${java.net.URLEncoder.encode(boxId, "UTF-8")}") as JSONObject

    suspend fun patchHousehold(boxId: String, fields: JSONObject): JSONObject =
        call("PATCH", "/api/households/${java.net.URLEncoder.encode(boxId, "UTF-8")}", fields) as JSONObject

    suspend fun alerts(): JSONArray = call("GET", "/api/alerts") as JSONArray

    /** Public map data: no sign-in needed. */
    suspend fun places(): JSONArray = call("GET", "/api/places") as JSONArray
    suspend fun hazards(): JSONArray = call("GET", "/api/hazards") as JSONArray
}
