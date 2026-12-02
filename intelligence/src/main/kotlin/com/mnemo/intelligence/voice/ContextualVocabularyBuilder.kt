package com.mnemo.intelligence.voice

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.connector.ContactsConnector
import com.mnemo.core.model.connector.InstalledAppsConnector
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.core.model.vault.RelationshipMapping
import com.mnemo.core.model.vault.RelationshipMappingRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

data class ContactVocabularyEntry(
    val contactId: String,
    val displayName: String,
    val nicknames: List<String> = emptyList(),
    val primaryPhone: String? = null
)

data class AppVocabularyEntry(
    val packageName: String,
    val label: String,
    val aliases: List<String> = emptyList()
)

data class ContextualVocabularySnapshot(
    val accountId: String = RelationshipMapping.DEFAULT_ACCOUNT_ID,
    val contacts: List<ContactVocabularyEntry> = emptyList(),
    val apps: List<AppVocabularyEntry> = emptyList(),
    val confirmedAliases: List<RelationshipMapping> = emptyList(),
    val regionalTerms: Set<String> = DEFAULT_REGIONAL_TERMS,
    val commandWords: Set<String> = DEFAULT_COMMAND_WORDS,
    val builtAtMs: Long = System.currentTimeMillis()
) {
    fun allWordsForGrammar(): List<String> {
        val terms = linkedSetOf<String>()
        terms.addAll(commandWords)
        terms.addAll(regionalTerms.map { it.lowercase(Locale.ROOT) })
        contacts.forEach { c ->
            terms.add(c.displayName)
            terms.addAll(c.nicknames)
        }
        apps.forEach { a ->
            terms.add(a.label)
            terms.addAll(a.aliases)
        }
        confirmedAliases.forEach { m ->
            terms.add(m.alias)
            terms.add(m.contactName)
        }
        return terms.toList()
    }

    companion object {
        val DEFAULT_REGIONAL_TERMS = setOf(
            "dadu", "amma", "appa", "ajji", "ajja", "dada", "dadi",
            "nana", "nani", "chacha", "mama", "bhai", "didi", "dad", "mom"
        )
        val DEFAULT_COMMAND_WORDS = setOf(
            "call", "dial", "find", "get", "show", "open", "launch",
            "number", "phone", "contact", "messages", "notifications",
            "whatsapp", "instagram", "gmail", "youtube", "phonepe",
            "google pay", "spotify", "telegram", "calculator", "camera",
            "upcoming", "events", "yesterday", "last month", "document"
        )
    }
}

/**
 * Builds and incrementally caches an on-device contextual vocabulary from authorized contacts,
 * contact nicknames, confirmed aliases, installed application labels, and regional terms.
 */
