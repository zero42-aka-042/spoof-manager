package org.zero42.lsp.sm.xposed

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.Build
import android.os.Bundle
import android.util.Log
import org.zero42.lsp.sm.config.AppSpoofRule
import org.zero42.lsp.sm.config.SpoofMode

object SignatureSpoofer {
    private const val TAG = "SpoofManager"
    private const val FAKE_SIG_METADATA = "fake-signature"

    @Suppress("DEPRECATION")
    fun applyIfNeeded(
        packageInfo: PackageInfo,
        flags: Long,
        rule: AppSpoofRule,
        fallbackMetaData: Bundle? = null
    ) {
        if (rule.mode == SpoofMode.DISABLED) return

        val wantLegacySigs = (flags and PackageManager.GET_SIGNATURES.toLong()) != 0L
        val wantSigningInfo = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            (flags and PackageManager.GET_SIGNING_CERTIFICATES.toLong()) != 0L

        if (!wantLegacySigs && !wantSigningInfo &&
            packageInfo.signatures == null && packageInfo.signingInfo == null
        ) {
            return
        }

        val fakeHex = when (rule.mode) {
            SpoofMode.MANIFEST -> {
                packageInfo.applicationInfo?.metaData?.getString(FAKE_SIG_METADATA)
                    ?: fallbackMetaData?.getString(FAKE_SIG_METADATA)
            }
            SpoofMode.CUSTOM -> rule.customSignatureHex
            SpoofMode.DISABLED -> null
        }?.trim().orEmpty()

        if (fakeHex.isEmpty()) return

        val fakeSignature = runCatching { Signature(fakeHex) }.getOrElse { e ->
            Log.w(TAG, "Invalid fake signature for ${packageInfo.packageName}", e)
            return
        }
        val fakeArray = arrayOf(fakeSignature)

        if (wantLegacySigs || packageInfo.signatures != null) {
            packageInfo.signatures = fakeArray
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            (wantSigningInfo || packageInfo.signingInfo != null)
        ) {
            buildFakeSigningInfo(fakeArray)?.let { packageInfo.signingInfo = it }
        }
    }

    private fun buildFakeSigningInfo(signatures: Array<Signature>): SigningInfo? {
        return runCatching {
            val signingDetailsClass = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Class.forName("android.content.pm.SigningDetails")
            } else {
                Class.forName("android.content.pm.PackageParser\$SigningDetails")
            }

            // SignatureSchemeVersion.SIGNING_BLOCK_V3 == 3
            val ctor = signingDetailsClass.getDeclaredConstructor(
                Array<Signature>::class.java,
                Int::class.javaPrimitiveType
            ).apply { isAccessible = true }

            val signingDetails = ctor.newInstance(signatures, 3)

            val signingInfoCtor = SigningInfo::class.java.getDeclaredConstructor(signingDetailsClass)
                .apply { isAccessible = true }

            signingInfoCtor.newInstance(signingDetails)
        }.onFailure { e ->
            Log.e(TAG, "Failed to construct fake SigningInfo", e)
        }.getOrNull()
    }
}
