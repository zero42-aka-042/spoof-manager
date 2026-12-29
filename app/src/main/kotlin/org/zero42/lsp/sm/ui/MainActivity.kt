package org.zero42.lsp.sm.ui

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.zero42.lsp.sm.SpoofApp
import org.zero42.lsp.sm.config.AppSpoofRule
import org.zero42.lsp.sm.config.SpoofMode
import org.zero42.lsp.sm.config.SpoofPrefs

private const val LEGACY_PACKAGE = "org.zero42.lsp.sm"

data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val hasManifestFakeSig: Boolean,
    val currentSigHex: String,
    val icon: Drawable?
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            val context = LocalContext.current
            val colorScheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                dynamicDarkColorScheme(context)
            } else {
                darkColorScheme()
            }
            MaterialTheme(colorScheme = colorScheme) {
                SpoofManagerScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpoofManagerScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val service by SpoofApp.serviceState.collectAsState()
    val prefs = remember(service) {
        runCatching { service?.getRemotePreferences(SpoofPrefs.GROUP_NAME) }.getOrNull()
    }

    var globalEnabled by remember(prefs) {
        mutableStateOf(prefs?.let { SpoofPrefs.isGlobalEnabled(it) } ?: true)
    }
    var defaultManifest by remember(prefs) {
        mutableStateOf(prefs?.let { SpoofPrefs.isDefaultManifestEnabled(it) } ?: false)
    }
    var rulesMap by remember { mutableStateOf(emptyMap<String, AppSpoofRule>()) }
    var apps by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    var searchQuery by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(true) }
    var onlyConfigured by remember { mutableStateOf(false) }
    var editingApp by remember { mutableStateOf<InstalledAppItem?>(null) }

    var legacyChecked by rememberSaveable { mutableStateOf(false) }
    var showLegacyWarning by rememberSaveable { mutableStateOf(false) }

    val uninstallLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        scope.launch {
            apps = withContext(Dispatchers.IO) { loadInstalledApps(context.packageManager) }
        }
    }

    LaunchedEffect(Unit) {
        if (!legacyChecked) {
            legacyChecked = true
            if (context.packageName != LEGACY_PACKAGE) {
                val installed = withContext(Dispatchers.IO) {
                    isPackageInstalled(context.packageManager, LEGACY_PACKAGE)
                }
                if (installed) {
                    showLegacyWarning = true
                }
            }
        }
        apps = withContext(Dispatchers.IO) { loadInstalledApps(context.packageManager) }
        loading = false
    }

    LaunchedEffect(prefs, apps, defaultManifest) {
        if (prefs != null) {
            rulesMap = apps.associate { it.packageName to SpoofPrefs.readRule(prefs, it.packageName) }
        }
    }

    val filteredApps = remember(apps, rulesMap, searchQuery, showSystem, onlyConfigured) {
        val q = searchQuery.trim().lowercase()
        apps.filter { app ->
            if (!showSystem && app.isSystem) return@filter false
            val rule = rulesMap[app.packageName] ?: AppSpoofRule()
            if (onlyConfigured && rule.mode == SpoofMode.DISABLED) return@filter false
            if (q.isNotEmpty() &&
                !app.label.lowercase().contains(q) &&
                !app.packageName.lowercase().contains(q)
            ) {
                return@filter false
            }
            true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("spoof manager") })
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            FrameworkStatusBanner(service = service)

            if (prefs != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Global spoofing", style = MaterialTheme.typography.bodyLarge)
                    Switch(
                        checked = globalEnabled,
                        onCheckedChange = { enabled ->
                            globalEnabled = enabled
                            prefs.edit().putBoolean(SpoofPrefs.KEY_GLOBAL_ENABLED, enabled).apply()
                        }
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Allow manifest fake-signature by default",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = defaultManifest,
                        onCheckedChange = { enabled ->
                            defaultManifest = enabled
                            prefs.edit().putBoolean(SpoofPrefs.KEY_DEFAULT_MANIFEST, enabled).apply()
                        }
                    )
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Search by app name or package") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = onlyConfigured,
                    onClick = { onlyConfigured = !onlyConfigured },
                    label = { Text("Active only") }
                )
                FilterChip(
                    selected = showSystem,
                    onClick = { showSystem = !showSystem },
                    label = { Text("System apps") }
                )
            }

            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        val rule = rulesMap[app.packageName] ?: AppSpoofRule()
                        AppRow(
                            app = app,
                            rule = rule,
                            enabled = prefs != null,
                            onClick = { editingApp = app }
                        )
                    }
                }
            }
        }
    }

    if (showLegacyWarning) {
        AlertDialog(
            onDismissRequest = { showLegacyWarning = false },
            title = { Text("Legacy package detected") },
            text = {
                Text(
                    "The old package ($LEGACY_PACKAGE) is still installed on this device. " +
                        "Keeping both versions may cause conflicts or unexpected issues. " +
                        "Do you want to uninstall it now?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLegacyWarning = false
                        val intent = Intent(
                            Intent.ACTION_DELETE,
                            Uri.fromParts("package", LEGACY_PACKAGE, null)
                        )
                        runCatching { uninstallLauncher.launch(intent) }
                    }
                ) {
                    Text("Yes")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLegacyWarning = false }) {
                    Text("No")
                }
            }
        )
    }

    val targetApp = editingApp
    if (targetApp != null && prefs != null) {
        val currentRule = rulesMap[targetApp.packageName] ?: AppSpoofRule()
        EditAppRuleDialog(
            app = targetApp,
            initialRule = currentRule,
            onDismiss = { editingApp = null },
            onSave = { newRule ->
                SpoofPrefs.writeRule(prefs, targetApp.packageName, newRule)
                rulesMap = rulesMap.toMutableMap().apply { put(targetApp.packageName, newRule) }
                editingApp = null
            }
        )
    }
}

