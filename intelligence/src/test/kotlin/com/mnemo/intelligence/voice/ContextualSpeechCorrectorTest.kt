package com.mnemo.intelligence.voice

import com.mnemo.core.model.AssistantIntent
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.ContactsConnector
import com.mnemo.core.model.connector.InstalledAppsConnector
import com.mnemo.core.model.vault.PersonAlbumMapping
import com.mnemo.core.model.vault.RelationshipMapping
import com.mnemo.core.model.vault.RelationshipMappingRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextualSpeechCorrectorTest {

    private val corrector = ContextualSpeechCorrector()

    private fun sampleVocabulary(
        contacts: List<ContactVocabularyEntry> = listOf(
            ContactVocabularyEntry("c1", "Dadu", nicknames = listOf("Grandpa"), primaryPhone = "+919876543210"),
            ContactVocabularyEntry("c2", "Amma", nicknames = listOf("Mom"), primaryPhone = "+919876500001"),
            ContactVocabularyEntry("c3", "Appa", nicknames = listOf("Dad"), primaryPhone = "+919876500002"),
            ContactVocabularyEntry("c4", "Ajji", primaryPhone = "+919876500003"),
            ContactVocabularyEntry("c5", "Ajja", primaryPhone = "+919876500004")
        ),
        apps: List<AppVocabularyEntry> = listOf(
            AppVocabularyEntry("com.whatsapp", "WhatsApp"),
            AppVocabularyEntry("com.instagram.android", "Instagram"),
            AppVocabularyEntry("com.google.android.gm", "Gmail"),
            AppVocabularyEntry("com.google.android.youtube", "YouTube"),
            AppVocabularyEntry("com.phonepe.app", "PhonePe"),
            AppVocabularyEntry("com.spotify.music", "Spotify")
        ),
        aliases: List<RelationshipMapping> = emptyList()
    ) = ContextualVocabularySnapshot(
        contacts = contacts,
        apps = apps,
        confirmedAliases = aliases
    )

    @Test
    fun recoversDaduFromTheDoOnlyInContactCommandContext() {
        val vocab = sampleVocabulary()

        val callRes = corrector.correct("Call the do", vocab)
        assertEquals(AssistantIntent.CALL_CONTACT, callRes.detectedIntent)
        assertEquals(CorrectionDecisionKind.AUTO_APPLIED, callRes.decision)
        assertEquals("Call Dadu", callRes.correctedTranscript)
        assertEquals("Dadu", callRes.selectedCandidate?.targetLabel)
        assertEquals("Call the do", callRes.rawTranscript)

        val numberRes = corrector.correct("Get the do's number", vocab)
        assertEquals(AssistantIntent.FIND_CONTACT, numberRes.detectedIntent)
        assertEquals("Dadu", numberRes.selectedCandidate?.targetLabel)
        assertEquals(CorrectionDecisionKind.AUTO_APPLIED, numberRes.decision)
    }

    @Test
    fun doesNotModifyLegitimateTheDoInUnrelatedSentences() {
        val vocab = sampleVocabulary()

        val res1 = corrector.correct("What is the do list for tomorrow?", vocab)
        assertEquals(CorrectionDecisionKind.UNCHANGED, res1.decision)
        assertEquals("What is the do list for tomorrow?", res1.correctedTranscript)

        val res2 = corrector.correct("Follow the do and don't rules in the project document", vocab)
        assertEquals(CorrectionDecisionKind.UNCHANGED, res2.decision)
        assertFalse(res2.correctedTranscript.contains("Dadu", ignoreCase = true))

        val res3 = corrector.correct("Find the do and don't document", vocab)
        assertEquals(CorrectionDecisionKind.UNCHANGED, res3.decision)
        assertFalse(res3.correctedTranscript.contains("Dadu", ignoreCase = true))
    }

    @Test
    fun neverInventsContactThatDoesNotExistOnDevice() {
        val emptyContactsVocab = sampleVocabulary(contacts = emptyList(), aliases = emptyList())
        val res = corrector.correct("Call the do", emptyContactsVocab)
        assertEquals(CorrectionDecisionKind.UNCHANGED, res.decision)
        assertNull(res.selectedCandidate)
        assertEquals("Call the do", res.correctedTranscript)
    }

    @Test
    fun recoversIndianRegionalNamesAndInstalledApps() {
        val vocab = sampleVocabulary()

        val amma = corrector.correct("Call Emma", vocab)
        assertEquals(CorrectionDecisionKind.AUTO_APPLIED, amma.decision)
        assertEquals("Call Amma", amma.correctedTranscript)

        val appa = corrector.correct("Call upper", vocab)
        assertEquals(CorrectionDecisionKind.AUTO_APPLIED, appa.decision)
        assertEquals("Call Appa", appa.correctedTranscript)

        val whatsapp = corrector.correct("Open what's up", vocab)
        assertEquals(AssistantIntent.OPEN_APPLICATION, whatsapp.detectedIntent)
        assertEquals(CorrectionDecisionKind.AUTO_APPLIED, whatsapp.decision)
        assertEquals("Open WhatsApp", whatsapp.correctedTranscript)

        val phonepe = corrector.correct("Open phone pay", vocab)
        assertEquals(AssistantIntent.OPEN_APPLICATION, phonepe.detectedIntent)
        assertEquals(CorrectionDecisionKind.AUTO_APPLIED, phonepe.decision)
        assertEquals("Open PhonePe", phonepe.correctedTranscript)
    }

    @Test
    fun asksConfirmationWhenConfidenceIsMediumOrAmbiguous() {
        val vocab = sampleVocabulary(
            contacts = listOf(
                ContactVocabularyEntry("c1", "Dadu"),
                ContactVocabularyEntry("c2", "Dada")
            )
        )
        // Ambiguous partial match ("dad") close to both Dadu and Dada -> asks instead of blindly auto-calling
        val res = corrector.correct("Call dadu?", vocab)
        assertNotNull(res)
        val ambiguous = corrector.correct("Call dadd", vocab)
        assertEquals(CorrectionDecisionKind.NEEDS_CONFIRMATION, ambiguous.decision)
        assertNotNull(ambiguous.confirmationPrompt)
        assertTrue(ambiguous.confirmationPrompt!!.startsWith("Did you mean "))
    }

    @Test
    fun reranksRecognitionAlternativesUsingContextualVocabulary() {
        val vocab = sampleVocabulary()
        val res = corrector.correct(
            rawTranscript = "Call the door",
            vocabulary = vocab,
            alternatives = listOf("Call the door", "Call Dadu", "Call the dog")
        )
        assertEquals("Dadu", res.selectedCandidate?.targetLabel)
        assertTrue(res.correctedTranscript.contains("Dadu"))
    }

    @Test
    fun confirmedAliasesIsolateByAccountAndAreReusedWithoutRepeating() = runTest {
        val stored = mutableMapOf<String, RelationshipMapping>()
        val repo = object : RelationshipMappingRepository {
            private fun key(alias: String, acc: String) = "${acc.lowercase()}::${alias.lowercase()}"
            override suspend fun upsertRelationship(mapping: RelationshipMapping) {
                if (mapping.confirmedByUser) stored[key(mapping.alias, mapping.accountId)] = mapping
            }
            override suspend fun findByAlias(alias: String, accountId: String) = stored[key(alias, accountId)]
            override suspend fun getAllRelationships(accountId: String) = stored.values.filter { it.accountId == accountId }
            override suspend fun getAliasesForContact(contactId: String, accountId: String) =
                stored.values.filter { it.contactId == contactId && it.accountId == accountId }
            override suspend fun renameAlias(oldAlias: String, newAlias: String, accountId: String): Boolean {
                val cur = stored.remove(key(oldAlias, accountId)) ?: return false
                stored[key(newAlias, accountId)] = cur.copy(alias = newAlias)
                return true
            }
            override suspend fun deleteRelationship(alias: String, accountId: String) = stored.remove(key(alias, accountId)) != null
            override suspend fun resetRelationships(accountId: String): Int {
                val before = stored.size
                stored.entries.removeIf { it.value.accountId == accountId }
                return before - stored.size
            }
            override suspend fun incrementUsage(alias: String, accountId: String) {}
            override suspend fun upsertPersonAlbum(mapping: PersonAlbumMapping) {}
            override suspend fun findAlbumsForAlias(alias: String) = emptyList<PersonAlbumMapping>()
            override suspend fun getAllPersonAlbums() = emptyList<PersonAlbumMapping>()
            override suspend fun deletePersonAlbum(alias: String, albumName: String) = false
        }

        repo.upsertRelationship(
            RelationshipMapping(
                alias = "nanu",
                contactId = "c_custom",
                contactName = "Rajesh Grandfather",
                confirmedByUser = true,
                accountId = "work"
            )
        )

        val fakeContacts = object : ContactsConnector {
            override suspend fun hasPermission() = true
            override suspend fun searchContacts(query: String) = listOf(
                MemoryItem("c_custom", DataSourceType.CONTACT, "Rajesh Grandfather", "Phone: +911111111111")
            )
            override suspend fun getContactById(id: String) = null
        }
        val fakeApps = object : InstalledAppsConnector {
            override suspend fun getInstalledApps() = emptyList<MemoryItem>()
            override suspend fun findAppByName(appName: String) = null
            override suspend fun openApp(packageName: String) = false
        }

        val builder = ContextualVocabularyBuilder(fakeContacts, fakeApps, repo)
        val workVocab = builder.getSnapshot(accountId = "work")
        val personalVocab = builder.getSnapshot(accountId = "personal")

        val workMatch = corrector.correct("Call nanu", workVocab)
        assertEquals(CorrectionDecisionKind.AUTO_APPLIED, workMatch.decision)
        assertEquals("Rajesh Grandfather", workMatch.selectedCandidate?.targetLabel)

        val personalMatch = corrector.correct("Call nanu", personalVocab)
        assertFalse(personalMatch.selectedCandidate?.targetLabel == "Rajesh Grandfather")
    }

    @Test
    fun testStandaloneShortPhraseResolvesMisheardContactName() {
        val result = corrector.correct(
            rawTranscript = "the do",
            vocabulary = sampleVocabulary()
        )

        assertNotNull(result.selectedCandidate)
        assertEquals("Dadu", result.selectedCandidate?.targetLabel)
        assertTrue(
            result.decision == CorrectionDecisionKind.AUTO_APPLIED ||
                result.decision == CorrectionDecisionKind.NEEDS_CONFIRMATION
        )
    }

    @Test
    fun testMisheardLocationResolvesToLokeshContactOrNickname() {
        val vocabWithLokesh = ContextualVocabularySnapshot(
            contacts = listOf(
                ContactVocabularyEntry("c_lokesh", "Lokesh", primaryPhone = "+91 9988776655"),
                ContactVocabularyEntry("c_rahul", "Rahul Sharma", primaryPhone = "+91 9876543210")
            )
        )

        val callRes = corrector.correct("Call location", vocabWithLokesh)
        assertEquals("Lokesh", callRes.selectedCandidate?.targetLabel)
        assertEquals(CorrectionDecisionKind.AUTO_APPLIED, callRes.decision)
        assertEquals("Call Lokesh", callRes.correctedTranscript)

        val questionRes = corrector.correct("who is location", vocabWithLokesh)
        assertEquals("Lokesh", questionRes.selectedCandidate?.targetLabel)
    }
}