class ContextualVocabularyBuilder(
    private val contactsConnector: ContactsConnector? = null,
    private val appsConnector: InstalledAppsConnector? = null,
    private val relationshipRepository: RelationshipMappingRepository? = null,
    private val memoryRepository: MemoryRepository? = null,
    private val cacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
    private val extraContactNamesProvider: () -> List<String> = { emptyList() }
) {
    private val mutex = Mutex()
    private val cachedSnapshots = mutableMapOf<String, ContextualVocabularySnapshot>()
    private var contactsDirty = true
    private var appsDirty = true
    private var aliasesDirty = true

    fun invalidate() {
        contactsDirty = true
        appsDirty = true
        aliasesDirty = true
        cachedSnapshots.clear()
    }

    fun invalidateAliases() {
        aliasesDirty = true
        cachedSnapshots.clear()
    }

    fun invalidateContacts() {
        contactsDirty = true
        cachedSnapshots.clear()
    }

    suspend fun getSnapshot(
        accountId: String = RelationshipMapping.DEFAULT_ACCOUNT_ID,
        forceRefresh: Boolean = false
    ): ContextualVocabularySnapshot = mutex.withLock {
        val normalizedAccount = accountId.trim().lowercase(Locale.ROOT)
            .ifBlank { RelationshipMapping.DEFAULT_ACCOUNT_ID }
        val now = System.currentTimeMillis()
        val existing = cachedSnapshots[normalizedAccount]
        val isFresh = existing != null &&
            !forceRefresh &&
            !contactsDirty &&
            !appsDirty &&
            !aliasesDirty &&
            (now - existing.builtAtMs) < cacheTtlMs
        if (isFresh && existing != null) {
            return@withLock existing
        }

        val contacts = loadContactEntries(existing)
        val apps = loadAppEntries(existing)
        val aliases = runCatching {
            relationshipRepository?.getAllRelationships(normalizedAccount).orEmpty()
        }.getOrDefault(existing?.confirmedAliases.orEmpty())

        contactsDirty = false
        appsDirty = false
        aliasesDirty = false

        val snapshot = ContextualVocabularySnapshot(
            accountId = normalizedAccount,
            contacts = contacts,
            apps = apps,
            confirmedAliases = aliases,
            builtAtMs = now
        )
        cachedSnapshots[normalizedAccount] = snapshot
        snapshot
    }

    private suspend fun loadContactEntries(
        previous: ContextualVocabularySnapshot?
    ): List<ContactVocabularyEntry> {
        if (!contactsDirty && previous != null && previous.contacts.isNotEmpty()) {
            return previous.contacts
        }
        val entries = linkedMapOf<String, ContactVocabularyEntry>()

        // Load from device contacts via ContactsConnector getContacts(limit) if exposed, else query common terms
        val connector = contactsConnector
        if (connector != null && runCatching { connector.hasPermission() }.getOrDefault(false)) {
            val connectorItems = runCatching {
                connector.listAllContacts(2000).ifEmpty { connector.searchContacts("a") }
            }.getOrDefault(emptyList())

            for (item in connectorItems) {
                val cid = item.metadata["contactId"] ?: item.id
                val nicks = item.metadata["nicknames"]
                    ?.split("|")
                    ?.map { it.trim() }
                    ?.filter { it.isNotBlank() }
                    .orEmpty()
                entries[cid] = ContactVocabularyEntry(
                    contactId = cid,
                    displayName = item.title,
                    nicknames = nicks,
                    primaryPhone = item.metadata["primaryPhone"]
                )
            }
        }

        // Supplement with user profile / nickname and recent memory person names
        extraContactNamesProvider()
            .map { it.trim() }
            .filter { it.length >= 2 }
            .forEach { profileName ->
                val alreadyExists = entries.values.any {
                    it.displayName.equals(profileName, ignoreCase = true) ||
                        it.nicknames.any { nick -> nick.equals(profileName, ignoreCase = true) }
                }
                if (!alreadyExists) {
                    val pid = "profile_${profileName.lowercase(Locale.ROOT)}"
                    entries[pid] = ContactVocabularyEntry(
                        contactId = pid,
                        displayName = profileName
                    )
                }
            }

        // Supplement with local contact & people memories
        val repo = memoryRepository
        if (repo != null) {
            val contactMemories = runCatching {
                repo.getBySource(DataSourceType.CONTACT, limit = 150) +
                    repo.getAll(limit = 150).filter { !it.personName.isNullOrBlank() }
            }.getOrDefault(emptyList())
            for (mem in contactMemories) {
                if (!entries.containsKey(mem.id)) {
                    entries[mem.id] = ContactVocabularyEntry(
                        contactId = mem.id,
                        displayName = mem.personName?.takeIf { it.isNotBlank() } ?: mem.title
                    )
                }
            }
        }

        return entries.values.toList()
    }

    private suspend fun loadAppEntries(
        previous: ContextualVocabularySnapshot?
    ): List<AppVocabularyEntry> {
        if (!appsDirty && previous != null && previous.apps.isNotEmpty()) {
            return previous.apps
        }
        val connector = appsConnector ?: return emptyList()
        val apps = runCatching { connector.getInstalledApps() }.getOrDefault(emptyList())
        return apps.map { app ->
            val aliases = app.metadata["aliases"]
                ?.split("|")
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                .orEmpty()
            AppVocabularyEntry(
                packageName = app.id,
                label = app.title,
                aliases = aliases
            )
        }
    }

    companion object {
        const val DEFAULT_CACHE_TTL_MS = 120_000L
    }
}