@Composable
private fun FrameworkStatusBanner(service: XposedService?) {
    val active = service != null
    val containerColor = if (active) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = if (active) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                contentDescription = null
            )
            Column {
                Text(
                    text = if (active) "Module active" else "Module not active",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = if (active) {
                        "${service!!.frameworkName} ${service.frameworkVersion} (API ${service.apiVersion})"
                    } else {
                        "Enable spoof manager in LSPosed / Vector (API 102+) for System Framework and reboot"
                    },
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun AppRow(
    app: InstalledAppItem,
    rule: AppSpoofRule,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val iconBitmap = remember(app.packageName) {
        runCatching { app.icon?.toBitmap(96, 96)?.asImageBitmap() }.getOrNull()
    }

    ListItem(
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
        leadingContent = {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp)
                )
            }
        },
        headlineContent = {
            Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = {
            Column {
                Text(
                    app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (app.hasManifestFakeSig) {
                    Text(
                        "Declares fake-signature in manifest",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        trailingContent = {
            val badgeText = when (rule.mode) {
                SpoofMode.DISABLED -> "Off"
                SpoofMode.MANIFEST -> "Manifest"
                SpoofMode.CUSTOM -> "Custom"
            }
            AssistChip(onClick = onClick, enabled = enabled, label = { Text(badgeText) })
        }
    )
    HorizontalDivider()
}

@Composable
private fun EditAppRuleDialog(
    app: InstalledAppItem,
    initialRule: AppSpoofRule,
    onDismiss: () -> Unit,
    onSave: (AppSpoofRule) -> Unit
) {
    var mode by remember { mutableStateOf(initialRule.mode) }
    var customHex by remember { mutableStateOf(initialRule.customSignatureHex) }
    val hexValid = mode != SpoofMode.CUSTOM || SpoofPrefs.isValidHexSignature(customHex)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(app.packageName, style = MaterialTheme.typography.bodySmall)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeOptionRow(
                    title = "Disabled",
                    subtitle = "Do not spoof signature",
                    selected = mode == SpoofMode.DISABLED,
                    onClick = { mode = SpoofMode.DISABLED }
                )
                ModeOptionRow(
                    title = "From manifest (fake-signature)",
                    subtitle = "Classic FakeGApps mode (microG / FakeStore)",
                    selected = mode == SpoofMode.MANIFEST,
                    onClick = { mode = SpoofMode.MANIFEST }
                )
                ModeOptionRow(
                    title = "Custom signature (Hex)",
                    subtitle = "Spoof with a custom DER certificate in hex",
                    selected = mode == SpoofMode.CUSTOM,
                    onClick = { mode = SpoofMode.CUSTOM }
                )

                if (mode == SpoofMode.CUSTOM) {
                    OutlinedTextField(
                        value = customHex,
                        onValueChange = { customHex = it },
                        label = { Text("Signature (hex)") },
                        isError = !hexValid,
                        supportingText = {
                            if (!hexValid) {
                                Text("Enter a valid even-length hex certificate string")
                            }
                        },
                        textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (app.currentSigHex.isNotEmpty()) {
                        TextButton(onClick = { customHex = app.currentSigHex }) {
                            Text("Fill with app's current signature")
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = hexValid,
                onClick = { onSave(AppSpoofRule(mode, customHex)) }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun ModeOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun isPackageInstalled(pm: PackageManager, packageName: String): Boolean {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, 0)
        }
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}

@Suppress("DEPRECATION")
private fun loadInstalledApps(pm: PackageManager): List<InstalledAppItem> {
    val flags = PackageManager.GET_META_DATA or
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }

    return pm.getInstalledPackages(flags)
        .mapNotNull { pi ->
            val ai = pi.applicationInfo ?: return@mapNotNull null
            val sigHex = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pi.signingInfo?.apkContentsSigners?.firstOrNull()?.toCharsString().orEmpty()
            } else {
                pi.signatures?.firstOrNull()?.toCharsString().orEmpty()
            }
            InstalledAppItem(
                packageName = pi.packageName,
                label = ai.loadLabel(pm).toString(),
                isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                hasManifestFakeSig = ai.metaData?.containsKey("fake-signature") == true,
                currentSigHex = sigHex,
                icon = runCatching { ai.loadIcon(pm) }.getOrNull()
            )
        }
        .sortedWith(compareByDescending<InstalledAppItem> { it.hasManifestFakeSig }.thenBy { it.label.lowercase() })
}
