package com.mnemo.core.database

import com.mnemo.core.database.entity.RelationshipMappingEntity
import com.mnemo.core.model.vault.RelationshipMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class RelationshipMappingEntityTest {

    @Test
    fun normalizeKey_preservesLegacyDefaultAndIsolatesCustomAccounts() {
        assertEquals("the do", RelationshipMappingEntity.normalizeKey("  The Do ", RelationshipMapping.DEFAULT_ACCOUNT_ID))
        assertEquals("work::the do", RelationshipMappingEntity.normalizeKey("The Do", "Work"))
        assertNotEquals(
            RelationshipMappingEntity.normalizeKey("the do", "default"),
            RelationshipMappingEntity.normalizeKey("the do", "user_2")
        )
    }

    @Test
    fun roundTripEntityPreservesContextTypeAccountAndUsageCount() {
        val domain = RelationshipMapping(
            alias = "the do",
            contactId = "42",
            contactName = "Dadu",
            phoneNumber = "+919876543210",
            confirmedByUser = true,
            accountId = "acct_home",
            contextType = RelationshipMapping.CONTEXT_CONTACT,
            usageCount = 5
        )
        val entity = RelationshipMappingEntity.fromDomainModel(domain)
        val restored = entity.toDomainModel()

        assertEquals("acct_home::the do", entity.aliasKey)
        assertEquals("the do", restored.alias)
        assertEquals("Dadu", restored.contactName)
        assertEquals("acct_home", restored.accountId)
        assertEquals(5, restored.usageCount)
    }
}
