package com.mnemo.app.background.services

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.mnemo.app.MainActivity
import com.mnemo.app.MnemoApplication
import com.mnemo.app.feature.bubble.BubblePositionRepository
import com.mnemo.app.feature.bubble.FloatingAssistantOverlay
import com.mnemo.app.feature.bubble.FloatingAssistantUiState
import com.mnemo.app.feature.bubble.OverlayPermissionManager
import com.mnemo.app.feature.bubble.OverlayViewTreeOwner
import com.mnemo.app.feature.voice.core.VoiceManager
import com.mnemo.app.feature.voice.core.VoiceState
import com.mnemo.app.feature.voice.provider.VoiceMode
import com.mnemo.app.feature.voice.stt.VoskModelLoader
import com.mnemo.core.model.AssistantError
import com.mnemo.core.model.vault.RelationshipMapping
import com.mnemo.intelligence.voice.CorrectionDecisionKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min

/**
 * Foreground service hosting the floating assistant overlay bubble and expandable query panel.
 * Uses Android native WindowManager with TYPE_APPLICATION_OVERLAY and Jetpack Compose.
 */
class MnemoFloatingService : Service() {

    companion object {
        const val ACTION_START = "com.mnemo.app.action.START_FLOATING_BUBBLE"
        const val ACTION_STOP = "com.mnemo.app.action.STOP_FLOATING_BUBBLE"
        private const val NOTIFICATION_ID = 9001
        private const val CHANNEL_ID = "mnemo_floating_assistant_channel"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun startService(context: Context) {
            val intent = Intent(context, MnemoFloatingService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopService(context: Context) {
            val intent = Intent(context, MnemoFloatingService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private lateinit var windowManager: WindowManager
    private lateinit var positionRepository: BubblePositionRepository
    private lateinit var permissionManager: OverlayPermissionManager
    private val overlayViewTreeOwner = OverlayViewTreeOwner()

    private var overlayContainer: FloatingBubbleContainer? = null
    private lateinit var windowParams: WindowManager.LayoutParams
    private var isViewAttached = false

    private val _uiState = MutableStateFlow(FloatingAssistantUiState())
    private val uiState: StateFlow<FloatingAssistantUiState> = _uiState.asStateFlow()

    // Touch dragging & positioning state
    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var isDragging = false
    private var touchSlop = 10

    private var savedBubbleX = 0
    private var savedBubbleY = 0
    private var voiceListenJob: Job? = null
    private var voiceSpeakJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        positionRepository = BubblePositionRepository(this)
        permissionManager = OverlayPermissionManager(this)
        touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        overlayViewTreeOwner.onCreate()
        overlayViewTreeOwner.onStart()

        val app = application as? MnemoApplication
        app?.container?.voiceManager?.let { vm ->
            serviceScope.launch {
                vm.voiceState.collect { vs ->
                    _uiState.update { it.copy(voiceState = vs) }
                }
            }
            serviceScope.launch {
                vm.partialTranscript.collect { partial ->
                    _uiState.update { it.copy(partialTranscript = partial) }
                }
            }
            serviceScope.launch {
                vm.audioLevel.collect { level ->
                    _uiState.update { it.copy(audioLevel = level) }
                }
            }
            serviceScope.launch {
                vm.modelLoadState.collect { loadState ->
                    _uiState.update { it.copy(modelLoadState = loadState) }
                }
            }
            serviceScope.launch {
                vm.modelLoader.loadedModelInfo.collect { info ->
                    if (info != null) {
                        _uiState.update {
                            it.copy(
                                modelProfileLabel = if (info.hasIndianEnglishPack) "en-IN" else "en-US"
                            )
                        }
                    }
                }
            }
        }
        val consentMgr = app?.container?.voiceConsentManager
        val netMonitor = app?.container?.networkAvailabilityMonitor
        val speechRouter = app?.container?.hybridSpeechRouter
        if (consentMgr != null && netMonitor != null && speechRouter != null) {
            serviceScope.launch {
                combine(
                    consentMgr.state,
                    netMonitor.observeNetworkAvailable(),
                    speechRouter.routeStatus
                ) { prefs, isOnline, route ->
                    when {
                        prefs.voiceMode == VoiceMode.PRIVATE_OFFLINE ->
                            false to "Offline • On-Device"
                        !isOnline ->
                            false to "Offline • No Internet"
                        prefs.voiceMode == VoiceMode.CONVERSATIONAL_AGENT ->
                            true to "Hybrid • ElevenLabs Live"
                        route.fallbackReason != null && !route.isCloudActive ->
                            false to "Hybrid • Local Voice Fallback"
                        else ->
                            true to "Hybrid • ElevenLabs"
                    }
                }.collect { (cloudActive, label) ->
                    _uiState.update {
                        it.copy(
                            isCloudVoiceActive = cloudActive,
                            voiceModeLabel = label
                        )
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!permissionManager.hasOverlayPermission()) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundNotification()
        showOverlayView()
        _isRunning.value = true

        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isViewAttached && overlayContainer != null) {
            val screenW = getScreenWidth()
            val screenH = getScreenHeight()
            val bubbleSize = getBubbleSizePx()

            if (!_uiState.value.isExpanded) {
                windowParams.x = positionRepository.clampX(windowParams.x, screenW, bubbleSize)
                windowParams.y = positionRepository.clampY(windowParams.y, screenH, bubbleSize)
                windowManager.updateViewLayout(overlayContainer, windowParams)
            } else {
                windowParams.width = getPanelWidth()
                windowManager.updateViewLayout(overlayContainer, windowParams)
            }
        }
    }

    override fun onDestroy() {
        _isRunning.value = false
        stopActiveVoiceSession()
        removeOverlayView()
        overlayViewTreeOwner.onStop()
        overlayViewTreeOwner.onDestroy()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundNotification() {
        createNotificationChannel()

        val notification = buildForegroundNotification()
        val hasMicPerm = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

        val foregroundServiceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            if (hasMicPerm) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            types
        } else {
            0
        }

        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            foregroundServiceType
        )
    }

    private fun ensureMicrophoneForegroundService() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildForegroundNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } catch (_: Exception) {
            // Best-effort promotion if OS restricts late microphone FGS promotion from background
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Mnemo Floating Assistant",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows status of the floating assistant bubble"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildForegroundNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val openPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, MnemoFloatingService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Mnemo Floating Assistant Active")
            .setContentText("Tap to open Mnemo or drag the floating bubble")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(openPendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Hide Bubble", stopPendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showOverlayView() {
        if (isViewAttached) return

        val screenWidth = getScreenWidth()
        val bubbleSize = getBubbleSizePx()
        val (savedX, savedY) = positionRepository.getLastPosition(screenWidth, bubbleSize)
        savedBubbleX = savedX
        savedBubbleY = savedY

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        windowParams = WindowManager.LayoutParams(
            bubbleSize,
            bubbleSize,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedBubbleX
            y = savedBubbleY
        }

        val container = FloatingBubbleContainer(
            context = this,
            isExpandedProvider = { _uiState.value.isExpanded },
            onTouchCallback = { event -> handleTouch(event) }
        )
        overlayViewTreeOwner.attachToView(container)

        val compose = ComposeView(this).apply {
            overlayViewTreeOwner.attachToView(this)
            setContent {
                val state by uiState.collectAsState()
                FloatingAssistantOverlay(
                    uiState = state,
                    onBubbleClick = { expandPanel(autoStartVoice = true) },
                    onMinimizeClick = { collapseToBubble() },
                    onCloseClick = { stopSelf() },
                    onQueryChange = { newQuery ->
                        _uiState.update { it.copy(queryInput = newQuery) }
                    },
                    onSendQuery = { query -> submitQuery(query) },
                    onVoiceClick = { toggleFloatingVoiceInput() },
                    onStopSpeakingClick = { stopActiveSpeaking() },
                    onRetryVoiceClick = {
                        _uiState.update {
                            it.copy(
                                error = null,
                                micStatusHint = null,
                                correctedTranscriptPreview = null,
                                pendingCorrectionPrompt = null
                            )
                        }
                        toggleFloatingVoiceInput(fromBubbleTap = false)
                    },
                    onCancelVoiceClick = { stopActiveVoiceSession() },
                    onConfirmCorrectionClick = { confirmFloatingCorrection() },
                    onRejectCorrectionClick = { rejectFloatingCorrection() }
                )
            }
        }

        container.addView(
            compose,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        try {
            windowManager.addView(container, windowParams)
            overlayContainer = container
            isViewAttached = true
        } catch (e: Exception) {
            android.util.Log.e("MnemoFloatingService", "Failed to add overlay view", e)
            stopSelf()
        }
    }

    private fun handleTouch(event: MotionEvent): Boolean {
        if (_uiState.value.isExpanded) {
            if (event.action == MotionEvent.ACTION_OUTSIDE) {
                collapseToBubble()
                return true
            }
            return false
        }

        return when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                initialX = windowParams.x
                initialY = windowParams.y
                // Use rawX/rawY for screen-absolute coordinates, independent of view position
                initialTouchX = event.rawX
                initialTouchY = event.rawY
                isDragging = false
                true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - initialTouchX).toInt()
                val dy = (event.rawY - initialTouchY).toInt()

                if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    isDragging = true
                }

                if (isDragging) {
                    val screenW = getScreenWidth()
                    val screenH = getScreenHeight()
                    val bubbleSize = getBubbleSizePx()

                    val newX = positionRepository.clampX(initialX + dx, screenW, bubbleSize)
                    val newY = positionRepository.clampY(initialY + dy, screenH, bubbleSize)

                    if (windowParams.x != newX || windowParams.y != newY) {
                        windowParams.x = newX
                        windowParams.y = newY
                        if (isViewAttached && overlayContainer != null) {
                            try {
                                windowManager.updateViewLayout(overlayContainer, windowParams)
                            } catch (e: Exception) {
                                // View may have been removed concurrently
                            }
                        }
                    }
                }
                true
            }
            MotionEvent.ACTION_UP -> {
                if (!isDragging) {
                    expandPanel(autoStartVoice = true)
                } else {
                    snapToEdge()
                }
                isDragging = false
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (isDragging) {
                    snapToEdge()
                }
                isDragging = false
                true
            }
            else -> false
        }
    }

    private fun snapToEdge() {
        val targetX = positionRepository.calculateSnapTargetX(
            currentX = windowParams.x,
            screenWidth = getScreenWidth(),
            bubbleWidth = getBubbleSizePx()
        )

        val animator = ValueAnimator.ofInt(windowParams.x, targetX).apply {
            duration = 180
            addUpdateListener { animation ->
                if (isViewAttached && overlayContainer != null && !_uiState.value.isExpanded) {
                    windowParams.x = animation.animatedValue as Int
                    windowManager.updateViewLayout(overlayContainer, windowParams)
                }
            }
        }
        animator.start()
        savedBubbleX = targetX
        savedBubbleY = windowParams.y
        positionRepository.savePosition(targetX, windowParams.y)
    }

    private fun expandPanel(autoStartVoice: Boolean = false) {
        if (!isViewAttached || overlayContainer == null) return
        savedBubbleX = windowParams.x
        savedBubbleY = windowParams.y

        _uiState.update { it.copy(isExpanded = true, micStatusHint = null) }

        windowParams.gravity = Gravity.CENTER
        windowParams.x = 0
        windowParams.y = 0
        windowParams.width = getPanelWidth()
        windowParams.height = WindowManager.LayoutParams.WRAP_CONTENT
        windowParams.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        windowParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE

        windowManager.updateViewLayout(overlayContainer, windowParams)

        if (autoStartVoice && !_uiState.value.isListening && !_uiState.value.isLoading) {
            serviceScope.launch {
                kotlinx.coroutines.delay(140L)
                if (isViewAttached && _uiState.value.isExpanded && !_uiState.value.isListening && !_uiState.value.isLoading) {
                    toggleFloatingVoiceInput(fromBubbleTap = true)
                }
            }
        }
    }

    private fun collapseToBubble() {
        if (!isViewAttached || overlayContainer == null) return

        stopActiveVoiceSession()
        _uiState.update { it.copy(isExpanded = false) }

        val bubbleSize = getBubbleSizePx()
        windowParams.gravity = Gravity.TOP or Gravity.START
        windowParams.x = savedBubbleX
        windowParams.y = savedBubbleY
        windowParams.width = bubbleSize
        windowParams.height = bubbleSize
        // No FLAG_LAYOUT_NO_LIMITS — keep bubble within screen bounds
        windowParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        windowParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED

        try {
            windowManager.updateViewLayout(overlayContainer, windowParams)
        } catch (e: Exception) {
            // View may have been removed
        }
        snapToEdge()
    }

    private fun toggleFloatingVoiceInput(fromBubbleTap: Boolean = false) {
        val app = application as? MnemoApplication ?: return
        val vm = app.container.voiceManager

        if (_uiState.value.isListening) {
            val job = voiceListenJob
            serviceScope.launch {
                if (job != null && job.isActive) {
                    vm.requestFinishListening()
                    val finished = kotlinx.coroutines.withTimeoutOrNull(16_000L) {
                        job.join()
                        true
                    } ?: false
                    if (finished) {
                        voiceListenJob = null
                        return@launch
                    }
                    job.cancel()
                }
                voiceListenJob = null
                val rawTranscript = vm.stopListening()
                handleFloatingSpokenTranscript(
                    rawTranscript = rawTranscript,
                    alternatives = vm.latestAlternatives.value,
                    fromBubbleTap = fromBubbleTap
                )
            }
            return
        }

        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            _uiState.update {
                it.copy(
                    isPermissionMissing = true,
                    micStatusHint = "Microphone permission is missing. Grant Microphone access in Mnemo Settings or type below.",
                    error = if (fromBubbleTap) null else AssistantError.permissionDenied(
                        android.Manifest.permission.RECORD_AUDIO,
                        "Microphone permission is required for voice input. Grant it in Mnemo Settings."
                    )
                )
            }
            return
        }

        ensureMicrophoneForegroundService()
        voiceSpeakJob?.cancel()
        vm.stopSpeaking()
        _uiState.update {
            it.copy(
                error = null,
                partialTranscript = "",
                micStatusHint = null,
                isPermissionMissing = false,
                correctedTranscriptPreview = null,
                pendingCorrectionPrompt = null
            )
        }

        voiceListenJob?.cancel()
        voiceListenJob = serviceScope.launch {
            var latest = ""
            try {
                vm.startListeningEvents().collect { event ->
                    val candidate = event.text.ifBlank { vm.finalTranscript.value.ifBlank { vm.partialTranscript.value } }
                    if (candidate.isNotBlank()) latest = candidate
                    _uiState.update {
                        it.copy(partialTranscript = vm.partialTranscript.value.ifBlank { event.text })
                    }
                }
                val rawFinal = latest.ifBlank { vm.finalTranscript.value }.ifBlank { vm.partialTranscript.value }.trim()
                handleFloatingSpokenTranscript(
                    rawTranscript = rawFinal,
                    alternatives = vm.latestAlternatives.value,
                    fromBubbleTap = fromBubbleTap
                )
            } catch (_: CancellationException) {
            } catch (_: SecurityException) {
                _uiState.update {
                    it.copy(
                        micStatusHint = "Microphone permission required. Grant Microphone access in Mnemo Settings or type below.",
                        error = null
                    )
                }
            } catch (e: Exception) {
                var salvaged = latest.ifBlank { vm.partialTranscript.value }.trim()
                if (salvaged.isBlank()) {
                    // Fallback directly to on-device Vosk recognizer inside background overlay service
                    runCatching {
                        app.container.voskSpeechRecognizer.startListeningEvents().collect { ev ->
                            if (ev.text.isNotBlank()) salvaged = ev.text
                            _uiState.update { it.copy(partialTranscript = salvaged) }
                        }
                    }
                }
                if (salvaged.isNotBlank()) {
                    handleFloatingSpokenTranscript(
                        rawTranscript = salvaged,
                        alternatives = vm.latestAlternatives.value,
                        fromBubbleTap = fromBubbleTap
                    )
                } else {
                    _uiState.update {
                        it.copy(
                            micStatusHint = "Tap Mic and speak clearly, or type your question below.",
                            error = null
                        )
                    }
                }
            }
        }
    }

    private suspend fun handleFloatingSpokenTranscript(
        rawTranscript: String,
        alternatives: List<String>,
        fromBubbleTap: Boolean
    ) {
        val rawClean = rawTranscript.trim()
        if (rawClean.isBlank()) {
            _uiState.update {
                it.copy(
                    partialTranscript = "",
                    micStatusHint = "No speech detected. Tap Retry Mic and speak clearly."
                )
            }
            return
        }

        val app = application as? MnemoApplication
        val corrector = app?.container?.contextualSpeechCorrector
        val vocabBuilder = app?.container?.contextualVocabularyBuilder
        if (corrector == null || vocabBuilder == null) {
            submitQuery(VoiceManager.normalizeSpokenTranscript(rawClean), speakResponse = true)
            return
        }

        val accountId = app.container.activeSpeechAccountId()
        val vocab = vocabBuilder.getSnapshot(accountId = accountId)
        val correction = corrector.correct(rawClean, vocab, alternatives)
        when (correction.decision) {
            CorrectionDecisionKind.AUTO_APPLIED -> {
                _uiState.update {
                    it.copy(
                        partialTranscript = "",
                        correctedTranscriptPreview = "\"${correction.rawTranscript}\" -> \"${correction.correctedTranscript}\"",
                        pendingCorrectionPrompt = null
                    )
                }
                submitQuery(correction.correctedTranscript, speakResponse = true)
            }
            CorrectionDecisionKind.NEEDS_CONFIRMATION -> {
                val cand = correction.selectedCandidate
                val alias = correction.extractedEntity
                val rewritten = if (cand != null && !alias.isNullOrBlank()) {
                    val escaped = Regex.escape(alias)
                    correction.correctedTranscript.replaceFirst(Regex("(?i)\\b$escaped\\b"), cand.targetLabel)
                } else {
                    correction.correctedTranscript
                }
                _uiState.update {
                    it.copy(
                        partialTranscript = "",
                        correctedTranscriptPreview = "Heard \"${correction.rawTranscript}\"",
                        pendingCorrectionPrompt = correction.confirmationPrompt,
                        pendingCorrectionAlias = alias,
                        pendingCorrectionTarget = cand?.targetLabel,
                        pendingCorrectionTargetId = cand?.targetId,
                        pendingCorrectionPhone = cand?.phoneNumber,
                        pendingCorrectionContextType = cand?.contextType ?: RelationshipMapping.CONTEXT_CONTACT,
                        pendingCorrectionRawQuery = correction.rawTranscript,
                        pendingCorrectionRewrittenQuery = rewritten
                    )
                }
                val voiceManager = app.container.voiceManager
                val prompt = correction.confirmationPrompt
                if (!prompt.isNullOrBlank()) {
                    voiceSpeakJob?.cancel()
                    voiceSpeakJob = serviceScope.launch {
                        runCatching { voiceManager.speak(prompt) }
                    }
                }
            }
            CorrectionDecisionKind.UNCHANGED -> {
                val normalized = VoiceManager.normalizeSpokenTranscript(correction.correctedTranscript)
                _uiState.update {
                    it.copy(
                        partialTranscript = "",
                        correctedTranscriptPreview = if (!normalized.equals(rawClean, ignoreCase = true)) {
                            "\"$rawClean\" -> \"$normalized\""
                        } else null,
                        pendingCorrectionPrompt = null
                    )
                }
                submitQuery(normalized, speakResponse = true)
            }
        }
    }

    private fun confirmFloatingCorrection() {
        val state = _uiState.value
        val rewritten = state.pendingCorrectionRewrittenQuery ?: state.pendingCorrectionRawQuery ?: return
        val alias = state.pendingCorrectionAlias
        val target = state.pendingCorrectionTarget
        val targetId = state.pendingCorrectionTargetId ?: ""
        val phone = state.pendingCorrectionPhone
        val contextType = state.pendingCorrectionContextType
        val raw = state.pendingCorrectionRawQuery

        val app = application as? MnemoApplication
        serviceScope.launch {
            if (!alias.isNullOrBlank() && !target.isNullOrBlank() && app != null) {
                runCatching {
                    app.container.relationshipMappingRepository.upsertRelationship(
                        RelationshipMapping(
                            alias = alias,
                            contactId = targetId,
                            contactName = target,
                            phoneNumber = phone,
                            confirmedByUser = true,
                            accountId = app.container.activeSpeechAccountId(),
                            contextType = contextType
                        )
                    )
                    app.container.contextualVocabularyBuilder.invalidateAliases()
                }
            }
            _uiState.update {
                it.copy(
                    pendingCorrectionPrompt = null,
                    correctedTranscriptPreview = if (!raw.isNullOrBlank()) "\"$raw\" -> \"$rewritten\"" else null
                )
            }
            submitQuery(rewritten, speakResponse = true)
        }
    }

    private fun rejectFloatingCorrection() {
        val raw = _uiState.value.pendingCorrectionRawQuery ?: return
        _uiState.update {
            it.copy(
                pendingCorrectionPrompt = null,
                correctedTranscriptPreview = null
            )
        }
        submitQuery(raw, speakResponse = true)
    }

    private fun stopActiveSpeaking() {
        voiceSpeakJob?.cancel()
        voiceSpeakJob = null
        (application as? MnemoApplication)?.container?.voiceManager?.stopSpeaking()
    }

    private fun stopActiveVoiceSession() {
        voiceListenJob?.cancel()
        voiceListenJob = null
        voiceSpeakJob?.cancel()
        voiceSpeakJob = null
        _uiState.update {
            it.copy(
                partialTranscript = "",
                audioLevel = 0f,
                pendingCorrectionPrompt = null
            )
        }
        val vm = (application as? MnemoApplication)?.container?.voiceManager ?: return
        kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch {
            try {
                vm.stopAll()
            } catch (_: Exception) {}
        }
    }

    private fun submitQuery(query: String, speakResponse: Boolean = false) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank() || _uiState.value.isLoading) return

