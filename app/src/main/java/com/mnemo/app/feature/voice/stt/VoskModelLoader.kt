package com.mnemo.app.feature.voice.stt

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.vosk.Model
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * Manages discovery, atomic unpacking, validation, and loading of local on-device Vosk acoustic models.
 * Prioritizes Indian English (`vosk-model-small-en-in-0.4`, ~36 MB) when available locally as a bundled
 * or optional offline language pack, falling back cleanly to the bundled US English model (`model-en-us`).
 * Completely offline — zero mandatory network downloads or cloud dependencies.
 */
class VoskModelLoader(private val context: Context) {

    enum class ModelLoadState {
        NOT_LOADED,
        EXTRACTING,
        READY,
        ERROR
    }

    enum class OfflineModelProfile(val displayName: String) {
        INDIAN_ENGLISH("Indian English (en-IN)"),
        US_ENGLISH("US English (en-US)"),
        CUSTOM_EXTERNAL("Custom Offline Model")
    }

    data class LoadedModelInfo(
        val directoryPath: String,
        val modelId: String,
        val profile: OfflineModelProfile,
        val sizeBytes: Long,
        val hasIndianEnglishPack: Boolean,
        val hasPlainWordsTable: Boolean
    )

    private val loadMutex = Mutex()

    @Volatile
    private var cachedModel: Model? = null

    @Volatile
    private var cachedVocabularyWords: Set<String>? = null

    private val _loadState = MutableStateFlow(ModelLoadState.NOT_LOADED)
    val loadState: StateFlow<ModelLoadState> = _loadState.asStateFlow()

    private val _extractionProgress = MutableStateFlow(0f)
    val extractionProgress: StateFlow<Float> = _extractionProgress.asStateFlow()

    private val _loadedModelInfo = MutableStateFlow<LoadedModelInfo?>(null)
    val loadedModelInfo: StateFlow<LoadedModelInfo?> = _loadedModelInfo.asStateFlow()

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
     * Checks if an optional Indian English (`vosk-model-small-en-in-0.4`) pack is already installed locally.
     */
    fun isIndianEnglishPackInstalled(): Boolean {
        return listOfNotNull(
            File(context.filesDir, INDIAN_MODEL_DIR_NAME),
            context.getExternalFilesDir(null)?.let { File(it, INDIAN_MODEL_DIR_NAME) },
            File(context.filesDir, "vosk-model-small-en-in-0.4")
        ).any { isValidModelDirectory(it) } || hasSpecificAssetModel(ASSET_INDIAN_MODEL_NAME)
    }

