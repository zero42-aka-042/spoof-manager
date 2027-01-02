package org.zero42.lsp.sm.config

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

data class SignaturePreset(
    val name: String,
    val vendor: String,
    val description: String,
    val hex: String
)

object SignatureCatalog {
    const val DEFAULT_URL = "https://zero42-aka-042.github.io/spoof-manager/signatures.json"
    private const val PREFS_NAME = "signature_catalog_cache"
    private const val KEY_JSON = "cached_json"
    private const val KEY_URL = "catalog_url"

    fun getSavedUrl(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_URL, DEFAULT_URL).orEmpty().ifBlank { DEFAULT_URL }
    }

    fun loadCached(context: Context): List<SignaturePreset> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_JSON, null)
            ?: return emptyList()
        return runCatching { parseJson(raw) }.getOrDefault(emptyList())
    }

    suspend fun fetch(
        context: Context,
        url: String = getSavedUrl(context)
    ): Result<List<SignaturePreset>> = withContext(Dispatchers.IO) {
        runCatching {
            val targetUrl = url.trim().ifBlank { DEFAULT_URL }
            val conn = (URI(targetUrl).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "spoof-manager")
            }

            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    error("HTTP $code")
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val presets = parseJson(body)
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_JSON, body)
                    .putString(KEY_URL, targetUrl)
                    .apply()
                presets
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun parseJson(raw: String): List<SignaturePreset> {
        val trimmed = raw.trim()
        val array = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            JSONObject(trimmed).optJSONArray("signatures") ?: JSONArray()
        }

        val result = ArrayList<SignaturePreset>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val hex = SpoofPrefs.normalizeHex(obj.optString("hex"))
            if (!SpoofPrefs.isValidHexSignature(hex)) continue
            result.add(
                SignaturePreset(
                    name = obj.optString("name").ifBlank { "Unnamed" },
                    vendor = obj.optString("vendor").ifBlank { "Other" },
                    description = obj.optString("description"),
                    hex = hex
                )
            )
        }
        return result
    }

    fun sha256Fingerprint(hex: String): String {
        val clean = SpoofPrefs.normalizeHex(hex)
        if (clean.isEmpty() || clean.length % 2 != 0) return ""
        return runCatching {
            val bytes = ByteArray(clean.length / 2) { idx ->
                clean.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
            MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString(":") { "%02X".format(it) }
        }.getOrDefault("")
    }
}
