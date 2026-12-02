package com.mnemo.intelligence.intent

import com.mnemo.core.model.AssistantIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RuleBasedCommandParserTest {

    private lateinit var parser: RuleBasedCommandParser

    @Before
    fun setUp() {
        parser = RuleBasedCommandParser()
    }

    @Test
    fun testFindContactCommand() {
        val cmd = parser.parse("Find Rahul's phone number.")
        assertEquals(AssistantIntent.FIND_CONTACT, cmd.intent)
        assertEquals("Rahul", cmd.arguments["query"])
        assertTrue(cmd.confidenceScore > 0.8f)
    }

    @Test
    fun testShowCalendarEventsCommand() {
        val cmd = parser.parse("Show my upcoming calendar events.")
        assertEquals(AssistantIntent.SHOW_CALENDAR_EVENTS, cmd.intent)
        assertTrue(cmd.confidenceScore > 0.8f)
    }

    @Test
    fun testMeetingsTomorrowCommand() {
        val cmd = parser.parse("What meetings do I have tomorrow?")
        assertEquals(AssistantIntent.SHOW_CALENDAR_EVENTS, cmd.intent)
        assertEquals("tomorrow", cmd.arguments["range"])
    }

    @Test
    fun testSearchMessagesCommand() {
        val cmd = parser.parse("Find the message where someone mentioned a meeting.")
        assertEquals(AssistantIntent.SEARCH_MESSAGES, cmd.intent)
        assertTrue(cmd.confidenceScore > 0.8f)
    }

    @Test
    fun testOpenAppCommand() {
        val cmd = parser.parse("Open the calculator.")
        assertEquals(AssistantIntent.OPEN_APPLICATION, cmd.intent)
        assertEquals("calculator.", cmd.arguments["appName"])
        assertTrue(cmd.confidenceScore > 0.9f)
    }

    @Test
    fun testFindFilesCommand() {
        val cmd = parser.parse("Find my downloaded PDF files.")
        assertEquals(AssistantIntent.FIND_FILES, cmd.intent)
        assertEquals("pdf", cmd.arguments["extension"])
    }

    @Test
    fun testSummarizeTodayCommand() {
        val cmd = parser.parse("Give me a summary of today's important events.")
        assertEquals(AssistantIntent.SUMMARIZE_TODAY, cmd.intent)
    }

    @Test
    fun testExtractCommitmentsCommand() {
        val cmd = parser.parse("What commitments did I make this week?")
        assertEquals(AssistantIntent.EXTRACT_COMMITMENTS, cmd.intent)
    }

    @Test
    fun testCallHistoryCommand() {
        val cmd = parser.parse("Show my missed calls yesterday.")
        assertEquals(AssistantIntent.SHOW_CALL_HISTORY, cmd.intent)
        assertEquals("missed", cmd.arguments["type"])
    }

    @Test
    fun testCompoundContactAndCallCommand() {
        val cmd = parser.parse("Find Rahul's number and show me when I last spoke to him")
        assertEquals(AssistantIntent.FIND_CONTACT, cmd.intent)
        assertTrue(cmd.secondaryIntents.contains(AssistantIntent.SHOW_CALL_HISTORY))
        assertEquals("Rahul", cmd.arguments["query"])
    }

    @Test
    fun testNotificationSearchCommand() {
        val cmd = parser.parse("What notifications did I receive today?")
        assertEquals(AssistantIntent.SEARCH_MESSAGES, cmd.intent)
    }

    @Test
    fun testPdfDiscoveryCommand() {
        val cmd = parser.parse("Find the PDF containing assignment details")
        assertEquals(AssistantIntent.FIND_FILES, cmd.intent)
        assertEquals("pdf", cmd.arguments["extension"])
    }

    @Test
    fun testGetDaduNumberCommand() {
        val cmd = parser.parse("get dadu number")
        assertEquals(AssistantIntent.FIND_CONTACT, cmd.intent)
        assertEquals("Dadu", cmd.arguments["query"])
    }

    @Test
    fun testDaduNumberCommand() {
        val cmd = parser.parse("dadu number")
        assertEquals(AssistantIntent.FIND_CONTACT, cmd.intent)
        assertEquals("Dadu", cmd.arguments["query"])
    }

    @Test
    fun testNumberOfDaduCommand() {
        val cmd = parser.parse("number of dadu")
        assertEquals(AssistantIntent.FIND_CONTACT, cmd.intent)
        assertEquals("Dadu", cmd.arguments["query"])
    }

    @Test
    fun testCallDaduCommand() {
        val cmd = parser.parse("call dadu")
        assertEquals(AssistantIntent.CALL_CONTACT, cmd.intent)
        assertEquals("Dadu", cmd.arguments["query"])
    }

    @Test
    fun testSpokenPhoneticAndNoisyContactQueries() {
        val dialCmd = parser.parse("dial dad do please")
        assertEquals(AssistantIntent.CALL_CONTACT, dialCmd.intent)
        assertEquals("Dad Do", dialCmd.arguments["query"])

        val mamaCmd = parser.parse("a clock his number of his mama")
        assertEquals(AssistantIntent.FIND_CONTACT, mamaCmd.intent)
        assertEquals("Mama", mamaCmd.arguments["query"])
    }

    @Test
    fun testRegressionVoiceAndMediaIntents() {
        val callMom = parser.parse("call mom")
        assertEquals(AssistantIntent.CALL_CONTACT, callMom.intent)
        assertEquals("Mom", callMom.arguments["query"])

        val fetchPhotos = parser.parse("fetch recent photos")
        assertEquals(AssistantIntent.FIND_PHOTOS, fetchPhotos.intent)

        val whatsappMsgs = parser.parse("show whatsapp messages")
        assertEquals(AssistantIntent.SEARCH_MESSAGES, whatsappMsgs.intent)

        val recentCalls = parser.parse("recent call history")
        assertEquals(AssistantIntent.SHOW_CALL_HISTORY, recentCalls.intent)

        val fetchGmail = parser.parse("fetch gmail messages")
        assertEquals(AssistantIntent.FIND_EMAILS, fetchGmail.intent)
        assertEquals("", fetchGmail.arguments["query"])

        val summarizeTodayMessages = parser.parse("summarize today's messages")
        assertEquals(AssistantIntent.SEARCH_MESSAGES, summarizeTodayMessages.intent)
        assertEquals("", summarizeTodayMessages.arguments["query"])
        assertEquals("summarize today's messages", summarizeTodayMessages.arguments["rawQuery"])

        val summarizeDay = parser.parse("summarize today")
        assertEquals(AssistantIntent.SUMMARIZE_TODAY, summarizeDay.intent)

        val politeOpen = parser.parse("please open youtube app")
        assertEquals(AssistantIntent.OPEN_APPLICATION, politeOpen.intent)
        assertEquals("youtube", politeOpen.arguments["appName"])

        val openWhatsapp = parser.parse("Open WhatsApp")
        assertEquals(AssistantIntent.OPEN_APPLICATION, openWhatsapp.intent)
        assertEquals("whatsapp", openWhatsapp.arguments["appName"])

        val openGmail = parser.parse("Open Gmail")
        assertEquals(AssistantIntent.OPEN_APPLICATION, openGmail.intent)
        assertEquals("gmail", openGmail.arguments["appName"])

        val numberOfSplit = parser.parse("number of do the ded")
        assertEquals(AssistantIntent.FIND_CONTACT, numberOfSplit.intent)
    }

    @Test
    fun testBlankQueryFallback() {
        val cmd = parser.parse("   ")
        assertEquals(AssistantIntent.UNKNOWN, cmd.intent)
        assertEquals(0.0f, cmd.confidenceScore, 0.001f)
    }
}
