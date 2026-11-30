package com.mnemo.connectors.files

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.FilesConnector
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Concrete local file discovery and document search connector.
 * Searches MediaStore external files (e.g. PDFs, documents) and the public Downloads folder
 * with zero network transmission.
 */
class AndroidFilesConnector(
    private val context: Context
) : FilesConnector {

    private val dateFormat = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())

    override suspend fun hasPermission(): Boolean {
        // App-specific internal/external directories and MediaStore public files do not require
        // special permissions for read-only metadata lookups on Android 10+
        return true
    }

    override suspend fun searchFiles(query: String, extensions: List<String>?): List<MemoryItem> {
        val results = mutableListOf<MemoryItem>()
        val seenPaths = mutableSetOf<String>()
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

            if (effectiveExtensions != null && effectiveExtensions.isNotEmpty()) {
                val extClauses = effectiveExtensions.joinToString(" OR ") {
                    "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
                }
                selectionParts.add("($extClauses)")
                effectiveExtensions.forEach { selectionArgs.add("%.${it}") }
            }

            if (query.isNotBlank() && !query.equals("pdf", ignoreCase = true) && !query.equals("files", ignoreCase = true)) {
                selectionParts.add("${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?")
                selectionArgs.add("%$query%")
            }

            val selection = if (selectionParts.isNotEmpty()) selectionParts.joinToString(" AND ") else null
            val args = if (selectionArgs.isNotEmpty()) selectionArgs.toTypedArray() else null

            val cursor = context.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                projection,
                selection,
                args,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC LIMIT 40"
            )

            cursor?.use {
                val idIdx = it.getColumnIndex(MediaStore.Files.FileColumns._ID)
                val nameIdx = it.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeIdx = it.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val dateIdx = it.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val mimeIdx = it.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)

                while (it.moveToNext()) {
                    val id = if (idIdx >= 0) it.getLong(idIdx) else 0L
                    val name = if (nameIdx >= 0) it.getString(nameIdx) ?: "Document" else "Document"
                    val size = if (sizeIdx >= 0) it.getLong(sizeIdx) else 0L
                    val dateModified = if (dateIdx >= 0) it.getLong(dateIdx) * 1000L else 0L
                    val mime = if (mimeIdx >= 0) it.getString(mimeIdx) ?: "" else ""

                    val uriString = "${MediaStore.Files.getContentUri("external")}/$id"
                    if (seenPaths.add(name.lowercase(Locale.ROOT))) {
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
                                sourceUri = uriString
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            // MediaStore query error fallback
        }

        // 2. Query file directories (Downloads, external files dir)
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
                        if (seenPaths.add(key)) {
                            val formattedSize = formatFileSize(file.length())
                            val formattedDate = dateFormat.format(Date(file.lastModified()))
                            results.add(
                                MemoryItem(
                                    id = "file_${file.name.hashCode()}",
                                    sourceType = DataSourceType.FILE,
                                    title = file.name,
                                    content = "File: ${file.name} | Size: $formattedSize | Modified: $formattedDate | Path: ${file.parent}",
                                    timestamp = file.lastModified(),
                                    sourceUri = "file://${file.absolutePath}"
                                )
                            )
                        }
                    }
                }
            }
        }

        return results
    }

    private fun matchesFilter(file: File, query: String, extensions: List<String>?): Boolean {
        if (!file.isFile) return false
        val cleanQuery = query.removePrefix("find").removePrefix("my").removePrefix("downloaded").trim()
        val matchesName = cleanQuery.isBlank() ||
                cleanQuery.equals("pdf", ignoreCase = true) ||
                cleanQuery.equals("files", ignoreCase = true) ||
                file.name.contains(cleanQuery, ignoreCase = true)
        val matchesExt = extensions == null || extensions.any { file.extension.equals(it, ignoreCase = true) }
        return matchesName && matchesExt
    }

    private fun formatFileSize(bytes: Long): String {
        return when {
            bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024 * 1024))
            bytes >= 1024 -> String.format(Locale.US, "%d KB", bytes / 1024)
            bytes > 0 -> "$bytes B"
            else -> "0 B"
        }
    }
}
