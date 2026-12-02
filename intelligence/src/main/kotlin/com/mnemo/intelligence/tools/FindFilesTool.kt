package com.mnemo.intelligence.tools

import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.ToolParameter
import com.mnemo.core.model.connector.FilesConnector
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.core.model.tool.MnemoTool
import com.mnemo.intelligence.matching.FuzzyMatchEngine
import java.util.Locale

/**
 * Tool for finding local documents, imported SAF PDFs/folders, downloaded files, and file memories.
 * Uses multi-token matching and fuzzy similarity so related documents are returned together.
 * Operates completely offline with zero network transmission.
 */
class FindFilesTool(
    private val filesConnector: FilesConnector,
    private val memoryRepository: MemoryRepository? = null,
    private val fuzzyMatchEngine: FuzzyMatchEngine = FuzzyMatchEngine()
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
        val genericWords = setOf(
            "file", "files", "document", "documents", "doc", "docs", "folder", "folders",
            "imported", "all", "my", "find", "show", "fetch", "search", "similar", "to", "like"
        )
        val tokens = rawQuery.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}_]+"))
            .filter { it.isNotBlank() && it !in genericWords }
            .distinct()
        val normalizedQuery = tokens.joinToString(" ")
        val extension = arguments["extension"]
        val extensions = if (!extension.isNullOrBlank()) listOf(extension) else null

        val storedDocs: List<MemoryItem> = if (memoryRepository != null) {
            val allStored = memoryRepository.getBySource(DataSourceType.FILE, limit = 250)
            val extFiltered = allStored.filter { item ->
                extension.isNullOrBlank() ||
                    item.title.endsWith(".$extension", ignoreCase = true) ||
                    item.metadata["extension"].equals(extension, ignoreCase = true)
            }
            if (normalizedQuery.isBlank()) {
                extFiltered
            } else {
                val tokenHits = extFiltered.filter { item ->
                    tokens.any { tok ->
                        item.title.contains(tok, ignoreCase = true) ||
                            item.content.contains(tok, ignoreCase = true)
                    }
                }
                val fuzzyHits = fuzzyMatchEngine.matchAndRankMultiField(
                    query = normalizedQuery,
                    items = extFiltered,
                    minScoreThreshold = 0.48f,
                    fieldSelectors = mapOf("title" to { it.title }, "content" to { it.content })
                ).map { it.item }
                (tokenHits + fuzzyHits).distinctBy { it.id }
            }
        } else {
            emptyList()
        }

        val connectorFilesDirect = filesConnector.searchFiles(normalizedQuery, extensions)
        val connectorFiles = if (connectorFilesDirect.isEmpty() && tokens.size > 1) {
            tokens.take(3).flatMap { tok -> filesConnector.searchFiles(tok, extensions) }
        } else if (connectorFilesDirect.isEmpty() && normalizedQuery.isNotBlank()) {
            // Pull broader extension-filtered list cleanly and score via fuzzy similarity
            val broad = filesConnector.searchFiles("", extensions)
            fuzzyMatchEngine.matchAndRankMultiField(
                query = normalizedQuery,
                items = broad,
                minScoreThreshold = 0.48f,
                fieldSelectors = mapOf("title" to { it.title }, "content" to { it.content })
            ).map { it.item }
        } else {
            connectorFilesDirect
        }

        val files = (storedDocs + connectorFiles)
            .distinctBy { it.sourceUri.ifBlank { it.id } }
            .sortedByDescending { it.timestamp }
            .take(15)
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
            append("Found ${files.size} matching & similar document(s):\n\n")
            files.take(8).forEachIndexed { index, file ->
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
