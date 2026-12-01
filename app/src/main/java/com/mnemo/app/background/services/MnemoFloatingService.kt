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
import com.mnemo.app.feature.voice.core.VoiceState
import com.mnemo.core.model.AssistantError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

        val foregroundServiceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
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
                    onStopSpeakingClick = { stopActiveSpeaking() }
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
            toggleFloatingVoiceInput(fromBubbleTap = true)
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
                    val finished = kotlinx.coroutines.withTimeoutOrNull(3_500L) {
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
                val transcript = vm.stopListening()
                if (transcript.isNotBlank()) {
                    submitQuery(transcript, speakResponse = true)
                } else {
                    _uiState.update { it.copy(partialTranscript = "") }
                }
            }
            return
        }

        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            _uiState.update {
                it.copy(
                    micStatusHint = "Grant Microphone access in Mnemo Settings or tap below to type.",
                    error = if (fromBubbleTap) null else AssistantError.permissionDenied(
                        android.Manifest.permission.RECORD_AUDIO,
                        "Microphone permission is required for voice input. Grant it in Mnemo Settings."
                    )
                )
            }
            return
        }

        voiceSpeakJob?.cancel()
        vm.stopSpeaking()
        _uiState.update { it.copy(error = null, partialTranscript = "", micStatusHint = null) }

        voiceListenJob?.cancel()
        voiceListenJob = serviceScope.launch {
            var latest = ""
            try {
                vm.startListeningEvents().collect { event ->
                    latest = vm.finalTranscript.value.ifBlank { event.text }
                    _uiState.update {
                        it.copy(partialTranscript = vm.partialTranscript.value.ifBlank { event.text })
                    }
                }
                val finalQuery = latest.ifBlank { vm.finalTranscript.value }.trim()
                if (finalQuery.isNotBlank()) {
                    submitQuery(finalQuery, speakResponse = true)
                }
            } catch (_: CancellationException) {
            } catch (_: SecurityException) {
                _uiState.update {
                    it.copy(
                        micStatusHint = "Android blocked background mic capture. Tap the Mic button directly to speak.",
                        error = null
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        micStatusHint = if (fromBubbleTap) "Tap the Mic button or type below." else null,
                        error = if (fromBubbleTap) null else AssistantError.executionFailed(
                            e.message ?: "Voice recognition failed."
                        )
                    )
                }
            }
        }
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
