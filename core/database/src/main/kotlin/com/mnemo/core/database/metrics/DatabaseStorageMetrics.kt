package com.mnemo.core.database.metrics

import android.content.Context
import android.os.StatFs
import com.mnemo.core.database.MnemoDatabase
import com.mnemo.core.database.PrivateVaultDatabase
import java.io.File

data class StorageMetricsSnapshot(
    val generalDbBytes: Long,
    val privateVaultDbBytes: Long,
    val voskModelBytes: Long,
    val cacheBytes: Long,
    val embeddingRowCount: Int,
    val generalMemoryCount: Int,
    val privateVaultCount: Int,
    val cloudEligibleApprovedCount: Int,
    val availableDeviceStorageBytes: Long,
    val isLowStorage: Boolean,
    val archivedCloudBytes: Long = 0L,
    val reclaimedLocalBytes: Long = 0L,
    val archivedCloudCount: Int = 0,
    val pendingCloudUploadCount: Int = 0
) {
    val totalMnemoBytes: Long
        get() = generalDbBytes + privateVaultDbBytes + voskModelBytes + cacheBytes
}

/**
 * Measures actual on-disk SQLCipher DB, WAL/SHM, offline Vosk acoustic model,
 * and temporary cache footprint plus real available device storage.
 */
object DatabaseStorageMetrics {

    const val LOW_STORAGE_THRESHOLD_BYTES = 250L * 1024L * 1024L

    fun collectDiskBytes(
        context: Context,
        generalMemoryCount: Int = 0,
        privateVaultCount: Int = 0,
        embeddingRowCount: Int = 0,
        cloudEligibleApprovedCount: Int = 0,
        archivedCloudBytes: Long = 0L,
        reclaimedLocalBytes: Long = 0L,
        archivedCloudCount: Int = 0,
        pendingCloudUploadCount: Int = 0
    ): StorageMetricsSnapshot {
        val generalBytes = measureDbBundle(context, MnemoDatabase.DATABASE_NAME)
        val vaultBytes = measureDbBundle(context, PrivateVaultDatabase.DATABASE_NAME)
        val voskDir = File(context.filesDir, "model-en-us")
        val voskBytes = dirSize(voskDir)
        val cacheBytes = dirSize(context.cacheDir)
        val availableBytes = queryAvailableBytes(context)

        return StorageMetricsSnapshot(
            generalDbBytes = generalBytes,
            privateVaultDbBytes = vaultBytes,
            voskModelBytes = voskBytes,
            cacheBytes = cacheBytes,
            embeddingRowCount = embeddingRowCount,
            generalMemoryCount = generalMemoryCount,
            privateVaultCount = privateVaultCount,
            cloudEligibleApprovedCount = cloudEligibleApprovedCount,
            availableDeviceStorageBytes = availableBytes,
            isLowStorage = availableBytes in 1 until LOW_STORAGE_THRESHOLD_BYTES,
            archivedCloudBytes = archivedCloudBytes,
            reclaimedLocalBytes = reclaimedLocalBytes,
            archivedCloudCount = archivedCloudCount,
            pendingCloudUploadCount = pendingCloudUploadCount
        )
    }

    private fun measureDbBundle(context: Context, dbName: String): Long {
        val dbFile = context.getDatabasePath(dbName)
        val parent = dbFile.parentFile ?: return if (dbFile.exists()) dbFile.length() else 0L
        return listOf(
            dbFile,
            File(parent, "$dbName-wal"),
            File(parent, "$dbName-shm")
        ).sumOf { if (it.exists()) it.length() else 0L }
    }

    private fun dirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        var total = 0L
        dir.listFiles()?.forEach { child ->
            total += if (child.isDirectory) dirSize(child) else child.length()
        }
        return total
    }

    private fun queryAvailableBytes(context: Context): Long {
        return try {
            val stat = StatFs(context.filesDir.absolutePath)
            stat.availableBlocksLong * stat.blockSizeLong
        } catch (_: Exception) {
            0L
        }
    }
}
