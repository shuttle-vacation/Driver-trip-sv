package com.shuttlevacation.drivertrip

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object DriverApi {
    private val base = BuildConfig.API_BASE_URL.trimEnd('/')
    data class Result(val code: Int, val body: String) {
        fun json(): JSONObject = if (body.isBlank()) JSONObject() else JSONObject(body)
        fun array(): JSONArray = JSONArray(body)
    }
    fun request(path: String, method: String = "GET", token: String? = null, payload: JSONObject? = null): Result {
        val connection = (URL(base + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("Accept", "application/json")
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
            if (payload != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (payload != null) connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..399) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return Result(code, body)
        } finally { connection.disconnect() }
    }
    fun requireOk(result: Result): JSONObject {
        val json = runCatching { result.json() }.getOrDefault(JSONObject())
        if (result.code !in 200..299) throw IllegalStateException(json.optString("detail").ifBlank { "Error de conexión (" + result.code + ")" })
        return json
    }
}
