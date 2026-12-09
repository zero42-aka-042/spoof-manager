package org.zero42.lsp.sm.xposed

import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.os.Build
import android.os.Bundle
import android.util.Log
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import org.zero42.lsp.sm.config.AppSpoofRule
import org.zero42.lsp.sm.config.SpoofMode
import org.zero42.lsp.sm.config.SpoofPrefs
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

class SpoofModule : XposedModule() {

    companion object {
        private const val TAG = "SpoofManager"
    }

    @Volatile
    private var globalEnabled: Boolean = true

    @Volatile
    private var defaultAllowManifest: Boolean = false

    private val ruleCache = ConcurrentHashMap<String, AppSpoofRule>()
    private var remotePrefs: SharedPreferences? = null

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, _ ->
        reloadCache(prefs)
    }

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        log(Log.INFO, TAG, "Loaded in process=${param.processName}, isSystemServer=${param.isSystemServer}")
    }

    override fun onSystemServerStarting(param: XposedModuleInterface.SystemServerStartingParam) {
        initRemotePrefs()
        hookPackageManager(param.classLoader)
    }

    private fun initRemotePrefs() {
        runCatching {
            val prefs = getRemotePreferences(SpoofPrefs.GROUP_NAME)
            remotePrefs = prefs
            reloadCache(prefs)
            prefs.registerOnSharedPreferenceChangeListener(prefListener)
        }.onFailure { e ->
            log(Log.ERROR, TAG, "Failed to initialize remote preferences", e)
        }
    }

    private fun reloadCache(prefs: SharedPreferences) {
        globalEnabled = SpoofPrefs.isGlobalEnabled(prefs)
        defaultAllowManifest = SpoofPrefs.isDefaultManifestEnabled(prefs)

        val all = prefs.all
        val fresh = HashMap<String, AppSpoofRule>()

        for ((key, value) in all) {
            if (key.startsWith("mode:") && value is String) {
                val pkg = key.removePrefix("mode:")
                val mode = SpoofMode.fromString(value)
                val sig = (all["sig:$pkg"] as? String).orEmpty()
                fresh[pkg] = AppSpoofRule(mode, sig)
            }
        }

        ruleCache.clear()
        ruleCache.putAll(fresh)
        log(Log.INFO, TAG, "Config reloaded: global=$globalEnabled, defaultManifest=$defaultAllowManifest, rules=${fresh.size}")
    }

    private fun resolveRule(packageName: String): AppSpoofRule {
        if (!globalEnabled) return AppSpoofRule(SpoofMode.DISABLED)
        ruleCache[packageName]?.let { return it }
        return if (defaultAllowManifest) {
            AppSpoofRule(SpoofMode.MANIFEST)
        } else {
            AppSpoofRule(SpoofMode.DISABLED)
        }
    }

    private fun hookPackageManager(classLoader: ClassLoader) {
        val candidateClasses = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add("com.android.server.pm.ComputerEngine")
            }
            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.S ||
                Build.VERSION.SDK_INT == Build.VERSION_CODES.S_V2
            ) {
                add("com.android.server.pm.PackageManagerService\$ComputerEngine")
            }
            add("com.android.server.pm.PackageManagerService")
        }

        var hookedCount = 0
        for (className in candidateClasses) {
            val clazz = runCatching { classLoader.loadClass(className) }.getOrNull() ?: continue
            val methods = clazz.declaredMethods.filter { method ->
                method.name == "generatePackageInfo" &&
                    method.returnType == PackageInfo::class.java
            }
            for (method in methods) {
                hookGeneratePackageInfo(method)
                hookedCount++
            }
            if (hookedCount > 0) break
        }

        if (hookedCount == 0) {
            log(Log.ERROR, TAG, "No generatePackageInfo method found on API ${Build.VERSION.SDK_INT}")
        } else {
            log(Log.INFO, TAG, "Hooked $hookedCount generatePackageInfo overload(s)")
        }
    }

    private fun hookGeneratePackageInfo(method: Method) {
        runCatching { deoptimize(method) }

        val flagsArgIndex = method.parameterTypes.indexOfFirst {
            it == Long::class.javaPrimitiveType || it == Int::class.javaPrimitiveType
        }

        hook(method).intercept { chain ->
            val result = chain.proceed() as? PackageInfo ?: return@intercept null
            val pkgName = result.packageName ?: return@intercept result
            val flags = if (flagsArgIndex in chain.args.indices) {
                (chain.args[flagsArgIndex] as? Number)?.toLong() ?: 0L
            } else {
                0L
            }

            val rule = resolveRule(pkgName)
            if (rule.mode != SpoofMode.DISABLED) {
                val fallbackMeta = if (rule.mode == SpoofMode.MANIFEST && result.applicationInfo?.metaData == null) {
                    extractMetaDataFromArgs(chain.args)
                } else {
                    null
                }
                SignatureSpoofer.applyIfNeeded(result, flags, rule, fallbackMeta)
            }
            result
        }
    }

    private fun extractMetaDataFromArgs(args: Array<Any?>): Bundle? {
        val firstArg = args.firstOrNull() ?: return null
        return runCatching {
            val directMeta = runCatching { firstArg.javaClass.getMethod("getMetaData").invoke(firstArg) as? Bundle }.getOrNull()
            if (directMeta != null) return@runCatching directMeta

            val pkgObj = runCatching { firstArg.javaClass.getMethod("getPkg").invoke(firstArg) }.getOrNull()
                ?: runCatching { firstArg.javaClass.getMethod("getAndroidPackage").invoke(firstArg) }.getOrNull()
                ?: return@runCatching null

            pkgObj.javaClass.getMethod("getMetaData").invoke(pkgObj) as? Bundle
        }.getOrNull()
    }
}
