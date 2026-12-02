package com.mnemo.connectors.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.FilesConnector
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Concrete local file discovery, Storage Access Framework (SAF) document ingestion,
 * and on-device PDF/TXT text extraction connector.
 */
class AndroidFilesConnector(
    private val context: Context
) : FilesConnector {

    private val dateFormat = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
    private val pdfInitialized = AtomicBoolean(false)

    override suspend fun hasPermission(): Boolean = true

    override suspend fun searchFiles(query: String, extensions: List<String>?): List<MemoryItem> {
        val results = mutableListOf<MemoryItem>()
        val seenKeys = mutableSetOf<String>()
        val effectiveExtensions = extensions ?: if (query.contains("pdf", ignoreCase = true)) listOf("pdf") else null

        // 1. Query MediaStore files (Downloads, Documents, etc.)
        try {
            val projection = arrayOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.MIME_TYPE
            )

            val selectionParts = mutableListOf<String>()
            val selectionArgs = mutableListOf<String>()

            if (!effectiveExtensions.isNullOrEmpty()) {
                val extClauses = effectiveExtensions.joinToString(" OR ") {
                    "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
                }
                selectionParts.add("($extClauses)")
                effectiveExtensions.forEach { selectionArgs.add("%.$it") }
            }

            val keywordTokens = cleanSearchTokens(query)
            if (keywordTokens.isNotEmpty()) {
                val kwClauses = keywordTokens.take(4).joinToString(" OR ") {
                    "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
                }
                selectionParts.add("($kwClauses)")
                keywordTokens.take(4).forEach { selectionArgs.add("%$it%") }
            }

            val selection = if (selectionParts.isNotEmpty()) selectionParts.joinToString(" AND ") else null
            val args = if (selectionArgs.isNotEmpty()) selectionArgs.toTypedArray() else null

            val cursor = context.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                projection,
                selection,
                args,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )

            cursor?.use {
                val idIdx = it.getColumnIndex(MediaStore.Files.FileColumns._ID)
                val nameIdx = it.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeIdx = it.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val dateIdx = it.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val mimeIdx = it.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)

                while (it.moveToNext() && results.size < 40) {
                    val id = if (idIdx >= 0) it.getLong(idIdx) else 0L
                    val name = if (nameIdx >= 0) it.getString(nameIdx) ?: "Document" else "Document"
                    val size = if (sizeIdx >= 0) it.getLong(sizeIdx) else 0L
                    val dateModified = if (dateIdx >= 0) it.getLong(dateIdx) * 1000L else 0L
                    val mime = if (mimeIdx >= 0) it.getString(mimeIdx) ?: "" else ""

                    val uriString = "${MediaStore.Files.getContentUri("external")}/$id"
                    if (seenKeys.add(name.lowercase(Locale.ROOT))) {
                        val formattedSize = formatFileSize(size)
                        val formattedDate = if (dateModified > 0) dateFormat.format(Date(dateModified)) else "Recent"
                        val contentDetails = "Document: $name | Size: $formattedSize | Modified: $formattedDate | Type: ${mime.ifBlank { "File" }}"

                        results.add(
                            MemoryItem(
                                id = "mediastore_file_$id",
                                sourceType = DataSourceType.FILE,
                                title = name,
                                content = contentDetails,
                                timestamp = dateModified,
                                sourceUri = uriString,
                                metadata = mapOf("mime" to mime, "sizeBytes" to size.toString())
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {}

        // 2. Query public Downloads, Documents, and app external files dir
        val searchDirs = listOfNotNull(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
            context.getExternalFilesDir(null)
        )

        for (dir in searchDirs) {
            if (dir.exists() && dir.isDirectory) {
                dir.listFiles()?.forEach { file ->
                    if (matchesFilter(file, query, effectiveExtensions)) {
                        val key = file.name.lowercase(Locale.ROOT)
                        if (seenKeys.add(key)) {
                            val extracted = extractTextFromFile(file)
                            val formattedSize = formatFileSize(file.length())
                            val formattedDate = dateFormat.format(Date(file.lastModified()))
                            val summary = if (extracted.isNotBlank()) {
                                "${extracted.take(400)}\n\n(Size: $formattedSize | Modified: $formattedDate)"
                            } else {
                                "File: ${file.name} | Size: $formattedSize | Modified: $formattedDate | Path: ${file.parent}"
                            }
                            results.add(
                                MemoryItem(
                                    id = "file_${file.absolutePath.hashCode()}",
                                    sourceType = DataSourceType.FILE,
                                    title = file.name,
                                    content = summary,
                                    timestamp = file.lastModified(),
                                    sourceUri = Uri.fromFile(file).toString(),
                                    metadata = mapOf("path" to file.absolutePath)
                                )
                            )
                        }
                    }
                }
            }
        }

        return results
    }

    /**
     * Ingests a user-selected Storage Access Framework document URI and extracts readable text.
     */
    suspend fun ingestDocumentUri(
        uri: Uri,
        persistPermission: Boolean = true
    ): MemoryItem? {
        if (persistPermission) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}
        }

        val docMeta = queryOpenableMetadata(uri) ?: return null
        val extension = docMeta.displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val extractedText = extractTextFromUri(uri, extension, docMeta.mimeType)
        val normalizedBody = if (extractedText.isNotBlank()) {
            extractedText
        } else {
            "Document: ${docMeta.displayName} | Type: ${docMeta.mimeType.ifBlank { extension }} | Size: ${formatFileSize(docMeta.sizeBytes)}"
        }

        val sha256 = FileContentUtils.computeSha256("${docMeta.displayName}|$normalizedBody")
        return MemoryItem(
            id = "saf_doc_${sha256.take(24)}",
            sourceType = DataSourceType.FILE,
            title = docMeta.displayName,
            content = normalizedBody,
            timestamp = System.currentTimeMillis(),
            sourceUri = uri.toString(),
            metadata = mapOf(
                "mime" to docMeta.mimeType,
                "sizeBytes" to docMeta.sizeBytes.toString(),
                "sha256" to sha256,
                "extension" to extension,
                "uri" to uri.toString()
            )
        )
    }

    /**
     * Traverses a user-granted SAF folder tree URI and ingests supported text/PDF files.
     */
    suspend fun ingestTreeUri(
        treeUri: Uri,
        maxFiles: Int = 50
    ): List<MemoryItem> {
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {}

        val items = mutableListOf<MemoryItem>()
        val childrenUri = try {
            DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri)
            )
        } catch (_: Exception) {
            return emptyList()
        }

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )

        try {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)

                while (cursor.moveToNext() && items.size < maxFiles) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) ?: continue else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "Document" else "Document"
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "" else ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue

                    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    if (FileContentUtils.isSupportedTextExtension(ext) || FileContentUtils.isPdfExtension(ext, mime)) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        ingestDocumentUri(docUri, persistPermission = false)?.let { items.add(it) }
                    }
                }
            }
        } catch (_: Exception) {}

        return items
    }

    fun isUriAccessible(uriString: String): Boolean {
        return try {
            val uri = Uri.parse(uriString)
            context.contentResolver.openInputStream(uri)?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }

    fun findInaccessibleUris(uriStrings: List<String>): List<String> {
        return uriStrings.filter { !isUriAccessible(it) }
    }

    private fun ensurePdfBoxInitialized() {
        if (pdfInitialized.compareAndSet(false, true)) {
            try {
                PDFBoxResourceLoader.init(context.applicationContext)
            } catch (_: Exception) {
                pdfInitialized.set(false)
            }
        }
    }

    private fun extractTextFromUri(uri: Uri, extension: String, mimeType: String): String {
        return when {
            FileContentUtils.isPdfExtension(extension, mimeType) -> extractPdfText {
                context.contentResolver.openInputStream(uri)
            }
            FileContentUtils.isSupportedTextExtension(extension) || mimeType.startsWith("text/") -> {
                try {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                        FileContentUtils.normalizeExtractedText(reader.readText())
                    }.orEmpty()
                } catch (_: Exception) {
                    ""
                }
            }
            else -> ""
        }
    }

    private fun extractTextFromFile(file: File): String {
        val ext = file.extension.lowercase(Locale.ROOT)
        return when {
            ext == "pdf" -> extractPdfText { file.inputStream() }
            FileContentUtils.isSupportedTextExtension(ext) -> {
                try {
                    if (file.length() <= 512 * 1024) {
                        FileContentUtils.normalizeExtractedText(file.readText())
                    } else {
                        ""
                    }
                } catch (_: Exception) {
                    ""
                }
            }
            else -> ""
        }
    }

    private fun extractPdfText(openStream: () -> java.io.InputStream?): String {
        ensurePdfBoxInitialized()
        return try {
            openStream()?.use { stream ->
                PDDocument.load(stream).use { doc ->
                    val stripper = PDFTextStripper().apply {
                        startPage = 1
                        endPage = minOf(doc.numberOfPages, 25)
                    }
                    FileContentUtils.normalizeExtractedText(stripper.getText(doc))
                }
            }.orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    private fun queryOpenableMetadata(uri: Uri): OpenableDocMeta? {
        val mime = context.contentResolver.getType(uri) ?: ""
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "Document"
        var size = 0L
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                            name = cursor.getString(nameIdx) ?: name
                        }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            size = cursor.getLong(sizeIdx)
                        }
                    }
                }
        } catch (_: Exception) {
            // Fall back to URI segment/default metadata instead of aborting import
        }
        return OpenableDocMeta(displayName = name, mimeType = mime, sizeBytes = size)
    }

    private fun matchesFilter(file: File, query: String, extensions: List<String>?): Boolean {
        if (!file.isFile) return false
        val keywordTokens = cleanSearchTokens(query)
        val matchesName = keywordTokens.isEmpty() ||
            keywordTokens.any { tok -> file.name.contains(tok, ignoreCase = true) }
        val matchesExt = extensions == null || extensions.any { file.extension.equals(it, ignoreCase = true) }
        return matchesName && matchesExt
    }

    private fun cleanSearchTokens(query: String): List<String> {
        val stop = setOf("find", "show", "fetch", "search", "get", "my", "the", "a", "an", "downloaded", "imported", "file", "files", "document", "documents", "doc", "docs", "pdf", "folder", "folders")
        return query.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}_]+"))
            .map { it.trim() }
            .filter { it.length >= 2 && it !in stop }
            .distinct()
    }

    private fun formatFileSize(bytes: Long): String {
        return when {
            bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024 * 1024))
            bytes >= 1024 -> String.format(Locale.US, "%d KB", bytes / 1024)
            bytes > 0 -> "$bytes B"
            else -> "0 B"
        }
    }

    private data class OpenableDocMeta(
        val displayName: String,
        val mimeType: String,
        val sizeBytes: Long
    )
}
