package com.mnemo.intelligence

import com.mnemo.core.model.AssistantIntent
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.CalendarConnector
import com.mnemo.core.model.connector.EmailAuthState
import com.mnemo.core.model.connector.EmailConnector
import com.mnemo.core.model.connector.EmailMessageRecord
import com.mnemo.core.model.connector.EmailSearchQuery
import com.mnemo.core.model.connector.GmailSetupStatus
import com.mnemo.core.model.connector.MediaAlbumSummary
import com.mnemo.core.model.connector.MediaConnector
import com.mnemo.core.model.connector.NotificationsConnector
import com.mnemo.core.model.privacy.SensitivityLevel
import com.mnemo.intelligence.context.RelativeDateParser
import com.mnemo.intelligence.intent.RuleBasedCommandParser
import com.mnemo.intelligence.tools.CreateCalendarEventTool
import com.mnemo.intelligence.tools.FindPhotosTool
import com.mnemo.intelligence.tools.SearchEmailsTool
import com.mnemo.intelligence.tools.SearchMessagesTool
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class Phase3IntelligenceToolsTest {

    @Test
    fun relativeDateParserComputesExactPreviousCalendarMonthAcrossYearBoundary() {
        val tz = TimeZone.getTimeZone("UTC")
        val parser = RelativeDateParser(tz)
        val janCal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.JANUARY, 15, 14, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val range = parser.extractDateRange("what messages did I receive last month?", janCal.timeInMillis)
        assertNotNull(range)
        assertEquals("last month", range!!.label)

        val startCal = Calendar.getInstance(tz).apply { timeInMillis = range.startMs }
        val endCal = Calendar.getInstance(tz).apply { timeInMillis = range.endMs }
        assertEquals(2025, startCal.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, startCal.get(Calendar.MONTH))
        assertEquals(1, startCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(31, endCal.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun parserRoutesGmailPhotosAndCalendarCreationAccurately() {
        val parser = RuleBasedCommandParser()
        assertEquals(AssistantIntent.FIND_EMAILS, parser.parse("Check my unread emails from Rahul").intent)
        assertEquals(AssistantIntent.FIND_PHOTOS, parser.parse("Show Goa trip photos from last month").intent)
        assertEquals(AssistantIntent.CREATE_CALENDAR_EVENT, parser.parse("Add Mom's birthday on June 14").intent)
        assertEquals(AssistantIntent.SHOW_CALENDAR_EVENTS, parser.parse("When is Mom's birthday?").intent)
    }

    @Test
    fun createCalendarEventToolRequiresConfirmationThenInsertsYearlyBirthday() = runTest {
        var createdRrule: String? = null
        var createdAllDay = false
        val fakeCal = object : CalendarConnector {
            override suspend fun hasPermission() = true
            override fun canWriteCalendar() = true
            override suspend fun getEvents(startTime: Long, endTime: Long) = emptyList<MemoryItem>()
            override suspend fun searchEvents(query: String) = emptyList<MemoryItem>()
            override suspend fun createCalendarEvent(
                title: String,
                startTimeMs: Long,
                endTimeMs: Long,
                description: String,
                location: String,
                isAllDay: Boolean,
                rrule: String?
            ): MemoryItem {
                createdRrule = rrule
                createdAllDay = isAllDay
                return MemoryItem(
                    id = "ev_1",
                    sourceType = DataSourceType.CALENDAR,
                    title = title,
                    content = "Saved yearly",
                    timestamp = startTimeMs
                )
            }
        }
        val tool = CreateCalendarEventTool(fakeCal)
        val preview = tool.execute(mapOf("query" to "Add Mom's birthday on June 14"))
        assertTrue(preview.requiresConfirmation)
        assertEquals(null, createdRrule)

        val saved = tool.execute(mapOf("query" to "Add Mom's birthday on June 14", "confirmed" to "true"))
        assertTrue(saved.isSuccess)
        assertEquals("FREQ=YEARLY", createdRrule)
        assertTrue(createdAllDay)
    }

    @Test
    fun searchEmailsToolReturnsConfidentialResultsAndGuidesWhenUnconfigured() = runTest {
        val unconfigured = object : EmailConnector {
            override suspend fun getSetupStatus() = GmailSetupStatus(EmailAuthState.MISSING_OAUTH_CONFIG)
            override suspend fun isAuthorized() = false
            override suspend fun searchEmails(query: EmailSearchQuery) = emptyList<EmailMessageRecord>()
            override suspend fun getRecentEmails(limit: Int) = emptyList<EmailMessageRecord>()
            override suspend fun fetchFullEmail(messageId: String) = null
            override suspend fun disconnect() = true
            override fun isAvailableInBuild() = true
        }
        val unauthResult = SearchEmailsTool(unconfigured).execute(mapOf("rawQuery" to "emails from boss"))
        assertTrue(unauthResult.error != null)

        val sampleMail = EmailMessageRecord(
            id = "m1",
            threadId = "t1",
            subject = "Quarterly Invoice",
            senderName = "Billing",
            senderEmail = "billing@example.com",
            snippet = "Invoice attached",
            bodyPlainText = "Full invoice details here",
            timestampMs = 1000L
        )
        val connected = object : EmailConnector by unconfigured {
            override suspend fun getSetupStatus() = GmailSetupStatus(EmailAuthState.CONNECTED, "me@gmail.com", true)
            override suspend fun isAuthorized() = true
            override suspend fun searchEmails(query: EmailSearchQuery) = listOf(sampleMail)
        }
        val mailRes = SearchEmailsTool(connected).execute(mapOf("rawQuery" to "emails from billing"))
        assertTrue(mailRes.isSuccess)
        assertEquals(SensitivityLevel.CONFIDENTIAL.name, mailRes.data.first().metadata["sensitivity_level"])
    }

    @Test
    fun findPhotosToolReturnsLazyMediaStoreItems() = runTest {
        val fakeMedia = object : MediaConnector {
            override suspend fun hasPermission() = true
            override suspend fun getAlbums(limit: Int) = listOf(
                MediaAlbumSummary("b1", "Goa Trip", 12, "content://media/external/images/media/9", 5000L)
            )
            override suspend fun searchMedia(query: String, startTimeMs: Long?, endTimeMs: Long?, limit: Int) = listOf(
                MemoryItem(
                    id = "media_image_9",
                    sourceType = DataSourceType.PHOTO_ALBUM,
                    title = "Goa Trip · IMG_01.jpg",
                    content = "Album: Goa Trip",
                    sourceUri = "content://media/external/images/media/9"
                )
            )
        }
        val res = FindPhotosTool(fakeMedia).execute(mapOf("query" to "Goa"))
        assertTrue(res.isSuccess)
        assertEquals(1, res.data.size)
        assertTrue(res.data.first().sourceUri.startsWith("content://"))
    }

    @Test
    fun summarizeTodaysMessagesSummarizesPresentMessagesAndPrivateVault() = runTest {
        val now = System.currentTimeMillis()
        val fakeNotifications = object : NotificationsConnector {
            override suspend fun hasPermission() = true
            override suspend fun getRecentMessages(limit: Int) = listOf(
                MemoryItem(
                    id = "msg_today_1",
                    sourceType = DataSourceType.MESSAGE,
                    title = "WhatsApp: Rahul",
                    content = "Standup moved to 4 PM today.",
                    personName = "Rahul",
                    timestamp = now - 5_000L
                )
            )
            override suspend fun searchMessages(query: String) = getRecentMessages(10)
        }
        val tool = SearchMessagesTool(
            notificationsConnector = fakeNotifications,
            privateMessagesProvider = {
                listOf(
                    MemoryItem(
                        id = "vault_today_2",
                        sourceType = DataSourceType.MESSAGE,
                        title = "SMS: Mom",
                        content = "Pick up groceries on your way home.",
                        personName = "Mom",
                        timestamp = now - 10_000L
                    )
                )
            }
        )
        val res = tool.execute(
            mapOf(
                "query" to "",
                "rawQuery" to "summarize today's messages"
            )
        )
        assertTrue(res.isSuccess)
        assertEquals(2, res.data.size)
        assertTrue(res.message.contains("Today's Messages Summary"))
        assertTrue(res.message.contains("Rahul"))
        assertTrue(res.message.contains("Standup moved to 4 PM"))
        assertTrue(res.message.contains("Mom"))
    }
}
