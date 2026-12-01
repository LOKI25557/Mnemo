package com.mnemo.core.model

/**
 * Local vector embedding for a chunk of a [MemoryItem].
 */
data class MemoryEmbedding(
    val id: String,
    val memoryId: String,
    val chunkIndex: Int,
    val chunkText: String,
    val vector: FloatArray,
    val modelVersion: String,
    val updatedAt: Long = System.currentTimeMillis()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MemoryEmbedding) return false
        return id == other.id &&
            memoryId == other.memoryId &&
            chunkIndex == other.chunkIndex &&
            chunkText == other.chunkText &&
            vector.contentEquals(other.vector) &&
            modelVersion == other.modelVersion
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + memoryId.hashCode()
        result = 31 * result + chunkIndex
        result = 31 * result + chunkText.hashCode()
        result = 31 * result + vector.contentHashCode()
        result = 31 * result + modelVersion.hashCode()
        return result
    }
}
