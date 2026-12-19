package com.calculatorvault.vip

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun updateSelectedPackages(current: Set<String>, packageName: String, selected: Boolean): Set<String> =
    current.toMutableSet().apply { if (selected) add(packageName) else remove(packageName) }

internal data class LaunchableApp(
    val label: String,
    val packageName: String
)

internal fun queryLaunchableApps(context: Context): List<LaunchableApp> {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val manager = context.packageManager
    val resolved = if (Build.VERSION.SDK_INT >= 33) {
        manager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        manager.queryIntentActivities(intent, 0)
    }
    return resolved.mapNotNull { info ->
        val activity = info.activityInfo ?: return@mapNotNull null
        val packageName = activity.packageName
        if (packageName == context.packageName) return@mapNotNull null
        LaunchableApp(
            label = info.loadLabel(manager)?.toString()?.takeIf { it.isNotBlank() } ?: packageName,
            packageName = packageName
        )
    }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
}

internal class AppProtectionPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("app_protection_preferences", Context.MODE_PRIVATE)

    fun selectedPackages(): Set<String> =
        prefs.getStringSet(KEY_SELECTED, emptySet())?.toSet() ?: emptySet()

    fun saveSelectedPackages(packages: Set<String>): Boolean =
        prefs.edit().putStringSet(KEY_SELECTED, packages.toSet()).commit()

    private companion object {
        const val KEY_SELECTED = "selected_packages"
    }
}

@Composable
internal fun AppsLockContent() {
    val context = LocalContext.current
    val preferences = remember(context) { AppProtectionPreferences(context) }
    var apps by remember { mutableStateOf<List<LaunchableApp>>(emptyList()) }
    var selected by remember { mutableStateOf(preferences.selectedPackages()) }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf("Select apps to keep in your protection list.") }

    LaunchedEffect(context) {
        apps = withContext(Dispatchers.IO) { queryLaunchableApps(context) }
        loading = false
        selected = preferences.selectedPackages()
    }

    Column(Modifier.fillMaxWidth()) {
        Text("APP PROTECTION CENTER", color = Color(0xFFFFD700), fontSize = 10.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(7.dp))
        Text("Manage your app list.", color = Color.White, fontSize = 21.sp,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(7.dp))
        Text("Tap an app to add or remove it from your local list. This cannot hide the app from Android's launcher.",
            color = Color(0xFF9A9AA8), fontSize = 12.sp, lineHeight = 18.sp)
        Spacer(Modifier.height(14.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF171720))
                .border(1.dp, Color(0x44FFD700), RoundedCornerShape(18.dp)).padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Security, null, tint = Color(0xFFFFD700))
                Spacer(Modifier.width(9.dp))
                Text("Android permission boundary", color = Color.White,
                    fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
            Spacer(Modifier.height(7.dp))
            Text("This screen saves your selected-app list only. Android does not let an ordinary app silently block other apps. Actual cross-app blocking is not active, and this app does not monitor other apps or use Accessibility permission.",
                color = Color(0xFFB7B7C2), fontSize = 11.sp, lineHeight = 16.sp)
        }
        Spacer(Modifier.height(13.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("AVAILABLE APPS", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text("${selected.size} SELECTED", color = Color(0xFF00E5FF), fontSize = 10.sp)
        }
        Spacer(Modifier.height(8.dp))
        when {
            loading -> CircularProgressIndicator(color = Color(0xFFFFD700), modifier = Modifier.align(Alignment.CenterHorizontally))
            apps.isEmpty() -> Text("No launchable apps were found.", color = Color(0xFF9A9AA8), fontSize = 12.sp)
            else -> LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 390.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                items(apps, key = { it.packageName }) { app ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .clickable {
                                val updated = updateSelectedPackages(
                                    selected, app.packageName, app.packageName !in selected
                                )
                                if (preferences.saveSelectedPackages(updated)) {
                                    selected = updated
                                    message = "Selection list saved. Android has not hidden or disabled this app."
                                } else {
                                    message = "Could not save your selection. Try again."
                                }
                            }
                            .background(Color(0xFF0D0D12))
                            .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Apps, null, tint = Color(0xFFFFD700))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.label, color = Color.White, fontSize = 12.sp,
                                fontWeight = FontWeight.Medium)
                            Text(app.packageName, color = Color(0xFF888895), fontSize = 8.sp)
                        }
                        Checkbox(
                            checked = app.packageName in selected,
                            onCheckedChange = { checked ->
                                val updated = selected.toMutableSet().apply {
                                    if (checked) add(app.packageName) else remove(app.packageName)
                                }
                                if (preferences.saveSelectedPackages(updated)) {
                                    selected = updated
                                    message = "Protection list saved on this device."
                                } else {
                                    message = "Could not save your selection. Try again."
                                }
                            },
                            colors = CheckboxDefaults.colors(
                                checkedColor = Color(0xFFFFD700),
                                checkmarkColor = Color.Black,
                                uncheckedColor = Color(0xFF888895)
                            )
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(message, color = Color(0xFF00E5FF), fontSize = 10.sp)
        Spacer(Modifier.height(10.dp))
        Text("No apps are disabled, hidden, or blocked by this list. Android's own app-lock or parental-control features can provide system-level restrictions where supported.",
            color = Color(0xFF9A9AA8), fontSize = 10.sp, lineHeight = 15.sp)
    }
}
