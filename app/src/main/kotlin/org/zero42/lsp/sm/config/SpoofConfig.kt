package org.zero42.lsp.sm.config

import android.content.SharedPreferences

enum class SpoofMode {
    DISABLED,
    MANIFEST,
    CUSTOM;

    companion object {
        fun fromString(value: String?): SpoofMode =
            entries.firstOrNull { it.name == value } ?: DISABLED
    }
}

data class AppSpoofRule(
    val mode: SpoofMode = SpoofMode.DISABLED,
    val customSignatureHex: String = ""
)

object SpoofPrefs {
    const val GROUP_NAME = "spoof_config"
    const val KEY_GLOBAL_ENABLED = "global_enabled"
    const val KEY_DEFAULT_MANIFEST = "default_allow_manifest"
    private const val PREFIX_MODE = "mode:"
    private const val PREFIX_SIG = "sig:"

    fun modeKey(packageName: String) = "$PREFIX_MODE$packageName"
    fun sigKey(packageName: String) = "$PREFIX_SIG$packageName"

    fun isGlobalEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_GLOBAL_ENABLED, true)

    fun isDefaultManifestEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_DEFAULT_MANIFEST, false)

    fun readRule(prefs: SharedPreferences, packageName: String): AppSpoofRule {
        val rawMode = prefs.getString(modeKey(packageName), null)
        val mode = if (rawMode != null) {
            SpoofMode.fromString(rawMode)
        } else if (isDefaultManifestEnabled(prefs)) {
            SpoofMode.MANIFEST
        } else {
            SpoofMode.DISABLED
        }
        val sig = prefs.getString(sigKey(packageName), "").orEmpty().trim()
        return AppSpoofRule(mode, sig)
    }

    fun writeRule(prefs: SharedPreferences, packageName: String, rule: AppSpoofRule) {
        prefs.edit().apply {
            if (rule.mode == SpoofMode.DISABLED && !isDefaultManifestEnabled(prefs)) {
                remove(modeKey(packageName))
                remove(sigKey(packageName))
            } else {
                putString(modeKey(packageName), rule.mode.name)
                if (rule.mode == SpoofMode.CUSTOM) {
                    putString(sigKey(packageName), normalizeHex(rule.customSignatureHex))
                } else {
                    remove(sigKey(packageName))
                }
            }
            apply()
        }
    }

    fun normalizeHex(input: String): String =
        input.replace(Regex("[^0-9a-fA-F]"), "").lowercase()

    fun isValidHexSignature(input: String): Boolean {
        val clean = normalizeHex(input)
        return clean.length >= 64 && clean.length % 2 == 0
    }
}
