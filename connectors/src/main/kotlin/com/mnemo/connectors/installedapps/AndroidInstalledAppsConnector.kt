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
        "gallery" to listOf(
            "com.coloros.gallery3d",
            "com.oneplus.gallery",
            "com.google.android.apps.photos",
            "com.sec.android.gallery3d"
        ),
        "files" to listOf(
            "com.google.android.apps.nbu.files",
            "com.coloros.filemanager",
            "com.android.documentsui"
        ),
        "whatsapp" to listOf(
            "com.whatsapp",
            "com.whatsapp.w4b"
        ),
        "instagram" to listOf(
            "com.instagram.android"
        ),
        "gmail" to listOf(
            "com.google.android.gm"
        ),
        "youtube" to listOf(
            "com.google.android.youtube",
            "com.google.android.apps.youtube.music"
        ),
        "maps" to listOf(
            "com.google.android.apps.maps"
        ),
        "google maps" to listOf(
            "com.google.android.apps.maps"
        ),
        "spotify" to listOf(
            "com.spotify.music"
        ),
        "chrome" to listOf(
            "com.android.chrome"
        ),
        "phone" to listOf(
            "com.google.android.dialer",
            "com.android.dialer",
            "com.oplus.dialer"
        ),
        "dialer" to listOf(
            "com.google.android.dialer",
            "com.android.dialer",
            "com.oplus.dialer"
        ),
        "messages" to listOf(
            "com.google.android.apps.messaging",
            "com.android.mms"
        )
    )

    override suspend fun findMatchingApps(appName: String, limit: Int): List<MemoryItem> {
        val cleanName = appName.trim().lowercase(Locale.ROOT)
            .removePrefix("the ")
            .removePrefix("my ")
            .trim()
        if (cleanName.isBlank()) return emptyList()

        val apps = getInstalledApps()
        val aliasPackages = standardSystemAliases[cleanName].orEmpty().toSet()

        val scored = apps.mapNotNull { app ->
            val labelLower = app.title.lowercase(Locale.ROOT)
            val pkgLower = app.id.lowercase(Locale.ROOT)
            val score = when {
                labelLower == cleanName -> 1.0f
                app.id in aliasPackages -> 0.96f
                labelLower.startsWith(cleanName) -> 0.92f
                labelLower.contains(cleanName) || cleanName.contains(labelLower) -> 0.86f
                pkgLower.contains(cleanName.replace(" ", "")) -> 0.80f
                cleanName.length >= 3 -> similarityScore(cleanName, labelLower)
                else -> 0f
            }
            if (score >= 0.72f) app to score else null
        }.sortedByDescending { it.second }.map { it.first }

        if (scored.isNotEmpty()) return scored.take(limit)

        val directAlias = findAppByName(cleanName)
        return listOfNotNull(directAlias).take(limit)
    }

    fun openUriAction(uriString: String, mimeType: String? = null, targetPackage: String? = null): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                val uri = android.net.Uri.parse(uriString)
                if (mimeType != null) setDataAndType(uri, mimeType) else data = uri
                if (!targetPackage.isNullOrBlank()) setPackage(targetPackage)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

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
                } catch (_: Exception) {
                    // Not installed under this package name
                }
            }
        }

        // 5. Fuzzy typo-tolerant label matching
        if (cleanName.length >= 3) {
            val bestFuzzy = apps
                .map { app -> app to similarityScore(cleanName, app.title.lowercase(Locale.ROOT)) }
                .filter { it.second >= 0.72f }
                .maxByOrNull { it.second }
                ?.first
            if (bestFuzzy != null) return bestFuzzy
        }

        return null
    }

    internal fun similarityScore(query: String, label: String): Float {
        if (query == label) return 1f
        val maxLen = maxOf(query.length, label.length)
        if (maxLen == 0) return 0f
        val dist = levenshteinDistance(query, label)
        return 1f - dist.toFloat() / maxLen.toFloat()
    }

    private fun levenshteinDistance(a: String, b: String): Int {
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[i][j] = minOf(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + cost)
            }
        }
        return dp[a.length][b.length]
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
