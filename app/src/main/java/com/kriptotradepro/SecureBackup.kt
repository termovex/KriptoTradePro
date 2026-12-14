package com.kriptotradepro

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Password-protected portable backup. API credentials are decrypted only in memory and
 * are written only inside the AES-GCM encrypted backup payload. */
internal object SecureBackup {
    private const val FORMAT = "KTP_BACKUP_1"
    private const val ITERATIONS = 310_000

    fun write(context: Context, password: CharArray, output: OutputStream) {
        require(password.size >= 10) { "Yedekleme şifresi en az 10 karakter olmalı." }
        val payload = JSONObject()
        payload.put("format", FORMAT)
        payload.put("createdAt", System.currentTimeMillis())
        payload.put("paper", encodePreferences(context.getSharedPreferences("paper", Context.MODE_PRIVATE)))
        payload.put("app_settings", encodePreferences(context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)))
        val credentials = ParibuCredentialStore(context).read()
        payload.put("paribuApiKey", credentials?.first ?: JSONObject.NULL)
        payload.put("paribuSecret", credentials?.second ?: JSONObject.NULL)

        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val key = deriveKey(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD(FORMAT.toByteArray(Charsets.UTF_8))
        val encrypted = cipher.doFinal(payload.toString().toByteArray(Charsets.UTF_8))
        val envelope = JSONObject().apply {
            put("format", FORMAT)
            put("iterations", ITERATIONS)
            put("salt", android.util.Base64.encodeToString(salt, android.util.Base64.NO_WRAP))
            put("iv", android.util.Base64.encodeToString(iv, android.util.Base64.NO_WRAP))
            put("data", android.util.Base64.encodeToString(encrypted, android.util.Base64.NO_WRAP))
        }
        output.write(envelope.toString().toByteArray(Charsets.UTF_8))
        output.flush()
    }

    fun restore(context: Context, password: CharArray, input: InputStream) {
        val envelopeText = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val envelope = JSONObject(envelopeText)
        require(envelope.optString("format") == FORMAT) { "Yedek dosyası tanınmadı veya sürümü desteklenmiyor." }
        val iterations = envelope.optInt("iterations", ITERATIONS)
        require(iterations in 100_000..1_000_000) { "Yedek dosyasındaki şifreleme ayarı geçersiz." }
        val salt = android.util.Base64.decode(envelope.getString("salt"), android.util.Base64.NO_WRAP)
        val iv = android.util.Base64.decode(envelope.getString("iv"), android.util.Base64.NO_WRAP)
        val encrypted = android.util.Base64.decode(envelope.getString("data"), android.util.Base64.NO_WRAP)
        val key = deriveKey(password, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD(FORMAT.toByteArray(Charsets.UTF_8))
        val payload = JSONObject(String(cipher.doFinal(encrypted), Charsets.UTF_8))
        require(payload.optString("format") == FORMAT) { "Yedek içeriği geçersiz." }

        restorePreferences(context.getSharedPreferences("paper", Context.MODE_PRIVATE), payload.optJSONObject("paper"))
        restorePreferences(context.getSharedPreferences("app_settings", Context.MODE_PRIVATE), payload.optJSONObject("app_settings"))
        val apiKey = payload.optString("paribuApiKey", "")
        val secret = payload.optString("paribuSecret", "")
        if (apiKey.isNotBlank() && secret.isNotBlank()) ParibuCredentialStore(context).save(apiKey, secret)
        else ParibuCredentialStore(context).clear()
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int = ITERATIONS): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES")
        } finally { spec.clearPassword() }
    }

    private fun encodePreferences(prefs: SharedPreferences): JSONObject {
        val result = JSONObject()
        prefs.all.forEach { (name, value) ->
            val item = JSONObject()
            when (value) {
                is String -> { item.put("type", "string"); item.put("value", value) }
                is Boolean -> { item.put("type", "boolean"); item.put("value", value) }
                is Int -> { item.put("type", "int"); item.put("value", value) }
                is Long -> { item.put("type", "long"); item.put("value", value) }
                is Float -> { item.put("type", "float"); item.put("value", value.toDouble()) }
                is Set<*> -> { item.put("type", "strings"); item.put("value", JSONArray(value.filterIsInstance<String>())) }
            }
            result.put(name, item)
        }
        return result
    }

    private fun restorePreferences(prefs: SharedPreferences, values: JSONObject?) {
        if (values == null) return
        val editor = prefs.edit().clear()
        val keys = values.keys()
        while (keys.hasNext()) {
            val name = keys.next()
            val item = values.optJSONObject(name) ?: continue
            when (item.optString("type")) {
                "string" -> editor.putString(name, item.optString("value"))
                "boolean" -> editor.putBoolean(name, item.optBoolean("value"))
                "int" -> editor.putInt(name, item.optInt("value"))
                "long" -> editor.putLong(name, item.optLong("value"))
                "float" -> editor.putFloat(name, item.optDouble("value").toFloat())
                "strings" -> {
                    val array = item.optJSONArray("value") ?: JSONArray()
                    val set = (0 until array.length()).map { array.optString(it) }.toSet()
                    editor.putStringSet(name, set)
                }
            }
        }
        check(editor.commit()) { "Uygulama ayarları geri yüklenemedi." }
    }
}
