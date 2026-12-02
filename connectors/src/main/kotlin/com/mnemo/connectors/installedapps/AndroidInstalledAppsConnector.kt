package com.mnemo.connectors.installedapps

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.provider.Settings
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.InstalledAppsConnector
import java.util.Locale

/**
 * Concrete installed application discovery and launcher connector.
 * Combines launcher/info activity resolution with full package enumeration, broad aliases,
 * and multi-strategy launching across standard, leanback, and system intents.
 */
class AndroidInstalledAppsConnector(
    private val context: Context
) : InstalledAppsConnector {

    private val packageManager = context.packageManager

    // Standard Android & Indian/OEM application aliases mapped to package names
    private val standardSystemAliases = mapOf(
        "calculator" to listOf(
            "com.google.android.calculator",
            "com.coloros.calculator",
            "com.oplus.calculator",
            "com.oneplus.calculator",
            "com.android.calculator2",
            "com.sec.android.app.popupcalculator"
        ),
        "camera" to listOf(
            "com.google.android.GoogleCamera",
            "com.oplus.camera",
            "com.coloros.camera",
            "com.oneplus.camera",
            "com.android.camera",
            "com.sec.android.app.camera"
        ),
        "calendar" to listOf(
            "com.google.android.calendar",
            "com.coloros.calendar",
            "com.oplus.calendar",
            "com.android.calendar",
            "com.samsung.android.calendar"
        ),
        "clock" to listOf(
            "com.google.android.deskclock",
            "com.coloros.alarmclock",
            "com.oplus.alarmclock",
            "com.oneplus.deskclock",
            "com.android.deskclock",
            "com.sec.android.app.clockpackage"
        ),
        "settings" to listOf("com.android.settings"),
        "contacts" to listOf(
            "com.google.android.contacts",
            "com.android.contacts",
            "com.oplus.contacts"
        ),
        "photos" to listOf(
            "com.google.android.apps.photos",
            "com.coloros.gallery3d",
            "com.oplus.gallery3d",
            "com.oneplus.gallery",
            "com.sec.android.gallery3d"
        ),
        "gallery" to listOf(
            "com.coloros.gallery3d",
            "com.oplus.gallery3d",
            "com.oneplus.gallery",
            "com.google.android.apps.photos",
            "com.sec.android.gallery3d"
        ),
        "files" to listOf(
            "com.google.android.apps.nbu.files",
            "com.coloros.filemanager",
            "com.oplus.filemanager",
            "com.android.documentsui"
        ),
        "file manager" to listOf(
            "com.coloros.filemanager",
            "com.oplus.filemanager",
            "com.google.android.apps.nbu.files",
            "com.android.documentsui"
        ),
        "notes" to listOf(
            "com.coloros.note",
            "com.oplus.notes",
            "com.google.android.keep"
        ),
        "recorder" to listOf(
            "com.coloros.soundrecorder",
            "com.oplus.soundrecorder",
            "com.google.android.apps.recorder"
        ),
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "whatsapp business" to listOf("com.whatsapp.w4b"),
        "instagram" to listOf("com.instagram.android"),
        "facebook" to listOf("com.facebook.katana", "com.facebook.lite"),
        "messenger" to listOf("com.facebook.orca"),
        "telegram" to listOf("org.telegram.messenger", "org.telegram.messenger.web"),
        "snapchat" to listOf("com.snapchat.android"),
        "twitter" to listOf("com.twitter.android"),
        "x" to listOf("com.twitter.android"),
        "linkedin" to listOf("com.linkedin.android"),
        "gmail" to listOf("com.google.android.gm"),
        "google drive" to listOf("com.google.android.apps.docs"),
        "drive" to listOf("com.google.android.apps.docs"),
        "meet" to listOf("com.google.android.apps.meetings"),
        "google meet" to listOf("com.google.android.apps.meetings"),
        "zoom" to listOf("us.zoom.videomeetings"),
        "teams" to listOf("com.microsoft.teams"),
        "youtube" to listOf("com.google.android.youtube"),
        "youtube music" to listOf("com.google.android.apps.youtube.music"),
        "yt music" to listOf("com.google.android.apps.youtube.music"),
        "play store" to listOf("com.android.vending"),
        "google play" to listOf("com.android.vending"),
        "playstore" to listOf("com.android.vending"),
        "maps" to listOf("com.google.android.apps.maps"),
        "google maps" to listOf("com.google.android.apps.maps"),
        "spotify" to listOf("com.spotify.music"),
        "jiosaavn" to listOf("com.jio.media.jiobeats"),
        "netflix" to listOf("com.netflix.mediaclient"),
        "prime video" to listOf("com.amazon.avod.thirdpartyclient"),
        "hotstar" to listOf("in.startv.hotstar"),
        "chrome" to listOf("com.android.chrome"),
        "brave" to listOf("com.brave.browser"),
        "edge" to listOf("com.microsoft.emmx"),
        "firefox" to listOf("org.mozilla.firefox"),
        "phonepe" to listOf("com.phonepe.app"),
        "gpay" to listOf("com.google.android.apps.nbu.paisa.user"),
        "google pay" to listOf("com.google.android.apps.nbu.paisa.user"),
        "paytm" to listOf("net.one97.paytm"),
        "amazon" to listOf("in.amazon.mShop.android.shopping", "com.amazon.mShop.android.shopping"),
        "flipkart" to listOf("com.flipkart.android"),
        "zomato" to listOf("com.application.zomato"),
        "swiggy" to listOf("in.swiggy.android"),
        "uber" to listOf("com.ubercab"),
        "ola" to listOf("com.olacabs.customer"),
        "truecaller" to listOf("com.truecaller"),
        "chatgpt" to listOf("com.openai.chatgpt"),
        "gemini" to listOf("com.google.android.apps.bard"),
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

        val compactQuery = cleanName.replace(Regex("[\\s._-]+"), "")
        val queryTokens = cleanName.split(Regex("\\s+")).filter { it.isNotBlank() }
        val apps = getInstalledApps()
        val aliasPackages = standardSystemAliases[cleanName].orEmpty().toSet()

        val scored = apps.mapNotNull { app ->
            val labelLower = app.title.lowercase(Locale.ROOT)
            val appAliases = (app.metadata["aliases"] ?: "")
                .lowercase(Locale.ROOT)
                .split("|")
                .filter { it.isNotBlank() }
            val candidateLabels = (listOf(labelLower) + appAliases).distinct()
            val pkgLower = app.id.lowercase(Locale.ROOT)

            var best = 0f
            for (cand in candidateLabels) {
                val compactCand = cand.replace(Regex("[\\s._-]+"), "")
                val candScore = when {
                    cand == cleanName -> 1.0f
                    compactCand == compactQuery && compactQuery.length >= 2 -> 0.98f
                    app.id in aliasPackages -> 0.96f
                    cand.startsWith(cleanName) -> 0.92f
                    cand.contains(cleanName) -> 0.87f
                    cand.length >= 3 && cleanName.contains(cand) -> 0.83f
                    queryTokens.size >= 2 && queryTokens.all { tok -> cand.contains(tok) } -> 0.85f
                    pkgLower.contains(compactQuery) && compactQuery.length >= 3 -> 0.80f
                    compactQuery.length >= 3 -> similarityScore(compactQuery, compactCand)
                    else -> 0f
                }
                if (candScore > best) best = candScore
            }

            if (best >= 0.70f) {
                val enriched = app.copy(metadata = app.metadata + ("matchScore" to "%.3f".format(Locale.ROOT, best)))
                enriched to best
            } else {
                null
            }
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
        val selfPkg = context.packageName
        val discoveredByPkg = linkedMapOf<String, MemoryItem>()

        fun recordApp(pkg: String, primaryLabel: String, extraAlias: String? = null) {
            if (pkg.isBlank() || pkg == selfPkg) return
            val cleanPrimary = primaryLabel.trim().ifBlank { pkg.substringAfterLast('.') }
            val existing = discoveredByPkg[pkg]
            val aliasSet = linkedSetOf<String>()
            existing?.metadata?.get("aliases")?.split("|")?.filter { it.isNotBlank() }?.let { aliasSet.addAll(it) }
            aliasSet.add(cleanPrimary)
            extraAlias?.trim()?.takeIf { it.isNotBlank() }?.let { aliasSet.add(it) }
            val resolvedTitle = existing?.title?.takeIf { it.isNotBlank() } ?: cleanPrimary
            discoveredByPkg[pkg] = MemoryItem(
                id = pkg,
                sourceType = DataSourceType.INSTALLED_APP,
                title = resolvedTitle,
                content = "Installed application: $resolvedTitle (Package: $pkg)",
                sourceUri = "package:$pkg",
                metadata = mapOf("aliases" to aliasSet.joinToString("|"))
            )
        }

        // 1. Standard LAUNCHER & INFO activities across all user/OEM profiles
        for (category in listOf(Intent.CATEGORY_LAUNCHER, Intent.CATEGORY_INFO)) {
            val intent = Intent(Intent.ACTION_MAIN, null).apply { addCategory(category) }
            val resolveInfoList = queryIntentActivitiesAll(intent)
            for (resolveInfo in resolveInfoList) {
                val pkg = resolveInfo.activityInfo?.packageName ?: continue
                val actLabel = runCatching { resolveInfo.loadLabel(packageManager).toString() }.getOrDefault("")
                val appLabel = runCatching {
                    resolveInfo.activityInfo?.applicationInfo?.let { packageManager.getApplicationLabel(it).toString() }
                }.getOrNull()
                recordApp(pkg, actLabel.ifBlank { appLabel.orEmpty() }, appLabel)
            }
        }

        // 2. Broader PackageManager scan for launchable packages omitted from launcher queries on Android 11-16 OEMs
        val allApps = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getInstalledApplications(
                    PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_ALL.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getInstalledApplications(PackageManager.MATCH_ALL)
            }
        }.getOrDefault(emptyList())

        for (appInfo in allApps) {
            val pkg = appInfo.packageName ?: continue
            if (pkg in discoveredByPkg || pkg == selfPkg) continue
            val hasLauncher = packageManager.getLaunchIntentForPackage(pkg) != null ||
                packageManager.getLeanbackLaunchIntentForPackage(pkg) != null
            if (hasLauncher) {
                val label = runCatching { packageManager.getApplicationLabel(appInfo).toString() }.getOrDefault("")
                if (label.isNotBlank()) {
                    recordApp(pkg, label)
                }
            }
        }

        return discoveredByPkg.values.toList()
    }

    private fun queryIntentActivitiesAll(intent: Intent): List<ResolveInfo> {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(
                    intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            }
        }.getOrDefault(emptyList())
    }

    override suspend fun findAppByName(appName: String): MemoryItem? {
        val cleanName = appName.trim().lowercase(Locale.ROOT)
            .removePrefix("the ")
            .removePrefix("my ")
            .trim()
        val compactQuery = cleanName.replace(Regex("[\\s._-]+"), "")

        val apps = getInstalledApps()

        // 1. Exact label or alias match
        val exact = apps.firstOrNull { app ->
            app.title.equals(cleanName, ignoreCase = true) ||
                app.title.lowercase(Locale.ROOT).replace(Regex("[\\s._-]+"), "") == compactQuery ||
                (app.metadata["aliases"]?.split("|")?.any { it.equals(cleanName, ignoreCase = true) } == true)
        }
        if (exact != null) return exact

        // 2. Contains label match
        val containsMatch = apps.firstOrNull {
            val t = it.title.lowercase(Locale.ROOT)
            t.contains(cleanName) || (t.length >= 3 && cleanName.contains(t))
        }
        if (containsMatch != null) return containsMatch

        // 3. Package name matching
        val packageMatch = apps.firstOrNull { it.id.lowercase(Locale.ROOT).contains(compactQuery) }
        if (packageMatch != null) return packageMatch

        // 4. System alias matching (including direct PackageManager lookup)
        val candidates = standardSystemAliases[cleanName]
            ?: standardSystemAliases.entries.firstOrNull { cleanName.contains(it.key) }?.value

        if (candidates != null) {
            for (pkg in candidates) {
                val match = apps.firstOrNull { it.id.equals(pkg, ignoreCase = true) }
                if (match != null) return match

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
                }
            }
        }

        // 5. Fuzzy typo-tolerant label matching
        if (compactQuery.length >= 3) {
            val bestFuzzy = apps
                .map { app -> app to similarityScore(compactQuery, app.title.lowercase(Locale.ROOT).replace(Regex("[\\s._-]+"), "")) }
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
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
            ?: packageManager.getLeanbackLaunchIntentForPackage(packageName)
        if (launchIntent != null) {
            return runCatching {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                context.startActivity(launchIntent)
                true
            }.getOrDefault(false)
        }

        // Fallback: resolve first exported MAIN activity inside the package
        val mainActivities = queryIntentActivitiesAll(Intent(Intent.ACTION_MAIN).setPackage(packageName))
        val targetInfo = mainActivities.firstOrNull { it.activityInfo?.exported == true }
            ?: mainActivities.firstOrNull()
        val actInfo = targetInfo?.activityInfo
        if (actInfo != null) {
            val componentIntent = Intent(Intent.ACTION_MAIN).apply {
                component = ComponentName(actInfo.packageName, actInfo.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            }
            if (runCatching { context.startActivity(componentIntent); true }.getOrDefault(false)) {
                return true
            }
        }

        if (packageName == "com.android.settings") {
            return runCatching {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
        }

        return false
    }
}
