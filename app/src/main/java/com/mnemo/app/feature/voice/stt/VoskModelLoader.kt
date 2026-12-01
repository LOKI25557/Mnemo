package com.mnemo.app.feature.voice.stt

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.vosk.Model
import java.io.File
import java.io.IOException

/**
 * Manages discovery, atomic unpacking, validation, and loading of local on-device Vosk acoustic models.
 * Completely offline — zero network downloads or cloud dependencies.
 */
class VoskModelLoader(private val context: Context) {

    enum class ModelLoadState {
        NOT_LOADED,
        EXTRACTING,
        READY,
        ERROR
    }

    private val loadMutex = Mutex()

    @Volatile
    private var cachedModel: Model? = null

    private val _loadState = MutableStateFlow(ModelLoadState.NOT_LOADED)
    val loadState: StateFlow<ModelLoadState> = _loadState.asStateFlow()

    private val _extractionProgress = MutableStateFlow(0f)
    val extractionProgress: StateFlow<Float> = _extractionProgress.asStateFlow()

    /**
     * Checks if a valid Vosk model directory is present on device or bundled in assets.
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
     * Caches the loaded model to prevent redundant re-initialization and uses a mutex
     * to prevent concurrent extractions.
     */
    suspend fun loadModel(): Model = withContext(Dispatchers.IO) {
        cachedModel?.let {
            _loadState.value = ModelLoadState.READY
            return@withContext it
        }

        loadMutex.withLock {
            cachedModel?.let {
                _loadState.value = ModelLoadState.READY
                return@withContext it
            }

            try {
                // 1. Check existing unpacked directory in internal/external storage
                val existingDir = findModelDirectory()
                if (existingDir != null && isValidModelDirectory(existingDir)) {
                    _extractionProgress.value = 1f
                    val model = Model(existingDir.absolutePath)
                    cachedModel = model
                    _loadState.value = ModelLoadState.READY
                    return@withContext model
                }

                // 2. Check if a model exists in APK assets to unpack atomically
                if (hasAssetModel()) {
                    _loadState.value = ModelLoadState.EXTRACTING
                    _extractionProgress.value = 0.02f
                    val assetName = resolveAssetModelName()
                    val modelPath = copyAssetFolderToInternal(assetName).getOrThrow()
                    _extractionProgress.value = 0.95f
                    val model = Model(modelPath)
                    cachedModel = model
                    _extractionProgress.value = 1f
                    _loadState.value = ModelLoadState.READY
                    return@withContext model
                }

                val expectedPath = File(context.filesDir, DEFAULT_MODEL_DIR_NAME).absolutePath
                throw IllegalStateException(
                    "Offline Vosk speech model not found.\n" +
                    "Please place an unpacked Vosk model (e.g. 'vosk-model-small-en-us') into:\n" +
                    "$expectedPath\n" +
                    "or bundle it in the app assets as '$ASSET_MODEL_NAME'."
                )
            } catch (e: Exception) {
                _loadState.value = ModelLoadState.ERROR
                throw e
            }
        }
    }

