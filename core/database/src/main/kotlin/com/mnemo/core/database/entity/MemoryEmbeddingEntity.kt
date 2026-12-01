package com.mnemo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mnemo.core.model.MemoryEmbedding
import java.nio.ByteBuffer
import java.nio.ByteOrder

@Entity(
    tableName = "memory_embeddings",
    indices = [
        Index(value = ["memory_id"]),
        Index(value = ["model_version"])
    ]
)
data class MemoryEmbeddingEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "memory_id")
    val memoryId: String,

    @ColumnInfo(name = "chunk_index")
    val chunkIndex: Int,

    @ColumnInfo(name = "chunk_text")
    val chunkText: String,

    @ColumnInfo(name = "vector_blob", typeAffinity = ColumnInfo.BLOB)
    val vectorBlob: ByteArray,

    @ColumnInfo(name = "model_version")
    val modelVersion: String,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toDomainModel(): MemoryEmbedding {
        return MemoryEmbedding(
            id = id,
            memoryId = memoryId,
            chunkIndex = chunkIndex,
            chunkText = chunkText,
            vector = bytesToFloats(vectorBlob),
            modelVersion = modelVersion,
            updatedAt = updatedAt
        )
    }

    companion object {
        fun fromDomainModel(item: MemoryEmbedding): MemoryEmbeddingEntity {
            return MemoryEmbeddingEntity(
                id = item.id,
                memoryId = item.memoryId,
                chunkIndex = item.chunkIndex,
                chunkText = item.chunkText,
                vectorBlob = floatsToBytes(item.vector),
                modelVersion = item.modelVersion,
                updatedAt = item.updatedAt
            )
        }

        fun floatsToBytes(values: FloatArray): ByteArray {
            val buffer = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (v in values) buffer.putFloat(v)
            return buffer.array()
        }

        fun bytesToFloats(bytes: ByteArray): FloatArray {
            val count = bytes.size / 4
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            return FloatArray(count) { buffer.float }
        }
    }
}
