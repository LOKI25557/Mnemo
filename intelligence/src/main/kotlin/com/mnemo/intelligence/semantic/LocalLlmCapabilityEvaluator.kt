package com.mnemo.intelligence.semantic

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import android.os.StatFs

enum class LocalSynthesisMode {
    HYBRID_EXTRACTIVE_DETERMINISTIC,
    OPTIONAL_ON_DEVICE_SLM
}

data class LocalLlmDeviceReport(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val freeStorageMb: Long,
    val isSlmRecommended: Boolean,
    val activeMode: LocalSynthesisMode,
    val reason: String
)

/**
 * Optional local Small Language Model (SLM) contract for future side-loaded GGUF/MediaPipe runtimes.
 */
interface OptionalLocalSlmProvider {
    val modelName: String
    fun isLoaded(): Boolean
    suspend fun summarizeEvidence(query: String, evidenceSnippets: List<String>): String?
}

/**
 * Evaluates actual device memory and storage headroom on startup/diagnostics instead of
 * blindly loading multi-gigabyte models on constrained mobile devices.
 */
object LocalLlmCapabilityEvaluator {

    private const val MIN_SLM_TOTAL_RAM_MB = 6_000L
    private const val MIN_SLM_FREE_RAM_MB = 1_600L
    private const val MIN_SLM_FREE_STORAGE_MB = 3_000L

    fun evaluate(context: Context, slmProvider: OptionalLocalSlmProvider? = null): LocalLlmDeviceReport {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        val totalMb = memInfo.totalMem / (1024L * 1024L)
        val availMb = memInfo.availMem / (1024L * 1024L)

        val statFs = StatFs(Environment.getDataDirectory().path)
        val freeStorageMb = (statFs.availableBlocksLong * statFs.blockSizeLong) / (1024L * 1024L)

        val enoughHeadroom = totalMb >= MIN_SLM_TOTAL_RAM_MB &&
            availMb >= MIN_SLM_FREE_RAM_MB &&
            freeStorageMb >= MIN_SLM_FREE_STORAGE_MB

        val activeMode = if (slmProvider?.isLoaded() == true && enoughHeadroom) {
            LocalSynthesisMode.OPTIONAL_ON_DEVICE_SLM
        } else {
            LocalSynthesisMode.HYBRID_EXTRACTIVE_DETERMINISTIC
        }

        val reason = when {
            activeMode == LocalSynthesisMode.OPTIONAL_ON_DEVICE_SLM ->
                "Optional on-device SLM (${slmProvider?.modelName}) loaded with sufficient RAM."
            availMb < MIN_SLM_FREE_RAM_MB ->
                "Free RAM (${availMb} MB) below ${MIN_SLM_FREE_RAM_MB} MB SLM threshold; using sub-millisecond FTS4 + semantic vector ranking."
            freeStorageMb < MIN_SLM_FREE_STORAGE_MB ->
                "Free storage (${freeStorageMb} MB) below ${MIN_SLM_FREE_STORAGE_MB} MB SLM threshold; using compact local semantic index."
            else ->
                "No side-loaded GGUF/MediaPipe model present; using deterministic FTS4 + semantic vector synthesis."
        }

        return LocalLlmDeviceReport(
            totalRamMb = totalMb,
            availableRamMb = availMb,
            freeStorageMb = freeStorageMb,
            isSlmRecommended = enoughHeadroom,
            activeMode = activeMode,
            reason = reason
        )
    }
}
