package com.mnemo.connectors.installedapps

import android.content.Context
import android.content.Intent
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.InstalledAppsConnector
import java.util.Locale

/**
 * Concrete installed application discovery and launcher connector.
 * Provides on-device app discovery, package name resolution, system tool aliases,
 * and launches applications safely using Intent.FLAG_ACTIVITY_NEW_TASK.
 */
class AndroidInstalledAppsConnector(
    private val context: Context
) : InstalledAppsConnector {

    private val packageManager = context.packageManager

    // Standard Android system application aliases mapped to popular package names
    private val standardSystemAliases = mapOf(
        "calculator" to listOf(
            "com.google.android.calculator",
            "com.coloros.calculator",
            "com.oneplus.calculator",
            "com.android.calculator2",
            "com.sec.android.app.popupcalculator"
        ),
        "camera" to listOf(
            "com.google.android.GoogleCamera",
            "com.oplus.camera",
            "com.oneplus.camera",
            "com.android.camera",
            "com.sec.android.app.camera"
        ),
        "calendar" to listOf(
            "com.google.android.calendar",
            "com.coloros.calendar",
            "com.android.calendar",
            "com.samsung.android.calendar"
        ),
        "clock" to listOf(
            "com.google.android.deskclock",
            "com.coloros.alarmclock",
            "com.oneplus.deskclock",
            "com.android.deskclock",
            "com.sec.android.app.clockpackage"
        ),
        "settings" to listOf(
            "com.android.settings"
        ),
        "contacts" to listOf(
            "com.google.android.contacts",
            "com.android.contacts"
        ),
        "photos" to listOf(
            "com.google.android.apps.photos",
            "com.coloros.gallery3d",
            "com.oneplus.gallery",
            "com.sec.android.gallery3d"
        ),
        "files" to listOf(
            "com.google.android.apps.nbu.files",
            "com.coloros.filemanager",
            "com.android.documentsui"
        )
    )

    override suspend fun getInstalledApps(): List<MemoryItem> {
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfoList = packageManager.queryIntentActivities(intent, 0)

        return resolveInfoList.map { resolveInfo ->
            val pkg = resolveInfo.activityInfo.packageName
            val label = resolveInfo.loadLabel(packageManager).toString()
            MemoryItem(
                id = pkg,
                sourceType = DataSourceType.INSTALLED_APP,
                title = label,
                content = "Installed application: $label (Package: $pkg)",
                sourceUri = "package:$pkg"
            )
        }
    }

    override suspend fun findAppByName(appName: String): MemoryItem? {
        val cleanName = appName.trim().lowercase(Locale.ROOT)
            .removePrefix("the ")
            .removePrefix("my ")
            .trim()

        val apps = getInstalledApps()

        // 1. Exact label match
        val exact = apps.firstOrNull { it.title.equals(cleanName, ignoreCase = true) }
        if (exact != null) return exact

        // 2. Contains label match
        val containsMatch = apps.firstOrNull {
            it.title.lowercase(Locale.ROOT).contains(cleanName) ||
            cleanName.contains(it.title.lowercase(Locale.ROOT))
        }
        if (containsMatch != null) return containsMatch

        // 3. Package name matching
        val packageMatch = apps.firstOrNull { it.id.lowercase(Locale.ROOT).contains(cleanName) }
        if (packageMatch != null) return packageMatch

        // 4. System alias matching
        val candidates = standardSystemAliases[cleanName]
            ?: standardSystemAliases.entries.firstOrNull { cleanName.contains(it.key) }?.value

        if (candidates != null) {
            for (pkg in candidates) {
                val match = apps.firstOrNull { it.id.equals(pkg, ignoreCase = true) }
                if (match != null) return match

                // Check if package exists directly in PackageManager even if not listed in launcher query
                try {
                    val appInfo = packageManager.getApplicationInfo(pkg, 0)
                    val label = packageManager.getApplicationLabel(appInfo).toString()
                    return MemoryItem(
                        id = pkg,
                        sourceType = DataSourceType.INSTALLED_APP,
                        title = label,
                        content = "Installed application: $label (Package: $pkg)",
                        sourceUri = "package:$pkg"
                    )
                } catch (e: Exception) {
                    // Not installed under this package name
                }
            }
        }

        return null
    }

    override suspend fun openApp(packageName: String): Boolean {
        return try {
            val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                context.startActivity(launchIntent)
                true
            } else {
                false
            }
        } catch (e: Exception) {
            false
        }
    }
}
