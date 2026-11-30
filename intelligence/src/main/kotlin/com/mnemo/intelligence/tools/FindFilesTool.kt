package com.mnemo.intelligence.tools

import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.ToolParameter
import com.mnemo.core.model.connector.FilesConnector
import com.mnemo.core.model.tool.MnemoTool

/**
 * Tool for finding local documents, downloaded PDFs, and files on-device.
 * Operates completely offline with zero network transmission.
 */
class FindFilesTool(
    private val filesConnector: FilesConnector
) : MnemoTool {
    override val id: String = "tool.files.search"
    override val name: String = "Find Files"
    override val description: String = "Searches for downloaded documents, PDFs, and local files on the device."
    override val parameters: List<ToolParameter> = listOf(
        ToolParameter(name = "query", type = "string", description = "File name or search term", isRequired = false),
        ToolParameter(name = "extension", type = "string", description = "File extension filter, e.g. pdf", isRequired = false)
    )

    override suspend fun execute(arguments: Map<String, String>): AssistantResult {
        val query = arguments["query"] ?: ""
        val extension = arguments["extension"]
        val extensions = if (!extension.isNullOrBlank()) listOf(extension) else null

        val files = filesConnector.searchFiles(query, extensions)
        if (files.isEmpty()) {
            val label = if (!extension.isNullOrBlank()) "${extension.uppercase()} documents" else "files matching '$query'"
            return AssistantResult.success(
                message = "No local $label found in storage or Downloads.",
                sources = emptyList()
            )
        }

        val sources = files.take(15).map {
            SourceReference(
                sourceType = DataSourceType.FILE,
                title = it.title,
                sourceUri = it.sourceUri,
                snippet = it.content
            )
        }

        val summary = buildString {
            append("Found ${files.size} document(s):\n\n")
            files.take(5).forEachIndexed { index, file ->
                append("${index + 1}. ${file.title}\n   ${file.content}\n")
            }
        }.trim()

        return AssistantResult.success(
            message = summary,
            sources = sources,
            data = files
        )
    }
}
