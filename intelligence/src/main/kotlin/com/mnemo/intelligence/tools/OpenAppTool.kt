package com.mnemo.intelligence.tools

import com.mnemo.core.model.AssistantError
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.ToolParameter
import com.mnemo.core.model.connector.InstalledAppsConnector
import com.mnemo.core.model.tool.MnemoTool

/**
 * Tool to find and launch an installed application on the device.
 */
class OpenAppTool(
    private val appsConnector: InstalledAppsConnector
) : MnemoTool {
    override val id: String = "tool.apps.open"
    override val name: String = "Open Application"
    override val description: String = "Launches an installed application on the user's phone."
    override val parameters: List<ToolParameter> = listOf(
        ToolParameter(name = "appName", type = "string", description = "Name of the app to launch")
    )

    override suspend fun execute(arguments: Map<String, String>): AssistantResult {
        val rawName = arguments["appName"] ?: ""
        val appName = rawName.trim().trimEnd('.', '!', '?')
        if (appName.isBlank()) {
            return AssistantResult.failure(
                message = "Please specify which application you would like to open.",
                error = AssistantError.notFound("app", appName)
            )
        }

        val matches = appsConnector.findMatchingApps(appName, limit = 4)
        if (matches.isEmpty()) {
            return AssistantResult.failure(
                message = "Could not find an installed app named '$appName'.",
                error = AssistantError.notFound("installed app", appName)
            )
        }

        val compactName = appName.lowercase().replace(Regex("[\\s._-]+"), "")
        val topScore = matches.firstOrNull()?.metadata?.get("matchScore")?.toFloatOrNull() ?: 0f
        val secondScore = matches.getOrNull(1)?.metadata?.get("matchScore")?.toFloatOrNull() ?: 0f
        val exactOrClearWinner = matches.firstOrNull {
            it.title.equals(appName, ignoreCase = true) ||
                it.title.lowercase().replace(Regex("[\\s._-]+"), "") == compactName
        } ?: if (matches.size > 1 && topScore >= 0.94f && (topScore - secondScore) >= 0.04f) {
            matches.first()
        } else {
            null
        }
        if (matches.size > 1 && exactOrClearWinner == null && arguments["confirmedPackage"].isNullOrBlank()) {
            val candidatesList = matches.mapIndexed { idx, candidate ->
                "${idx + 1}. ${candidate.title} (${candidate.id})"
            }.joinToString("\n")
            return AssistantResult.confirmationRequired(
                message = "I found multiple apps matching '$appName'. Which one should I open?\n\n$candidatesList",
                sources = matches.map {
                    SourceReference(DataSourceType.INSTALLED_APP, it.title, it.sourceUri)
                },
                data = matches
            )
        }

        val targetPackage = arguments["confirmedPackage"]?.takeIf { it.isNotBlank() }
        val app = exactOrClearWinner
            ?: matches.firstOrNull { it.id == targetPackage }
            ?: matches.first()

        val launched = appsConnector.openApp(app.id)
        return if (launched) {
            AssistantResult.success(
                message = "Opening ${app.title}...",
                sources = listOf(
                    SourceReference(
                        sourceType = DataSourceType.INSTALLED_APP,
                        title = app.title,
                        sourceUri = app.sourceUri
                    )
                ),
                data = listOf(app)
            )
        } else {
            AssistantResult.failure(
                message = "Failed to launch ${app.title}.",
                error = AssistantError.executionFailed("App launch intent could not be started")
            )
        }
    }
}