        val app = application as? MnemoApplication
        val assistantEngine = app?.container?.assistantEngine
        val voiceManager = app?.container?.voiceManager

        if (assistantEngine == null) {
            _uiState.update {
                it.copy(
                    error = AssistantError.executionFailed("Assistant engine is currently unavailable.")
                )
            }
            return
        }

        serviceScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    lastSubmittedQuery = cleanQuery,
                    queryInput = "",
                    partialTranscript = "",
                    error = null,
                    responseMessage = null,
                    sources = emptyList(),
                    dataItems = emptyList()
                )
            }

            try {
                val result = assistantEngine.processQuery(cleanQuery)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        responseMessage = result.message,
                        sources = result.sources,
                        dataItems = result.data,
                        requiresConfirmation = result.requiresConfirmation,
                        error = if (!result.isSuccess) result.error else null
                    )
                }
                if (speakResponse && voiceManager != null && result.message.isNotBlank()) {
                    voiceSpeakJob?.cancel()
                    voiceSpeakJob = serviceScope.launch {
                        try {
                            voiceManager.speak(result.message)
                        } catch (_: Exception) {
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = AssistantError.executionFailed(
                            e.message ?: "Failed to process query on-device",
                            e
                        )
                    )
                }
            }
        }
    }

    private fun removeOverlayView() {
        if (isViewAttached && overlayContainer != null) {
            try {
                windowManager.removeView(overlayContainer)
            } catch (e: Exception) {
                // View already detached or destroyed
            }
            overlayContainer = null
            isViewAttached = false
        }
    }

    private fun getScreenWidth(): Int {
        return resources.displayMetrics.widthPixels
    }

    private fun getScreenHeight(): Int {
        return resources.displayMetrics.heightPixels
    }

    private fun getBubbleSizePx(): Int {
        return (60 * resources.displayMetrics.density).toInt()
    }

    private fun getPanelWidth(): Int {
        val maxPanelDp = 380
        val maxPanelPx = (maxPanelDp * resources.displayMetrics.density).toInt()
        val screenPaddingPx = (24 * resources.displayMetrics.density).toInt()
        return min(getScreenWidth() - screenPaddingPx, maxPanelPx)
    }
}

/**
 * Root container for the floating assistant overlay.
 * Intercepts touch events when in collapsed bubble mode so drag operations
 * are processed smoothly without being blocked or swallowed by child views.
 */
@SuppressLint("ViewConstructor")
internal class FloatingBubbleContainer(
    context: Context,
    private val isExpandedProvider: () -> Boolean,
    private val onTouchCallback: (MotionEvent) -> Boolean
) : FrameLayout(context) {

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        return if (!isExpandedProvider()) {
            // In bubble mode, intercept touches for immediate, reliable dragging
            true
        } else {
            super.onInterceptTouchEvent(ev)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        return onTouchCallback(event)
    }
}
