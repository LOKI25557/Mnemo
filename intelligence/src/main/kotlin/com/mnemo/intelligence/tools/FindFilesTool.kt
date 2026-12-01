package com.mnemo.intelligence.tools

import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.ToolParameter
import com.mnemo.core.model.connector.FilesConnector
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.core.model.tool.MnemoTool
import java.util.Locale

/**
 * Tool for finding local documents, imported SAF PDFs/folders, downloaded files, and file memories.
 * Operates completely offline with zero network transmission.
 */
class FindFilesTool(
    private val filesConnector: FilesConnector,
    private val memoryRepository: MemoryRepository? = null
) : MnemoTool {
    override val id: String = "tool.files.search"
    override val name: String = "Find Files"
    override val description: String = "Searches imported documents, folders, PDFs, and local files on the device."
    override val parameters: List<ToolParameter> = listOf(
        ToolParameter(name = "query", type = "string", description = "File name or search term", isRequired = false),
        ToolParameter(name = "extension", type = "string", description = "File extension filter, e.g. pdf", isRequired = false)
    )

    override suspend fun execute(arguments: Map<String, String>): AssistantResult {
        val rawQuery = (arguments["query"] ?: "").trim()
        val genericWords = setOf("file", "files", "document", "documents", "doc", "docs", "folder", "folders", "imported", "all", "my", "find", "show", "fetch")
        val normalizedQuery = rawQuery.lowercase(Locale.ROOT)
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() && it !in genericWords }
            .joinToString(" ")
        val extension = arguments["extension"]
        val extensions = if (!extension.isNullOrBlank()) listOf(extension) else null

        val storedDocs: List<MemoryItem> = if (memoryRepository != null) {
            val allStored = memoryRepository.getBySource(DataSourceType.FILE, limit = 200)
            allStored.filter { item ->
                val extMatches = extension.isNullOrBlank() ||
                    item.title.endsWith(".$extension", ignoreCase = true) ||
                    item.metadata["extension"].equals(extension, ignoreCase = true)
                val queryMatches = normalizedQuery.isBlank() ||
                    item.title.contains(normalizedQuery, ignoreCase = true) ||
                    item.content.contains(normalizedQuery, ignoreCase = true)
                extMatches && queryMatches
            }
        } else {
            emptyList()
        }

        val connectorFiles = filesConnector.searchFiles(normalizedQuery, extensions)
        val files = (storedDocs + connectorFiles)
            .distinctBy { it.sourceUri.ifBlank { it.id } }
            .sortedByDescending { it.timestamp }
        if (files.isEmpty()) {
            val label = when {
                !extension.isNullOrBlank() -> "${extension.uppercase()} documents"
                normalizedQuery.isNotBlank() -> "files matching '$normalizedQuery'"
                else -> "documents or files"
            }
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
