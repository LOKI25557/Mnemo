package com.mnemo.connectors

import com.mnemo.connectors.contacts.ContactNameMatcher
import com.mnemo.connectors.notifications.NotificationCategory
import com.mnemo.connectors.notifications.NotificationFilterConfig
import com.mnemo.connectors.notifications.NotificationFilterDecision
import com.mnemo.connectors.notifications.NotificationFilterPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectorsPhase3Test {

    @Test
    fun contactNameMatcherHandlesRelationshipSynonymsAndKeepsDaduDistinct() {
        val dadScoreForAppa = ContactNameMatcher.score("call dad", "Appa")
        assertTrue("Expected Dad -> Appa high score, got $dadScoreForAppa", dadScoreForAppa >= 0.88f)

        val momScoreForAmma = ContactNameMatcher.score("mom's number", "Amma ❤️")
        assertTrue("Expected Mom -> Amma high score, got $momScoreForAmma", momScoreForAmma >= 0.88f)

        val daduExact = ContactNameMatcher.score("dadu", "Dadu")
        assertEquals(1.0f, daduExact, 0.01f)
    }

    @Test
    fun notificationFilterPolicyClassifiesCategoriesAndFiltersPromotions() {
        assertEquals(
            NotificationCategory.MESSAGES,
            NotificationFilterPolicy.classifyCategory("com.whatsapp", "Rahul", "See you at 5 PM")
        )
        assertEquals(
            NotificationCategory.ALERTS,
            NotificationFilterPolicy.classifyCategory("com.google.android.calendar", "Meeting", "In 10 mins")
        )
        val promoDecision = NotificationFilterPolicy.evaluate(
            packageName = "com.shopping.app",
            title = "Mega Flash Sale",
            text = "Flat 50% off today only! Use promo code SAVE50",
            config = NotificationFilterConfig()
        )
        assertTrue(promoDecision is NotificationFilterDecision.Reject)
    }
}