    /**
     * Installs an optional offline Indian English (or custom Vosk) model pack from a local directory
     * into app internal storage without requiring internet connectivity.
     */
    suspend fun installOptionalOfflineModelPack(
        sourceDir: File,
        modelId: String = INDIAN_MODEL_DIR_NAME
    ): Result<LoadedModelInfo> = withContext(Dispatchers.IO) {
        loadMutex.withLock {
            try {
                if (!isValidModelDirectory(sourceDir)) {
                    return@withLock Result.failure(
                        IllegalArgumentException("Directory does not contain a valid Vosk model: ${sourceDir.absolutePath}")
                    )
                }
                val destDir = File(context.filesDir, INDIAN_MODEL_DIR_NAME)
                val tempDir = File(context.filesDir, "${INDIAN_MODEL_DIR_NAME}_tmp")
                if (tempDir.exists()) tempDir.deleteRecursively()
                sourceDir.copyRecursively(tempDir, overwrite = true)
                File(tempDir, MODEL_ID_MARKER_FILE).writeText(modelId)

                if (destDir.exists()) destDir.deleteRecursively()
                if (!tempDir.renameTo(destDir)) {
                    tempDir.copyRecursively(destDir, overwrite = true)
                    tempDir.deleteRecursively()
                }

                runCatching { cachedModel?.close() }
                cachedModel = null
                cachedVocabularyWords = null

                val info = buildModelInfo(destDir)
                _loadedModelInfo.value = info
                Result.success(info)
            } catch (ex: Exception) {
                Result.failure(ex)
            }
        }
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
                val assetName = if (hasAssetModel()) resolveAssetModelName() else null

                // 1. Prefer locally installed Indian English pack or valid non-stale model directory
                val existingDir = findModelDirectory(preferredAssetId = assetName)
                if (existingDir != null && isValidModelDirectory(existingDir)) {
                    _extractionProgress.value = 1f
                    val model = Model(existingDir.absolutePath)
                    cachedModel = model
                    cachedVocabularyWords = loadPlainWordsTable(existingDir)
                    _loadedModelInfo.value = buildModelInfo(existingDir)
                    _loadState.value = ModelLoadState.READY
                    return@withContext model
                }

                // 2. Unpack bundled asset model atomically (upgrading if asset model ID changed)
                if (assetName != null) {
                    _loadState.value = ModelLoadState.EXTRACTING
                    _extractionProgress.value = 0.02f
                    val modelPath = copyAssetFolderToInternal(assetName).getOrThrow()
                    val dir = File(modelPath)
                    _extractionProgress.value = 0.95f
                    val model = Model(modelPath)
                    cachedModel = model
                    cachedVocabularyWords = loadPlainWordsTable(dir)
                    _loadedModelInfo.value = buildModelInfo(dir)
                    _extractionProgress.value = 1f
                    _loadState.value = ModelLoadState.READY
                    return@withContext model
                }

                val expectedPath = File(context.filesDir, DEFAULT_MODEL_DIR_NAME).absolutePath
                throw IllegalStateException(
                    "Offline Vosk speech model not found.\n" +
                    "Please place an unpacked Vosk model (e.g. 'vosk-model-small-en-in-0.4') into:\n" +
                    "$expectedPath\n" +
                    "or bundle it in the app assets as '$ASSET_INDIAN_MODEL_NAME' / '$ASSET_MODEL_NAME'."
                )
            } catch (e: Exception) {
                _loadState.value = ModelLoadState.ERROR
                throw e
            }
        }
    }

    /**
     * Checks whether [word] exists in the loaded model's `graph/words.txt` or ASCII graph symbol table.
     * Returns null when no inspectable symbol table is available yet.
     */
    fun containsWordInVocabulary(word: String): Boolean? {
        val clean = word.trim().lowercase(Locale.ROOT)
        if (clean.isEmpty()) return false

        cachedVocabularyWords?.let { return clean in it }

        val dir = _loadedModelInfo.value?.directoryPath?.let { File(it) } ?: findModelDirectory() ?: return null
        val wordsTable = loadPlainWordsTable(dir)
        if (wordsTable != null) {
            cachedVocabularyWords = wordsTable
            return clean in wordsTable
        }

        // Fallback ASCII boundary scan on `graph/Gr.fst` symbol section when plain `words.txt` is omitted
        val grFst = File(dir, "graph/Gr.fst")
        if (!grFst.isFile || grFst.length() <= 0L) return null
        return runCatching {
            val needle = clean.toByteArray(Charsets.US_ASCII)
            grFst.inputStream().buffered(64 * 1024).use { stream ->
                val buf = ByteArray(128 * 1024)
                var prevTail = ByteArray(0)
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    val window = ByteArray(prevTail.size + read)
                    System.arraycopy(prevTail, 0, window, 0, prevTail.size)
                    System.arraycopy(buf, 0, window, prevTail.size, read)
                    if (containsAsciiToken(window, needle)) return@runCatching true
                    val tailLen = minOf(needle.size + 4, window.size)
                    prevTail = window.copyOfRange(window.size - tailLen, window.size)
                }
                false
            }
        }.getOrNull()
    }

    /**
     * Builds an optional Vosk JSON grammar strictly from phrases whose tokens exist in the loaded model's
     * vocabulary (plus `[unk]`). Never assumes OOV words can be newly learned purely from a grammar string.
     */
    fun buildVerifiedGrammarJson(candidateWords: Collection<String>): String? {
        val verified = candidateWords
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { token ->
                token.length >= 2 &&
                    token.all { it in 'a'..'z' || it == ' ' || it == '\'' } &&
                    token.split(' ').all { part -> containsWordInVocabulary(part) == true }
            }
            .distinct()
            .take(150)

        if (verified.isEmpty()) return null
        val arr = JSONArray()
        verified.forEach { arr.put(it) }
        arr.put("[unk]")
        return arr.toString()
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
        cachedVocabularyWords = null
        _loadedModelInfo.value = null
        _extractionProgress.value = 0f
        _loadState.value = ModelLoadState.NOT_LOADED
    }

    private fun findModelDirectory(preferredAssetId: String? = null): File? {
        val indianCandidates = listOfNotNull(
            File(context.filesDir, INDIAN_MODEL_DIR_NAME),
            File(context.filesDir, "vosk-model-small-en-in-0.4"),
            context.getExternalFilesDir(null)?.let { File(it, INDIAN_MODEL_DIR_NAME) },
            context.getExternalFilesDir(null)?.let { File(it, "vosk-model-small-en-in-0.4") }
        )
        indianCandidates.firstOrNull { isValidModelDirectory(it) }?.let { return it }

        val extractedDefault = File(context.filesDir, DEFAULT_MODEL_DIR_NAME)
        val extractedValid = isValidModelDirectory(extractedDefault) &&
            (preferredAssetId == null || isMarkerCompatible(extractedDefault, preferredAssetId))
        if (extractedValid) return extractedDefault

        val fallbackCandidates = listOfNotNull(
            File(context.filesDir, "model"),
            File(context.filesDir, "vosk-model-small-en-us"),
            context.getExternalFilesDir(null)?.let { File(it, DEFAULT_MODEL_DIR_NAME) },
            context.getExternalFilesDir(null)?.let { File(it, "vosk-model") }
        )
        return fallbackCandidates.firstOrNull { isValidModelDirectory(it) }
    }

    private fun isMarkerCompatible(dir: File, expectedAssetId: String): Boolean {
        val marker = File(dir, MODEL_ID_MARKER_FILE)
        return marker.isFile && marker.readText().trim() == expectedAssetId
    }

    private fun buildModelInfo(dir: File): LoadedModelInfo {
        val marker = File(dir, MODEL_ID_MARKER_FILE).takeIf { it.isFile }?.readText()?.trim().orEmpty()
        val id = marker.ifBlank { dir.name }
        val lower = id.lowercase(Locale.ROOT)
        val isIndian = lower.contains("en-in") || dir.name.contains("en-in", ignoreCase = true)
        val profile = when {
            isIndian -> OfflineModelProfile.INDIAN_ENGLISH
            lower.contains("en-us") || dir.name == DEFAULT_MODEL_DIR_NAME -> OfflineModelProfile.US_ENGLISH
            else -> OfflineModelProfile.CUSTOM_EXTERNAL
        }
        val sizeBytes = computeDirectorySize(dir)
        val hasWords = File(dir, "graph/words.txt").isFile
        return LoadedModelInfo(
            directoryPath = dir.absolutePath,
            modelId = id,
            profile = profile,
            sizeBytes = sizeBytes,
            hasIndianEnglishPack = isIndian,
            hasPlainWordsTable = hasWords
        )
    }

    private fun computeDirectorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun loadPlainWordsTable(dir: File): Set<String>? {
        val wordsFile = File(dir, "graph/words.txt")
        if (!wordsFile.isFile || wordsFile.length() <= 0L) return null
        return runCatching {
            val words = HashSet<String>(8192)
            wordsFile.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val token = line.trim().substringBefore(' ').substringBefore('\t').lowercase(Locale.ROOT)
                    if (token.isNotEmpty() && !token.startsWith("<") && !token.startsWith("#")) {
                        words.add(token)
                    }
                }
            }
            words as Set<String>
        }.getOrNull()
    }

    private fun containsAsciiToken(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || haystack.size < needle.size) return false
        outer@ for (i in 0..(haystack.size - needle.size)) {
            val prev = if (i > 0) haystack[i - 1].toInt() and 0xFF else 0
            if (prev in 'a'.code..'z'.code || prev in 'A'.code..'Z'.code) continue
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            val nextIdx = i + needle.size
            val next = if (nextIdx < haystack.size) haystack[nextIdx].toInt() and 0xFF else 0
            if (next in 'a'.code..'z'.code || next in 'A'.code..'Z'.code) continue
            return true
        }
        return false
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

    private fun hasSpecificAssetModel(assetName: String): Boolean {
        return try {
            val rootAssets = context.assets.list("") ?: return false
            if (!rootAssets.contains(assetName)) return false
            val subItems = context.assets.list(assetName) ?: return false
            subItems.contains("am") && subItems.contains("conf")
        } catch (_: Exception) {
            false
        }
    }

    private fun hasAssetModel(): Boolean {
        return hasSpecificAssetModel(ASSET_INDIAN_MODEL_NAME) ||
            hasSpecificAssetModel(ASSET_MODEL_NAME) ||
            hasSpecificAssetModel("model")
    }

    private fun resolveAssetModelName(): String {
        val rootAssets = context.assets.list("") ?: emptyArray()
        return when {
            rootAssets.contains(ASSET_INDIAN_MODEL_NAME) && hasSpecificAssetModel(ASSET_INDIAN_MODEL_NAME) -> ASSET_INDIAN_MODEL_NAME
            rootAssets.contains(ASSET_MODEL_NAME) -> ASSET_MODEL_NAME
            else -> "model"
        }
    }

    /**
     * Atomically copies an asset folder (containing the Vosk model) into internal storage
     * via a staging directory so interrupted copies never leave a half-written model directory.
     */
    private fun copyAssetFolderToInternal(assetFolder: String): Result<String> {
        val destDir = File(context.filesDir, DEFAULT_MODEL_DIR_NAME)
        val tempDir = File(context.filesDir, "${DEFAULT_MODEL_DIR_NAME}_tmp")

        return try {
            if (destDir.exists() && isValidModelDirectory(destDir) && isMarkerCompatible(destDir, assetFolder)) {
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

            File(tempDir, MODEL_ID_MARKER_FILE).writeText(assetFolder)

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
        const val INDIAN_MODEL_DIR_NAME = "vosk-model-en-in"
        const val ASSET_INDIAN_MODEL_NAME = "model-en-in"
        const val ASSET_MODEL_NAME = "model-en-us"
        const val MODEL_ID_MARKER_FILE = ".mnemo_model_id"
        const val SAMPLE_RATE = 16000.0f
    }
}
