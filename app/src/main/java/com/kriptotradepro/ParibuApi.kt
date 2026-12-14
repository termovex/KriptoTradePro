package com.kriptotradepro

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Read-only Paribu account adapter. It intentionally contains no order/withdrawal methods. */
internal data class ParibuAsset(val asset: String, val available: Double, val locked: Double, val total: Double)
internal data class ParibuSnapshot(val assets: List<ParibuAsset>, val fetchedAt: Long)

internal class ParibuCredentialStore(context: Context) {
    private val prefs = context.getSharedPreferences("paribu_secure", Context.MODE_PRIVATE)
    private val alias = "KriptoTradeProParibuKey"

    fun save(apiKey: String, secret: String) {
        prefs.edit().putString("key", encrypt(apiKey)).putString("secret", encrypt(secret)).apply()
    }
    fun read(): Pair<String, String>? {
        val k = prefs.getString("key", null) ?: return null
        val s = prefs.getString("secret", null) ?: return null
        return decrypt(k) to decrypt(s)
    }
    fun clear() { prefs.edit().clear().apply() }

    private fun getKey(): javax.crypto.SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? javax.crypto.SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }
    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, getKey())
        val encrypted = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
        return Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }
    private fun decrypt(value: String): String {
        val raw = Base64.decode(value, Base64.NO_WRAP); val iv = raw.copyOfRange(0, 12); val data = raw.copyOfRange(12, raw.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.DECRYPT_MODE, getKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(data), StandardCharsets.UTF_8)
    }
}

internal object ParibuReadOnlyApi {
    private const val BASE = "https://api.paribu.com"

    fun fetchAssets(apiKey: String, secret: String): ParibuSnapshot {
        // Paribu private API read endpoint. No order endpoints are used in this app build.
        val path = "/user/assets"
        val timestamp = System.currentTimeMillis().toString()
        val payload = timestamp
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        val signature = Base64.encodeToString(mac.doFinal(payload.toByteArray(StandardCharsets.UTF_8)), Base64.NO_WRAP)
        val connection = (URL(BASE + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"; connectTimeout = 15000; readTimeout = 15000
            setRequestProperty("Authorization", apiKey)
            setRequestProperty("X-Signature", signature)
            setRequestProperty("X-Timestamp", timestamp)
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Paribu API HTTP $code: ${body.take(180)}")
            return ParibuSnapshot(parseAssets(body), System.currentTimeMillis())
        } finally { connection.disconnect() }
    }

    private fun parseAssets(body: String): List<ParibuAsset> {
        val root = JSONObject(body)
        val data = root.opt("data") ?: root.opt("result") ?: root
        val array = when (data) {
            is JSONArray -> data
            is JSONObject -> data.optJSONArray("assets") ?: data.optJSONArray("balances") ?: data.optJSONArray("data")
                ?: JSONArray().also { a -> data.keys().forEach { key -> data.optJSONObject(key)?.let { it.put("asset", key); a.put(it) } } }
            else -> JSONArray()
        }
        val result = mutableListOf<ParibuAsset>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val symbol = (o.optString("asset").ifBlank { o.optString("currency") }.ifBlank { o.optString("symbol") }).uppercase()
            if (symbol.isBlank()) continue
            val available = number(o, "available", "free", "balance", "availableBalance")
            val locked = number(o, "locked", "freeze", "hold", "lockedBalance")
            val total = number(o, "total", "totalBalance").takeIf { it > 0.0 } ?: available + locked
            if (total > 0.0) result += ParibuAsset(symbol, available, locked, total)
        }
        return result.sortedByDescending { it.total }
    }
    private fun number(o: JSONObject, vararg names: String): Double {
        for (name in names) {
            val value = o.opt(name)
            val parsed = when (value) { is Number -> value.toDouble(); is String -> value.toDoubleOrNull() ?: 0.0; else -> 0.0 }
            if (parsed != 0.0) return parsed
        }
        return 0.0
    }
}


/**
 * Read-only public market quotes. TRY pairs are preferred; assets without a TRY
 * pair are estimated from their USDT pair multiplied by USDT/TRY.
 */
internal data class ParibuPrice(val priceTry: Double?, val valueTry: Double?)

internal object ParibuMarketPrices {
    fun fetchTryValues(assets: List<ParibuAsset>): Map<String, ParibuPrice> {
        val url = URL("https://data-api.binance.vision/api/v3/ticker/price")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"; connectTimeout = 15000; readTimeout = 20000
            setRequestProperty("Accept", "application/json")
        }
        val body = try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Piyasa fiyatı HTTP $code")
            response
        } finally { connection.disconnect() }

        val tickers = JSONObject()
        val array = JSONArray(body)
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val symbol = item.optString("symbol")
            val price = item.optString("price").toDoubleOrNull()
            if (symbol.isNotBlank() && price != null && price > 0.0) tickers.put(symbol, price)
        }
        val usdtTry = tickers.optDouble("USDTTRY", 0.0)
        val result = linkedMapOf<String, ParibuPrice>()
        for (asset in assets) {
            val symbol = asset.asset.uppercase()
            val price = when {
                symbol == "TRY" || symbol == "TRYC" -> 1.0
                symbol == "USDT" -> usdtTry.takeIf { it > 0.0 }
                else -> {
                    val direct = tickers.optDouble("${symbol}TRY", 0.0)
                    if (direct > 0.0) direct
                    else {
                        val againstUsdt = tickers.optDouble("${symbol}USDT", 0.0)
                        if (againstUsdt > 0.0 && usdtTry > 0.0) againstUsdt * usdtTry else null
                    }
                }
            }
            result[symbol] = ParibuPrice(price, price?.let { it * asset.total })
        }
        return result
    }
}
