package com.mnemo.connectors.files

import java.security.MessageDigest

/**
 * Pure text chunking, extension classification, and SHA-256 hashing helpers
 * shared across document indexing flows.
 */
object FileContentUtils {

    val SUPPORTED_TEXT_EXTENSIONS = setOf("txt", "md", "csv", "json", "log")
    val SUPPORTED_DOCUMENT_EXTENSIONS = SUPPORTED_TEXT_EXTENSIONS + "pdf"

    const val MAX_EXTRACTED_CHARS = 60_000

    fun isSupportedTextExtension(extension: String): Boolean {
        return SUPPORTED_TEXT_EXTENSIONS.contains(extension.lowercase().trimStart('.'))
    }

    fun isPdfExtension(extension: String, mimeType: String?): Boolean {
        return extension.equals("pdf", ignoreCase = true) ||
            mimeType.equals("application/pdf", ignoreCase = true)
    }

    fun normalizeExtractedText(raw: String, maxChars: Int = MAX_EXTRACTED_CHARS): String {
        val cleaned = raw
            .replace("\r\n", "\n")
            .replace(Regex("[ \t]{2,}"), " ")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
        return if (cleaned.length <= maxChars) cleaned else cleaned.take(maxChars)
    }

    fun computeSha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun computeSha256(text: String): String {
        return computeSha256(text.toByteArray(Charsets.UTF_8))
    }
}
