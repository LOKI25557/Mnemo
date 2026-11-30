package com.mnemo.app.feature.voice.stt

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.vosk.Model
import org.vosk.android.StorageService
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Manages discovery, unpacking, and loading of local on-device Vosk acoustic models.
 * Completely offline — zero network downloads or cloud dependencies.
 */
class VoskModelLoader(private val context: Context) {

    @Volatile
    private var cachedModel: Model? = null

    /**
     * Checks if a valid Vosk model directory is present on device.
     */
    fun isModelAvailable(): Boolean {
        if (cachedModel != null) return true
        val candidatePath = findModelDirectory()
        return candidatePath != null || hasAssetModel()
    }

    /**
     * Returns the absolute path of the detected model directory, or null if not yet present.
     */
    fun getDetectedModelPath(): String? {
        return findModelDirectory()?.absolutePath
    }

    /**
     * Loads the Vosk [Model] asynchronously on Dispatchers.IO.
     * Caches the loaded model to prevent redundant re-initialization.
     */
    suspend fun loadModel(): Model = withContext(Dispatchers.IO) {
        cachedModel?.let { return@withContext it }

        // 1. Check existing unpacked directory in internal/external storage
        val existingDir = findModelDirectory()
        if (existingDir != null && isValidModelDirectory(existingDir)) {
            val model = Model(existingDir.absolutePath)
            cachedModel = model
            return@withContext model
        }

        // 2. Check if a model exists in APK assets to unpack
        if (hasAssetModel()) {
            val unpackedModel = unpackFromAssets()
            cachedModel = unpackedModel
            return@withContext unpackedModel
        }

        val expectedPath = File(context.filesDir, DEFAULT_MODEL_DIR_NAME).absolutePath
        throw IllegalStateException(
            "Offline Vosk speech model not found.\n" +
            "Please place an unpacked Vosk model (e.g. 'vosk-model-small-en-us') into:\n" +
            "$expectedPath\n" +
            "or bundle it in the app assets as 'model-en-us'."
        )
    }

    /**
     * Releases cached model memory if needed.
     */
    fun release() {
        cachedModel = null
    }

    private fun findModelDirectory(): File? {
        val candidates = listOf(
            File(context.filesDir, DEFAULT_MODEL_DIR_NAME),
            File(context.filesDir, "model"),
            File(context.filesDir, "vosk-model-small-en-us"),
            File(context.getExternalFilesDir(null), DEFAULT_MODEL_DIR_NAME),
            File(context.getExternalFilesDir(null), "vosk-model")
        )

        return candidates.firstOrNull { isValidModelDirectory(it) }
    }

    private fun isValidModelDirectory(dir: File): Boolean {
        if (!dir.exists() || !dir.isDirectory) return false
        // Vosk models contain files like mfcc.conf, am/final.mdl, or model.conf
        val files = dir.list() ?: return false
        return files.any { it.contains("conf", ignoreCase = true) || it.contains("am", ignoreCase = true) || it.contains("HCLG", ignoreCase = true) || it.contains("model", ignoreCase = true) }
    }

    private fun hasAssetModel(): Boolean {
        return try {
            val assets = context.assets.list("") ?: return false
            assets.contains(ASSET_MODEL_NAME) || assets.contains("model")
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun unpackFromAssets(): Model = suspendCancellableCoroutine { cont ->
        val assetName = if (context.assets.list("")?.contains(ASSET_MODEL_NAME) == true) {
            ASSET_MODEL_NAME
        } else {
            "model"
        }

        StorageService.unpack(
            context,
            assetName,
            DEFAULT_MODEL_DIR_NAME,
            { model ->
                if (cont.isActive) cont.resume(model)
            },
            { exception ->
                if (cont.isActive) cont.resumeWithException(exception)
            }
        )
    }

    companion object {
        const val DEFAULT_MODEL_DIR_NAME = "vosk-model"
        const val ASSET_MODEL_NAME = "model-en-us"
        const val SAMPLE_RATE = 16000.0f
    }
}
