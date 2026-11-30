package com.mnemo.app.feature.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BubblePositionRepositoryTest {

    private lateinit var repository: BubblePositionRepository

    @Before
    fun setUp() {
        // Instantiate without SharedPreferences to test pure boundary and math functions
        repository = BubblePositionRepository()
    }

    @Test
    fun testClampYWithinBounds() {
        val screenHeight = 2400
        val bubbleHeight = 160
        val topInset = 80
        val bottomInset = 160

        // Test below top inset
        val clampedTop = repository.clampY(-50, screenHeight, bubbleHeight, topInset, bottomInset)
        assertEquals(80, clampedTop)

        // Test within valid range
        val clampedNormal = repository.clampY(500, screenHeight, bubbleHeight, topInset, bottomInset)
        assertEquals(500, clampedNormal)

        // Test past bottom boundary (2400 - 160 - 160 = 2080)
        val clampedBottom = repository.clampY(2500, screenHeight, bubbleHeight, topInset, bottomInset)
        assertEquals(2080, clampedBottom)
    }

    @Test
    fun testClampXWithinBounds() {
        val screenWidth = 1080
        val bubbleWidth = 160
        val margin = 20

        // Test past left edge
        val clampedLeft = repository.clampX(-10, screenWidth, bubbleWidth, margin)
        assertEquals(20, clampedLeft)

        // Test within normal range
        val clampedMiddle = repository.clampX(300, screenWidth, bubbleWidth, margin)
        assertEquals(300, clampedMiddle)

        // Test past right edge (1080 - 160 - 20 = 900)
        val clampedRight = repository.clampX(1000, screenWidth, bubbleWidth, margin)
        assertEquals(900, clampedRight)
    }

    @Test
    fun testSnapToLeftEdgeWhenOnLeftSide() {
        val screenWidth = 1080
        val bubbleWidth = 160
        val margin = 24

        // Position on left half of screen (e.g. x = 200, center = 280 < 540)
        val snapTarget = repository.calculateSnapTargetX(
            currentX = 200,
            screenWidth = screenWidth,
            bubbleWidth = bubbleWidth,
            margin = margin
        )

        assertEquals("Should snap to left margin", 24, snapTarget)
    }

    @Test
    fun testSnapToRightEdgeWhenOnRightSide() {
        val screenWidth = 1080
        val bubbleWidth = 160
        val margin = 24

        // Position on right half of screen (e.g. x = 700, center = 780 > 540)
        val snapTarget = repository.calculateSnapTargetX(
            currentX = 700,
            screenWidth = screenWidth,
            bubbleWidth = bubbleWidth,
            margin = margin
        )

        val expectedRightX = screenWidth - bubbleWidth - margin // 1080 - 160 - 24 = 896
        assertEquals("Should snap to right margin", expectedRightX, snapTarget)
    }

    @Test
    fun testDefaultPositionIsNearRightEdge() {
        val screenWidth = 1080
        val bubbleSize = 160
        val margin = 16

        val (defaultX, defaultY) = repository.getLastPosition(screenWidth, bubbleSize, margin)
        assertEquals(screenWidth - bubbleSize - margin, defaultX)
        assertTrue(defaultY > 0)
    }
}
