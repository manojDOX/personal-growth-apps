package com.selfapps.guardlock.ui

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.selfapps.guardlock.data.InstalledApp
import com.selfapps.guardlock.data.LockedApp
import com.selfapps.guardlock.data.Prefs
import com.selfapps.guardlock.lock.Apps
import com.selfapps.guardlock.lock.LockEngine
import com.selfapps.guardlock.lock.Perms
import com.selfapps.guardlock.lock.Unlock
import com.selfapps.guardlock.service.GuardDeviceAdmin

internal val Red = Color(0xFFC62828)

private const val ADB_COMMAND = "adb shell pm grant com.selfapps.guardlock android.permission.WRITE_SECURE_SETTINGS"

// ============================================================ home (2 tabs)

@Composable
fun HomeScreen(vm: MainViewModel) {
    val tabs = listOf("Locks" to "🔒", "Screen time" to "📊")
    val noInsets = WindowInsets(0, 0, 0, 0)

    Scaffold(
        contentWindowInsets = noInsets,
        bottomBar = {
            NavigationBar(windowInsets = noInsets) {
                tabs.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = vm.tab == i,
                        onClick = { vm.tab = i },
                        icon = { Text(icon) },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (vm.tab == 0) LocksTab(vm) else ScreenTimeTab()
        }
    }
}

// ============================================================ tab 1: locks

@Composable
private fun LocksTab(vm: MainViewModel) {
    val apps by vm.apps.collectAsState()
    var picking by remember { mutableStateOf(false) }

    if (picking) {
        AppPickerScreen(
            existing = apps.map { it.pkg }.toSet(),
            onDone = { chosen ->
                picking = false
                if (chosen.isNotEmpty()) vm.addApps(chosen)
            },
        )
        return
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("GuardLock", style = MaterialTheme.typography.headlineMedium) }
        item {
            Text(
                "No guardian. Locking is instant. Opening needs a wait and a typing task, then you get 5 minutes.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        item { SetupCard() }
        item { ProtectionCard(vm) }
        item { Button(onClick = { picking = true }, Modifier.fillMaxWidth()) { Text("Add apps to lock") } }
        item { Text("Locked apps", style = MaterialTheme.typography.titleMedium) }
        if (apps.isEmpty()) item { Text("No apps locked yet.") }
        items(apps, key = { it.pkg }) { AppCard(it) }
    }
}

@Composable
private fun AppCard(app: LockedApp) {
    val tick = rememberTick()
    var more by remember { mutableStateOf(false) }
    val openMs = remember(tick) { LockEngine.remainingMs(app.pkg) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(app.name, style = MaterialTheme.typography.titleMedium)
            Text(
                if (openMs > 0) "Open for ${mmss(openMs)}, then it locks again" else "Locked",
                style = MaterialTheme.typography.bodySmall,
            )
            if (openMs <= 0) UnlockPanel(app.pkg, Unlock.Kind.OPEN, "Open for 5 min")
            TextButton(onClick = { more = !more }) { Text(if (more) "Hide" else "Remove this lock for good…") }
            if (more) UnlockPanel(app.pkg, Unlock.Kind.REMOVE, "Remove lock")
        }
    }
}

// ============================================================ grayscale + protection

@Composable
private fun ProtectionCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val tick = rememberTick()
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    val canWrite = remember(refresh, tick) { Perms.snapshot(ctx).secureSettings }
    val colorMs = remember(tick) { LockEngine.remainingMs(LockEngine.COLOR) }
    val settingsMs = remember(tick) { LockEngine.remainingMs(LockEngine.SETTINGS) }
    val grayOn = remember(refresh, tick) { Prefs.grayscale }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Grayscale", style = MaterialTheme.typography.titleMedium)
            when {
                !canWrite -> Text(
                    "Not active yet: it needs the one-time USB command in the setup card below.",
                    style = MaterialTheme.typography.bodySmall,
                )
                !grayOn -> {
                    Text("Grayscale is OFF.", style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = { vm.grayscaleOn() }) { Text("Turn grayscale back on") }
                }
                colorMs > 0 -> Text(
                    "Colour for ${mmss(colorMs)}, then grayscale returns.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                else -> {
                    Text("Grayscale is ON and enforced.", style = MaterialTheme.typography.bodyMedium)
                    UnlockPanel(LockEngine.COLOR, Unlock.Kind.OPEN, "Colour for 5 min")
                }
            }
            if (canWrite && grayOn) {
                var more by remember { mutableStateOf(false) }
                TextButton(onClick = { more = !more }) { Text(if (more) "Hide" else "Turn grayscale off for good…") }
                if (more) UnlockPanel(LockEngine.COLOR, Unlock.Kind.REMOVE, "Turn grayscale off")
            }

            Spacer(Modifier.height(4.dp))
            Text("GuardLock's own Settings pages", style = MaterialTheme.typography.titleMedium)
            Text(
                "Force stop, Uninstall and the Accessibility switch for GuardLock are blocked.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (settingsMs > 0) {
                Text("Open for ${mmss(settingsMs)}.", style = MaterialTheme.typography.bodyMedium)
            } else {
                UnlockPanel(LockEngine.SETTINGS, Unlock.Kind.OPEN, "Open those pages for 5 min")
            }
        }
    }
}

