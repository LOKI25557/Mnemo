package com.mnemo.app.feature.bubble

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.max
import kotlin.math.min

/**
 * Manages persistence, boundary clamping, and edge snapping calculations for the floating bubble.
 */
class BubblePositionRepository(
    context: Context? = null,
    private val prefs: SharedPreferences? = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
) {

    companion object {
        private const val PREFS_NAME = "mnemo_bubble_position_prefs"
        private const val KEY_LAST_X = "last_bubble_x"
        private const val KEY_LAST_Y = "last_bubble_y"
        const val DEFAULT_Y = 300
    }

    /**
     * Retrieves the last saved bubble position, or calculates default coordinates near top-right edge.
     */
    fun getLastPosition(screenWidth: Int, bubbleSize: Int, margin: Int = 16): Pair<Int, Int> {
        val defaultX = screenWidth - bubbleSize - margin
        val savedX = prefs?.getInt(KEY_LAST_X, defaultX) ?: defaultX
        val savedY = prefs?.getInt(KEY_LAST_Y, DEFAULT_Y) ?: DEFAULT_Y
        return Pair(savedX, savedY)
    }

    /**
     * Saves the current bubble position for future sessions.
     */
    fun savePosition(x: Int, y: Int) {
        prefs?.edit()
            ?.putInt(KEY_LAST_X, x)
            ?.putInt(KEY_LAST_Y, y)
            ?.apply()
    }

    /**
     * Clamps vertical position within screen boundaries accounting for system bars.
     */
    fun clampY(
        y: Int,
        screenHeight: Int,
        bubbleHeight: Int,
        topInset: Int = 60,
        bottomInset: Int = 120
    ): Int {
        val minY = topInset
        val maxY = max(minY, screenHeight - bubbleHeight - bottomInset)
        return min(max(y, minY), maxY)
    }

    /**
     * Clamps horizontal position within screen boundaries.
     */
    fun clampX(
        x: Int,
        screenWidth: Int,
        bubbleWidth: Int,
        margin: Int = 16
    ): Int {
        val minX = margin
        val maxX = max(minX, screenWidth - bubbleWidth - margin)
        return min(max(x, minX), maxX)
    }

    /**
     * Calculates target X coordinate to snap bubble to either the left or right screen edge.
     */
    fun calculateSnapTargetX(
        currentX: Int,
        screenWidth: Int,
        bubbleWidth: Int,
        margin: Int = 16
    ): Int {
        val bubbleCenterX = currentX + (bubbleWidth / 2)
        val screenCenterX = screenWidth / 2

        return if (bubbleCenterX < screenCenterX) {
            margin // Snap to left edge
        } else {
            screenWidth - bubbleWidth - margin // Snap to right edge
        }
    }
}
