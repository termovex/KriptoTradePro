package com.kriptotradepro

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Minimal authenticated Paribu client. This stage intentionally exposes read-only test calls only. */
internal object ParibuApi {
    private const val BASE_URL = "https://api.paribu.com"
    private const val USER_AGENT = "KriptoTradePro/2.7.0 Android"

    data class BalanceResult(val httpCode: Int, val rawJson: String, val assetCount: Int, val summary: String)

    fun testConnection(apiKey: String, secret: String): BalanceResult {
        require(apiKey.isNotBlank() && secret.isNotBlank()) { "API Key ve Secret boş olamaz." }
        val path = "/user/assets"
        val timestamp = System.currentTimeMillis().toString()
        val query = ""
        val body = ""
        val signaturePayload = timestamp + query + body
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val signature = Base64.getEncoder().encodeToString(mac.doFinal(signaturePayload.toByteArray(Charsets.UTF_8)))

        val connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 15_000
            setRequestProperty("Authorization", apiKey)
            setRequestProperty("X-Signature", signature)
            setRequestProperty("X-Timestamp", timestamp)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.use { input -> BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() } }.orEmpty()
            if (code !in 200..299) {
                val detail = response.take(500)
                throw IllegalStateException("Paribu HTTP $code: ${detail.ifBlank { "API isteği reddedildi." }}")
            }
            val count = countAssets(response)
            return BalanceResult(code, response, count, if (count >= 0) "$count varlık kaydı alındı." else "Paribu yanıtı alındı; veri biçimi ayrıca eşleştirilecek.")
        } finally {
            connection.disconnect()
        }
    }

    private fun countAssets(raw: String): Int = try {
        val trimmed = raw.trim()
        when {
            trimmed.startsWith("[") -> JSONArray(trimmed).length()
            trimmed.startsWith("{") -> {
                val root = JSONObject(trimmed)
                val payload = root.opt("payload")
                when (payload) {
                    is JSONArray -> payload.length()
                    is JSONObject -> {
                        val assets = payload.opt("assets") ?: payload.opt("data")
                        if (assets is JSONArray) assets.length() else -1
                    }
                    else -> {
                        val assets = root.opt("assets") ?: root.opt("data")
                        if (assets is JSONArray) assets.length() else -1
                    }
                }
            }
            else -> -1
        }
    } catch (_: Exception) { -1 }
}