// ============================================================ setup

@Composable
private fun SetupCard() {
    val ctx = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    val s = remember(refresh) { Perms.snapshot(ctx) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (s.allGood) "Setup complete ✓" else "Finish setup so the lock can't be bypassed",
                style = MaterialTheme.typography.titleMedium,
            )
            SetupRow("Lock service (Accessibility)", s.accessibility) {
                ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            if (!s.accessibility) {
                Text(
                    "If the switch is greyed out on Android 13+: Settings → Apps → GuardLock → ⋮ → " +
                        "Allow restricted settings, then try again.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            SetupRow("Screen time (Usage access)", s.usageAccess) {
                ctx.startActivity(
                    Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                        .setData(Uri.parse("package:${ctx.packageName}"))
                )
            }
            SetupRow("Run in background (battery)", s.batteryExempt) {
                ctx.startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                        .setData(Uri.parse("package:${ctx.packageName}"))
                )
            }
            SetupRow("Uninstall protection", s.deviceAdmin) {
                ctx.startActivity(
                    Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(ctx, GuardDeviceAdmin::class.java))
                        .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Stops GuardLock being uninstalled without turning this off first.")
                )
            }
            SetupRow("Grayscale + user-switch block (USB command)", s.secureSettings, onFix = null)
            if (!s.secureSettings) {
                Text(
                    "Android does not let an app switch these on by itself. Connect this phone to a " +
                        "computer with USB debugging on and run this once (hold the text to copy):",
                    style = MaterialTheme.typography.bodySmall,
                )
                SelectionContainer {
                    Text(ADB_COMMAND, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "Some phones (Xiaomi/Redmi/POCO) also need 'USB debugging (Security settings)' turned on.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                if (s.hardened) "Strong mode ON ✓ - Android blocks new users, profiles and safe mode."
                else "Strong mode off (optional, see README): the only way to block new users, " +
                    "work profiles and safe mode completely.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun SetupRow(label: String, ok: Boolean, onFix: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("${if (ok) "✓" else "✗"}  $label", Modifier.weight(1f))
        if (!ok && onFix != null) TextButton(onClick = onFix) { Text("Fix") }
    }
}

@Composable
private fun AppPickerScreen(existing: Set<String>, onDone: (List<InstalledApp>) -> Unit) {
    val ctx = LocalContext.current
    val all = remember { Apps.launchable(ctx).filter { it.pkg !in existing } }
    val selected = remember { mutableStateListOf<String>() }
    BackHandler { onDone(emptyList()) }

    Column(Modifier.fillMaxSize()) {
        Text(
            "Choose apps to lock",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(16.dp),
        )
        LazyColumn(Modifier.weight(1f)) {
            items(all, key = { it.pkg }) { app ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { if (app.pkg in selected) selected.remove(app.pkg) else selected.add(app.pkg) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = app.pkg in selected, onCheckedChange = null)
                    Spacer(Modifier.width(12.dp))
                    Text(app.name)
                }
            }
        }
        Text(
            "Locking is instant. Opening later needs a wait and a typing task.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Button(
            onClick = { onDone(all.filter { it.pkg in selected }) },
            enabled = selected.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) { Text("Lock ${selected.size} app(s)") }
    }
}
