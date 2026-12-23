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

/** A definite HTTP rejection: unlike a timeout, the exchange explicitly rejected the request. */
internal class ParibuOrderRejectedException(message: String) : IllegalStateException(message)
internal class ParibuOrderNotSubmittedException(message: String) : IllegalStateException(message)

/** Paribu spot API client. Private order actions require an explicit in-app confirmation. */
internal object ParibuApi {
    private const val BASE_URL = "https://api.paribu.com"
    private const val USER_AGENT = "KriptoTradePro/3.0.0 Android"

    data class AssetBalance(val symbol: String, val available: String, val locked: String, val total: String, val averageBuyPrice: String = "")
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


    data class MarketTicker(val symbol: String, val last: Double, val changePercent: Double?)
    data class OrderResult(val httpCode: Int, val orderId: String, val message: String)

    /** Sends a single LIMIT order. No automatic retry is performed to avoid duplicate orders. */
    fun placeLimitOrder(apiKey: String, secret: String, market: String, side: String, price: Double, amount: Double): OrderResult {
        require(apiKey.isNotBlank() && secret.isNotBlank()) { "Paribu API bilgileri kayıtlı değil." }
        require(market.matches(Regex("[a-zA-Z0-9_]+"))) { "Geçersiz Paribu market kodu." }
        require(side.equals("buy", true) || side.equals("sell", true)) { "İşlem yönü geçersiz." }
        require(price.isFinite() && price > 0.0 && amount.isFinite() && amount > 0.0) { "Fiyat ve miktar sıfırdan büyük olmalı." }
        val body = JSONObject().put("market", market.lowercase()).put("trade", side.lowercase())
            .put("type", "limit").put("price", java.math.BigDecimal.valueOf(price).stripTrailingZeros().toPlainString())
            .put("amount", java.math.BigDecimal.valueOf(amount).stripTrailingZeros().toPlainString()).toString()
        val timestamp = System.currentTimeMillis().toString()
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val signaturePayload = timestamp + body
        val signature = Base64.getEncoder().encodeToString(mac.doFinal(signaturePayload.toByteArray(Charsets.UTF_8)))
        val connection = (URL("$BASE_URL/order").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 12_000; readTimeout = 15_000
            setRequestProperty("Authorization", apiKey); setRequestProperty("X-Signature", signature)
            setRequestProperty("X-Timestamp", timestamp); setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json"); setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.use { input -> BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() } }.orEmpty()
            if (code !in 200..299) throw ParibuOrderRejectedException("Paribu emir reddi HTTP $code: ${response.take(450).ifBlank { "API isteği reddedildi." }}")
            val json = runCatching { JSONObject(response) }.getOrNull()
            val id = json?.optString("id")?.takeIf { !it.isNullOrBlank() && it != "null" }
                ?: json?.optJSONObject("data")?.optString("id")?.takeIf { !it.isNullOrBlank() && it != "null" }.orEmpty()
            return OrderResult(code, id, if (id.isNotBlank()) "Emir Paribu'ya iletildi. Emir no: $id" else "Paribu isteği kabul etti. Yanıt: ${response.take(180)}")
        } finally { connection.disconnect() }
    }

