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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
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
import org.zero42.lsp.sm.config.SignatureCatalog
import org.zero42.lsp.sm.config.SignaturePreset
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
    var apps by remember { mutableStateOf(emptyList<InstalledAppItem>()) }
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
            allApps = apps,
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
    allApps: List<InstalledAppItem>,
    initialRule: AppSpoofRule,
    onDismiss: () -> Unit,
    onSave: (AppSpoofRule) -> Unit
) {
    var mode by remember { mutableStateOf(initialRule.mode) }
    var customHex by remember { mutableStateOf(initialRule.customSignatureHex) }
    var showPicker by remember { mutableStateOf(false) }
    val hexValid = mode != SpoofMode.CUSTOM || SpoofPrefs.isValidHexSignature(customHex)
    val sha256Preview = remember(customHex, hexValid) {
        if (hexValid && customHex.isNotBlank()) SignatureCatalog.sha256Fingerprint(customHex) else ""
    }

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
                            } else if (sha256Preview.isNotEmpty()) {
                                Text(
                                    text = "SHA-256: $sha256Preview",
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        },
                        textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedButton(
                        onClick = { showPicker = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Fetch / Pick signature")
                    }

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

    if (showPicker) {
        SignaturePickerDialog(
            allApps = allApps,
            onDismiss = { showPicker = false },
            onSelect = { hex ->
                customHex = hex
                showPicker = false
            }
        )
    }
}

@Composable
private fun SignaturePickerDialog(
    allApps: List<InstalledAppItem>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableStateOf(0) }
    var catalogUrl by remember { mutableStateOf(SignatureCatalog.getSavedUrl(context)) }
    var showUrlField by remember { mutableStateOf(false) }
    var presets by remember { mutableStateOf(SignatureCatalog.loadCached(context)) }
    var fetching by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var selectedVendor by remember { mutableStateOf("") }

    fun triggerFetch() {
        scope.launch {
            fetching = true
            errorMsg = null
            SignatureCatalog.fetch(context, catalogUrl)
                .onSuccess { fetched ->
                    presets = fetched
                    if (fetched.isEmpty()) {
                        errorMsg = "Catalog returned 0 valid signatures"
                    }
                }
                .onFailure { e ->
                    errorMsg = e.message ?: "Fetch failed"
                }
            fetching = false
        }
    }

    LaunchedEffect(Unit) {
        if (presets.isEmpty()) {
            triggerFetch()
        }
    }

    val vendors = remember(presets) {
        presets.map { it.vendor }.distinct().sorted()
    }

    val filteredPresets = remember(presets, query, selectedVendor) {
        val q = query.trim().lowercase()
        presets.filter { preset ->
            if (selectedVendor.isNotEmpty() && preset.vendor != selectedVendor) return@filter false
            if (q.isNotEmpty() &&
                !preset.name.lowercase().contains(q) &&
                !preset.vendor.lowercase().contains(q) &&
                !preset.description.lowercase().contains(q)
            ) {
                return@filter false
            }
            true
        }
    }

    val appsWithSigs = remember(allApps, query) {
        val q = query.trim().lowercase()
        allApps.filter { item ->
            if (item.currentSigHex.isEmpty()) return@filter false
            if (q.isNotEmpty() &&
                !item.label.lowercase().contains(q) &&
                !item.packageName.lowercase().contains(q)
            ) {
                return@filter false
            }
            true
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select signature") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        label = { Text("Online catalog") }
                    )
                    FilterChip(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        label = { Text("Installed apps") }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = {
                            Text(if (selectedTab == 0) "Search vendor or name" else "Search app")
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    if (selectedTab == 0) {
                        IconButton(onClick = { triggerFetch() }, enabled = !fetching) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                        }
                        IconButton(onClick = { showUrlField = !showUrlField }) {
                            Icon(Icons.Default.Link, contentDescription = "Catalog URL")
                        }
                    }
                }

                if (selectedTab == 0) {
                    if (showUrlField) {
                        OutlinedTextField(
                            value = catalogUrl,
                            onValueChange = { catalogUrl = it },
                            label = { Text("Catalog JSON URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { triggerFetch() }, enabled = !fetching) {
                                Text("Fetch URL")
                            }
                            TextButton(onClick = { catalogUrl = SignatureCatalog.DEFAULT_URL }) {
                                Text("Reset default")
                            }
                        }
                    }

                    if (fetching) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    if (errorMsg != null) {
                        Text(
                            text = errorMsg!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (vendors.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = selectedVendor.isEmpty(),
                                onClick = { selectedVendor = "" },
                                label = { Text("All") }
                            )
                            vendors.forEach { vendor ->
                                FilterChip(
                                    selected = selectedVendor == vendor,
                                    onClick = {
                                        selectedVendor = if (selectedVendor == vendor) "" else vendor
                                    },
                                    label = { Text(vendor) }
                                )
                            }
                        }
                    }

                    if (filteredPresets.isEmpty() && !fetching) {
                        Text(
                            text = "No signatures found. Tap refresh or check catalog URL.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp)
                        ) {
                            items(filteredPresets) { preset ->
                                val fp = remember(preset.hex) {
                                    SignatureCatalog.sha256Fingerprint(preset.hex)
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelect(preset.hex) }
                                        .padding(vertical = 8.dp)
                                ) {
                                    Text(
                                        text = "${preset.vendor} · ${preset.name}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (preset.description.isNotBlank()) {
                                        Text(
                                            text = preset.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = fp,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                    ) {
                        items(appsWithSigs, key = { it.packageName }) { item ->
                            val fp = remember(item.currentSigHex) {
                                SignatureCatalog.sha256Fingerprint(item.currentSigHex)
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelect(item.currentSigHex) }
                                    .padding(vertical = 8.dp)
                            ) {
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = fp,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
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
