package com.mnemo.intelligence.tools

import com.mnemo.core.model.AssistantError
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.ToolParameter
import com.mnemo.core.model.connector.MediaConnector
import com.mnemo.core.model.tool.MnemoTool
import com.mnemo.intelligence.context.RelativeDateParser

/**
 * Retrieves local photos, videos, and MediaStore albums matching album names,
 * person-to-album mappings, or relative date windows using lazy content:// URIs.
 */
class FindPhotosTool(
    private val mediaConnector: MediaConnector,
    private val dateParser: RelativeDateParser = RelativeDateParser()
) : MnemoTool {
    override val id: String = "tool.media.search"
    override val name: String = "Find Photos & Albums"
    override val description: String = "Finds local photo/video albums and pictures on the device via MediaStore."
    override val parameters: List<ToolParameter> = listOf(
        ToolParameter(name = "query", type = "string", description = "Album name, person alias, or date filter", isRequired = false),
        ToolParameter(name = "rawQuery", type = "string", description = "Full natural language query", isRequired = false)
    )

    override suspend fun execute(arguments: Map<String, String>): AssistantResult {
        if (!mediaConnector.hasPermission()) {
            return AssistantResult.failure(
                message = "Photo library permission is needed to find albums and photos. Grant Gallery access in Data Sources.",
                error = AssistantError.permissionDenied("android.permission.READ_MEDIA_IMAGES", "Missing media permission")
            )
        }

        val query = (arguments["query"] ?: "").trim()
        val rawQuery = (arguments["rawQuery"] ?: query).trim()
        val dateRange = dateParser.extractDateRange(rawQuery)

        val matches = mediaConnector.searchMedia(
            query = query.ifBlank { rawQuery },
            startTimeMs = dateRange?.startMs,
            endTimeMs = dateRange?.endMs,
            limit = 24
        )

        if (matches.isEmpty()) {
            val albums = mediaConnector.getAlbums(10)
            val albumHint = if (albums.isNotEmpty()) {
                "\n\nAvailable albums: " + albums.joinToString(", ") { "${it.displayName} (${it.itemCount})" }
            } else ""
            return AssistantResult.success(
                message = "No photos or albums matched \"$rawQuery\".$albumHint",
                sources = emptyList()
            )
        }

        val sources = matches.take(8).map {
            SourceReference(
                sourceType = DataSourceType.PHOTO_ALBUM,
                title = it.title,
                sourceUri = it.sourceUri,
                snippet = it.content
            )
        }

        val albumCounts = matches.groupBy { it.metadata["albumName"] ?: "Gallery" }
        val summary = buildString {
            append("Found ${matches.size} photo/video item(s)")
            if (dateRange != null) append(" from ${dateRange.label}")
            append(":\n\n")
            albumCounts.entries.take(5).forEach { (album, list) ->
                append("• $album (${list.size} item(s))\n")
            }
        }.trim()

        return AssistantResult.success(
            message = summary,
            sources = sources,
            data = matches
        )
    }
}