    /** Paribu'nun herkese açık piyasa verisi; hesap/API anahtarı gerektirmez. */
    fun getMarketTickers(): List<MarketTicker> {
        val connection = (URL("$BASE_URL/market/ticker").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.use { input -> BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() } }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Paribu piyasa verisi HTTP $code")
            return parseMarketTickers(response)
        } finally { connection.disconnect() }
    }

    private fun parseMarketTickers(raw: String): List<MarketTicker> = try {
        val root = raw.trim()
        val source: Any = if (root.startsWith("[")) JSONArray(root) else JSONObject(root)
        val payload: Any = if (source is JSONObject) {
            source.opt("data") ?: source.opt("payload") ?: source.opt("tickers") ?: source
        } else source
        val rows = mutableListOf<Pair<String?, JSONObject>>()
        when (payload) {
            is JSONArray -> for (i in 0 until payload.length()) payload.optJSONObject(i)?.let { rows.add(null to it) }
            is JSONObject -> {
                val keys = payload.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    payload.optJSONObject(key)?.let { rows.add(key to it) }
                }
            }
        }
        fun scalar(o: JSONObject, vararg names: String): String? {
            for (name in names) {
                val v = o.opt(name)
                if (v != null && v != JSONObject.NULL && v !is JSONObject && v !is JSONArray) return v.toString()
            }
            return null
        }
        rows.mapNotNull { (mapKey, o) ->
            val market = scalar(o, "market", "symbol", "pair", "name") ?: mapKey ?: return@mapNotNull null
            val last = scalar(o, "last", "last_price", "price", "close", "lastPrice")?.replace(",", "")?.toDoubleOrNull() ?: return@mapNotNull null
            val pct = scalar(o, "percentage", "percent_change", "change_percent", "change_percentage", "price_change_percent", "change24h", "change_24h_percent", "daily_change_percent")
                ?.replace("%", "")?.replace(",", ".")?.toDoubleOrNull()
            MarketTicker(market.uppercase(), last, pct)
        }
    } catch (_: Exception) { emptyList() }

    data class ActivityRow(
        val id: String, val market: String, val side: String, val amount: String,
        val price: String, val total: String, val status: String, val time: String
    )
    data class ActivityResult(val httpCode: Int, val rows: List<ActivityRow>, val rawCount: Int)

    /** Cancels one still-open order on Paribu. A successful HTTP response is required. */
    fun cancelOrder(apiKey: String, secret: String, orderId: String): OrderResult {
        require(apiKey.isNotBlank() && secret.isNotBlank()) { "Paribu API bilgileri kayıtlı değil." }
        require(orderId.isNotBlank() && orderId != "—" && orderId != "null") { "İptal için geçerli emir numarası bulunamadı." }
        val path = "/order/${java.net.URLEncoder.encode(orderId, "UTF-8")}" 
        val timestamp = System.currentTimeMillis().toString()
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val signature = Base64.getEncoder().encodeToString(mac.doFinal(timestamp.toByteArray(Charsets.UTF_8)))
        val connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "DELETE"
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
            if (code !in 200..299) throw ParibuOrderRejectedException("Paribu emir iptali reddedildi HTTP $code: ${response.take(450).ifBlank { "İstek reddedildi." }}")
            return OrderResult(code, orderId, "Paribu iptal isteğini kabul etti; emir durumu yeniden doğrulanmalı.")
        } finally { connection.disconnect() }
    }

    fun getOpenOrders(apiKey: String, secret: String): ActivityResult =
        getActivity("/open-orders", apiKey, secret)

    fun getTradeHistory(apiKey: String, secret: String): ActivityResult =
        getActivity("/trades/history", apiKey, secret)

    private fun getActivity(path: String, apiKey: String, secret: String): ActivityResult {
        require(apiKey.isNotBlank() && secret.isNotBlank()) { "Önce Ayarlar > Paribu bağlantısı bölümünden API bilgilerini kaydet." }
        val timestamp = System.currentTimeMillis().toString()
        val payload = timestamp
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val signature = Base64.getEncoder().encodeToString(mac.doFinal(payload.toByteArray(Charsets.UTF_8)))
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
            if (code !in 200..299) throw IllegalStateException("Paribu HTTP $code: ${response.take(350).ifBlank { "İstek reddedildi." }}")
            val rows = parseActivityRows(response)
            return ActivityResult(code, rows, rows.size)
        } finally { connection.disconnect() }
    }

    private fun parseActivityRows(raw: String): List<ActivityRow> = try {
        fun asArray(value: Any?): JSONArray? = when (value) {
            is JSONArray -> value
            is JSONObject -> {
                val nested = value.opt("orders") ?: value.opt("trades") ?: value.opt("data") ?: value.opt("items") ?: value.opt("results") ?: value.opt("history") ?: value.opt("transactions") ?: value.opt("records") ?: value.opt("rows") ?: value.opt("list")
                when (nested) { is JSONArray -> nested; is JSONObject -> JSONArray().also { arr ->
                    val keys = nested.keys(); while (keys.hasNext()) { val k = keys.next(); (nested.opt(k) as? JSONObject)?.let { obj ->
                        if (!obj.has("market")) obj.put("market", k); arr.put(obj)
                    } }
                }; else -> null }
            }
            else -> null
        }
        val rootArray = if (raw.trim().startsWith("[")) JSONArray(raw) else null
        val root = if (rootArray == null) JSONObject(raw) else JSONObject()
        val payload = root.opt("payload") ?: root.opt("data") ?: root.opt("orders") ?: root.opt("trades") ?: root.opt("history") ?: root.opt("transactions") ?: root.opt("records") ?: root.opt("rows")
        val arr = rootArray ?: asArray(payload) ?: asArray(root.opt("orders")) ?: asArray(root.opt("trades")) ?: asArray(root.opt("history")) ?: asArray(root.opt("transactions")) ?: asArray(root.opt("records")) ?: asArray(root.opt("rows")) ?: JSONArray()
        fun value(o: JSONObject, vararg keys: String): String {
            for (k in keys) { val v=o.opt(k); if (v != null && v != JSONObject.NULL && v !is JSONObject && v !is JSONArray) return v.toString() }
            return "—"
        }
        (0 until arr.length()).mapNotNull { i ->
            val o=arr.optJSONObject(i) ?: return@mapNotNull null
            ActivityRow(
                value(o,"id","order_id","uid"), value(o,"market","symbol","pair").uppercase(),
                value(o,"side","trade","direction","type").uppercase(),
                value(o,"amount","quantity","filled_amount","executed_amount","executed_quantity","deal_amount","base_amount"),
                value(o,"price","average_price","avg_price","executed_price","deal_price","unit_price"),
                value(o,"total","cost","quote_amount","filled_total","executed_total","deal_total","funds"),
                value(o,"status","state").uppercase(),
                value(o,"created_at","createdAt","timestamp","date","time")
            )
        }
    } catch (_: Exception) { emptyList() }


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
            else {
                val averageBuyPrice = firstValue(item, "average_buy_price", "avg_buy_price", "average_price", "avg_price", "average_cost", "cost_price", "buy_price", "purchase_price")
                AssetBalance(symbol.uppercase(), available.ifBlank { "—" }, locked.ifBlank { "—" }, total.ifBlank { "—" }, averageBuyPrice)
            }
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