    /**
     * Releases cached model memory if needed.
     */
    fun release() {
        try {
            cachedModel?.close()
        } catch (_: Exception) {
        }
        cachedModel = null
        _extractionProgress.value = 0f
        _loadState.value = ModelLoadState.NOT_LOADED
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

    /**
     * Validates that [dir] contains the essential Vosk acoustic, config, graph, and ivector files.
     * Prevents incomplete or interrupted extractions from being treated as valid.
     */
    internal fun isValidModelDirectory(dir: File): Boolean {
        if (!dir.exists() || !dir.isDirectory) return false

        val hasAcousticModel = File(dir, "am/final.mdl").let { it.isFile && it.length() > 0L }
        val hasConfig = File(dir, "conf/mfcc.conf").let { it.isFile && it.length() > 0L } ||
            File(dir, "conf/model.conf").let { it.isFile && it.length() > 0L }
        val hasGraph = File(dir, "graph").let { it.isDirectory && (it.list()?.isNotEmpty() == true) }
        val hasIvector = File(dir, "ivector").let { it.isDirectory && (it.list()?.isNotEmpty() == true) }

        return hasAcousticModel && hasConfig && hasGraph && hasIvector
    }

    private fun hasAssetModel(): Boolean {
        return try {
            val rootAssets = context.assets.list("") ?: return false
            val candidate = when {
                rootAssets.contains(ASSET_MODEL_NAME) -> ASSET_MODEL_NAME
                rootAssets.contains("model") -> "model"
                else -> return false
            }
            val subItems = context.assets.list(candidate) ?: return false
            subItems.contains("am") && subItems.contains("conf")
        } catch (_: Exception) {
            false
        }
    }

    private fun resolveAssetModelName(): String {
        val rootAssets = context.assets.list("") ?: emptyArray()
        return if (rootAssets.contains(ASSET_MODEL_NAME)) ASSET_MODEL_NAME else "model"
    }

    /**
     * Atomically copies an asset folder (containing the Vosk model) into internal storage
     * via a staging directory so interrupted copies never leave a half-written model directory.
     */
    private fun copyAssetFolderToInternal(assetFolder: String): Result<String> {
        val destDir = File(context.filesDir, DEFAULT_MODEL_DIR_NAME)
        val tempDir = File(context.filesDir, "${DEFAULT_MODEL_DIR_NAME}_tmp")

        return try {
            if (destDir.exists() && isValidModelDirectory(destDir)) {
                return Result.success(destDir.absolutePath)
            }

            if (tempDir.exists()) tempDir.deleteRecursively()
            if (destDir.exists()) destDir.deleteRecursively()

            if (!tempDir.mkdirs()) {
                return Result.failure(IOException("Unable to create staging directory: ${tempDir.absolutePath}"))
            }

            val totalFiles = countAssetFiles(assetFolder).coerceAtLeast(1)
            val copiedCounter = intArrayOf(0)
            copyAssetRecursively(assetFolder, tempDir, totalFiles, copiedCounter)

            if (!isValidModelDirectory(tempDir)) {
                tempDir.deleteRecursively()
                return Result.failure(
                    IllegalStateException("Extracted Vosk model in assets/$assetFolder is incomplete or invalid.")
                )
            }

            if (!tempDir.renameTo(destDir)) {
                tempDir.copyRecursively(destDir, overwrite = true)
                tempDir.deleteRecursively()
            }

            if (isValidModelDirectory(destDir)) {
                Result.success(destDir.absolutePath)
            } else {
                destDir.deleteRecursively()
                Result.failure(IllegalStateException("Extracted Vosk model validation failed at ${destDir.absolutePath}"))
            }
        } catch (ex: Exception) {
            tempDir.deleteRecursively()
            Result.failure(ex)
        }
    }

    private fun countAssetFiles(assetPath: String): Int {
        val assets = context.assets.list(assetPath) ?: return 0
        var count = 0
        for (item in assets) {
            val fullAssetPath = if (assetPath.isEmpty()) item else "$assetPath/$item"
            val subAssets = context.assets.list(fullAssetPath)
            count += if (subAssets.isNullOrEmpty()) 1 else countAssetFiles(fullAssetPath)
        }
        return count
    }

    private fun copyAssetRecursively(
        assetPath: String,
        destDir: File,
        totalFiles: Int,
        copiedCounter: IntArray
    ) {
        val assets = context.assets.list(assetPath) ?: return
        for (item in assets) {
            val fullAssetPath = if (assetPath.isEmpty()) item else "$assetPath/$item"
            val subAssets = context.assets.list(fullAssetPath)
            if (subAssets.isNullOrEmpty()) {
                context.assets.open(fullAssetPath).use { input ->
                    val outFile = File(destDir, item)
                    outFile.outputStream().use { output ->
                        input.copyTo(output, bufferSize = DEFAULT_BUFFER_SIZE)
                    }
                }
                copiedCounter[0] += 1
                _extractionProgress.value = (copiedCounter[0].toFloat() / totalFiles.toFloat()).coerceIn(0.05f, 0.92f)
            } else {
                val subDir = File(destDir, item)
                if (!subDir.exists() && !subDir.mkdirs()) {
                    throw IOException("Failed to create model subdirectory: ${subDir.absolutePath}")
                }
                copyAssetRecursively(fullAssetPath, subDir, totalFiles, copiedCounter)
            }
        }
    }

    companion object {
        const val DEFAULT_MODEL_DIR_NAME = "vosk-model"
        const val ASSET_MODEL_NAME = "model-en-us"
        const val SAMPLE_RATE = 16000.0f
    }
}
