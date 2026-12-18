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
    private const val USER_AGENT = "KriptoTradePro/2.8.0 Android"

    data class AssetBalance(val symbol: String, val available: String, val locked: String, val total: String)
    data class BalanceResult(val httpCode: Int, val rawJson: String, val assetCount: Int, val summary: String, val assets: List<AssetBalance>)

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
            val assets = parseAssets(response)
            val count = assets.size.takeIf { it > 0 } ?: countAssets(response)
            return BalanceResult(code, response, count, if (assets.isNotEmpty()) "${assets.size} varlık bakiyesi alındı." else if (count >= 0) "$count varlık kaydı alındı; bakiye alanları eşleştirilemedi." else "Paribu yanıtı alındı; veri biçimi ayrıca eşleştirilecek.", assets)
        } finally {
            connection.disconnect()
        }
    }


    private fun parseAssets(raw: String): List<AssetBalance> = try {
        val root = raw.trim()
        val array = when {
            root.startsWith("[") -> JSONArray(root)
            root.startsWith("{") -> {
                val obj = JSONObject(root)
                val payload = obj.opt("payload") ?: obj.opt("data") ?: obj.opt("assets")
                when (payload) {
                    is JSONArray -> payload
                    is JSONObject -> {
                        val nested = payload.opt("assets") ?: payload.opt("data") ?: payload.opt("balances")
                        if (nested is JSONArray) nested else if (nested is JSONObject) objectToArray(nested) else objectToArray(payload)
                    }
                    else -> {
                        val nested = obj.opt("assets") ?: obj.opt("data") ?: obj.opt("balances")
                        if (nested is JSONArray) nested else if (nested is JSONObject) objectToArray(nested) else JSONArray()
                    }
                }
            }
            else -> JSONArray()
        }
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val symbol = firstString(item, "currency", "asset", "symbol", "coin", "code")
            if (symbol.isBlank()) return@mapNotNull null
            val available = firstValue(item, "available", "free", "available_balance", "balance_available")
            val locked = firstValue(item, "locked", "hold", "in_order", "locked_balance")
            val total = firstValue(item, "total", "balance", "amount", "quantity")
                .ifBlank { sumNumericStrings(available, locked) }
            if (available.isBlank() && locked.isBlank() && total.isBlank()) null
            else AssetBalance(symbol.uppercase(), available.ifBlank { "—" }, locked.ifBlank { "—" }, total.ifBlank { "—" })
        }.sortedBy { it.symbol }
    } catch (_: Exception) { emptyList() }

    private fun objectToArray(obj: JSONObject): JSONArray {
        val result = JSONArray()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = obj.opt(key)
            if (value is JSONObject) {
                val copy = JSONObject(value.toString())
                if (!copy.has("currency") && !copy.has("asset") && !copy.has("symbol")) copy.put("currency", key)
                result.put(copy)
            }
        }
        return result
    }

    private fun firstString(obj: JSONObject, vararg keys: String): String {
        for (key in keys) {
            val value = obj.opt(key)
            if (value is String && value.isNotBlank()) return value
        }
        return ""
    }

    private fun firstValue(obj: JSONObject, vararg keys: String): String {
        for (key in keys) {
            val value = obj.opt(key)
            if (value != null && value != JSONObject.NULL && value !is JSONObject && value !is JSONArray) {
                val text = value.toString()
                if (text.isNotBlank() && text != "0" && text != "0.0") return text
                if (text == "0" || text == "0.0") return text
            }
        }
        return ""
    }

    private fun sumNumericStrings(a: String, b: String): String = try {
        if (a.isBlank() || b.isBlank() || a == "—" || b == "—") "" else (a.toBigDecimal() + b.toBigDecimal()).stripTrailingZeros().toPlainString()
    } catch (_: Exception) { "" }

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
