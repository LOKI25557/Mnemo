package com.mnemo.connectors

import com.mnemo.connectors.contacts.ContactNameMatcher
import com.mnemo.connectors.files.FileContentUtils
import com.mnemo.connectors.framework.CapabilityResolver
import com.mnemo.connectors.framework.ConnectorManager
import com.mnemo.connectors.framework.ConnectorRegistry
import com.mnemo.connectors.framework.PermissionPolicy
import com.mnemo.connectors.framework.StoredConnectorConfig
import com.mnemo.connectors.framework.UnconfiguredCloudConnector
import com.mnemo.connectors.notifications.NotificationFilterConfig
import com.mnemo.connectors.notifications.NotificationFilterDecision
import com.mnemo.connectors.notifications.NotificationFilterPolicy
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.connector.ConnectorCapability
import com.mnemo.core.model.connector.ConnectorDescriptor
import com.mnemo.core.model.connector.ConnectorSyncState
import com.mnemo.core.model.connector.MnemoConnector
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectorsUnitTest {

    @Test
    fun notificationFilterBlocksDefaultSystemPackages() {
        val decision = NotificationFilterPolicy.evaluate(
            packageName = "com.android.systemui",
            title = "Battery low",
            text = "15% remaining",
            config = NotificationFilterConfig()
        )
        assertTrue(decision is NotificationFilterDecision.Reject)
        assertEquals("package_denied", (decision as NotificationFilterDecision.Reject).reason)
    }

    @Test
    fun notificationFilterEnforcesAllowlistWhenConfigured() {
        val config = NotificationFilterConfig(allowlistPackages = setOf("com.whatsapp"))
        assertTrue(
            NotificationFilterPolicy.evaluate("com.whatsapp", "Rahul", "Let's meet at 5pm", config)
                is NotificationFilterDecision.Allow
        )
        val blocked = NotificationFilterPolicy.evaluate("org.telegram.messenger", "Bob", "Hi", config)
        assertTrue(blocked is NotificationFilterDecision.Reject)
        assertEquals("not_in_allowlist", (blocked as NotificationFilterDecision.Reject).reason)
    }

    @Test
    fun notificationFilterBlocksOtpAndBankingAlertsWhenExcludeSensitiveEnabled() {
        val config = NotificationFilterConfig(excludeSensitive = true)
        val otp = NotificationFilterPolicy.evaluate(
            packageName = "com.google.android.apps.messaging",
            title = "VM-BANK",
            text = "Your OTP is 482910 for login. Do not share this code.",
            config = config
        )
        val debit = NotificationFilterPolicy.evaluate(
            packageName = "com.google.android.apps.messaging",
            title = "HDFC",
            text = "A/C XX1234 debited by INR 2500.00",
            config = config
        )
        assertTrue(otp is NotificationFilterDecision.Reject)
        assertTrue(debit is NotificationFilterDecision.Reject)

        val relaxed = NotificationFilterConfig(excludeSensitive = false)
        assertTrue(
            NotificationFilterPolicy.evaluate(
                packageName = "com.google.android.apps.messaging",
                title = "VM-BANK",
                text = "Your OTP is 482910",
                config = relaxed
            ) is NotificationFilterDecision.Allow
        )
    }

    @Test
    fun notificationDedupHashIsCaseAndWhitespaceInsensitive() {
        val first = NotificationFilterPolicy.computeDedupHash("com.whatsapp", "Rahul", "Meet at   5 PM")
        val second = NotificationFilterPolicy.computeDedupHash("COM.WHATSAPP", "rahul", "meet at 5 pm")
        val different = NotificationFilterPolicy.computeDedupHash("com.whatsapp", "Rahul", "Meet at 6 PM")
        assertEquals(first, second)
        assertNotEquals(first, different)
    }

    @Test
    fun fileContentUtilsNormalizesAndHashesProperly() {
        assertTrue(FileContentUtils.isSupportedTextExtension(".TXT"))
        assertTrue(FileContentUtils.isPdfExtension("PDF", null))
        assertTrue(FileContentUtils.isPdfExtension("bin", "application/pdf"))
        assertFalse(FileContentUtils.isSupportedTextExtension("exe"))

        val normalized = FileContentUtils.normalizeExtractedText("Hello   world\r\n\r\n\r\nLine 2", maxChars = 100)
        assertEquals("Hello world\n\nLine 2", normalized)
        assertEquals(64, FileContentUtils.computeSha256(normalized).length)
    }

    @Test
    fun connectorRegistryAndManagerTrackCapabilitiesAndUnconfiguredCloudState() = runTest {
        val localConnector = object : MnemoConnector {
            override val descriptor = ConnectorDescriptor(
                id = "contacts",
                displayName = "Contacts",
                sourceType = DataSourceType.CONTACT,
                capabilities = setOf(ConnectorCapability.SEARCH, ConnectorCapability.INDEX_LOCAL),
                requiredPermissions = listOf("READ_CONTACTS")
            )
            override suspend fun isPermissionGranted() = true
        }
        val cloudConnector = UnconfiguredCloudConnector(
            id = "google_gmail_oauth",
            displayName = "Gmail",
            sourceType = DataSourceType.MESSAGE,
            capabilities = setOf(ConnectorCapability.SEARCH),
            limitations = "Not configured"
        )

        val registry = ConnectorRegistry().apply {
            register(localConnector)
            register(cloudConnector)
        }
        val configs = mutableMapOf<String, StoredConnectorConfig>()
        val manager = ConnectorManager(
            registry = registry,
            loadStoredConfig = { configs[it] },
            saveStoredConfig = { configs[it.connectorId] = it },
            countIndexedForSource = { if (it == DataSourceType.CONTACT) 12 else 0 }
        )

        val statuses = manager.refreshStatuses()
        assertEquals(2, statuses.size)
        val contactsStatus = statuses.first { it.descriptor.id == "contacts" }
        val gmailStatus = statuses.first { it.descriptor.id == "google_gmail_oauth" }

        assertEquals(12, contactsStatus.indexedCount)
        assertEquals(ConnectorSyncState.IDLE, contactsStatus.syncState)
        assertFalse(gmailStatus.isConfigured)
        assertEquals(ConnectorSyncState.NOT_CONFIGURED, gmailStatus.syncState)
        assertTrue(manager.getAvailableCapabilities().contains(ConnectorCapability.SEARCH))

        assertFalse(PermissionPolicy.isCloudPermitted(cloudConnector.descriptor, isHybridFlavor = false, cloudEnabledByUser = true))
        assertTrue(PermissionPolicy.isCloudPermitted(cloudConnector.descriptor, isHybridFlavor = true, cloudEnabledByUser = true))
    }

    @Test
    fun contactNameMatcherHandlesVoskPhoneticSpellingsAndEmojis() {
        assertTrue(ContactNameMatcher.score("dadu", "Dadu 🫵 🫵") >= 0.9f)
        assertTrue(ContactNameMatcher.score("dadoo", "Dadu 🫵 🫵") >= 0.8f)
        assertTrue(ContactNameMatcher.score("dad do", "Dadu") >= 0.8f)
        assertTrue(ContactNameMatcher.score("do the ded", "Dadu") >= 0.8f)
        assertTrue(ContactNameMatcher.score("do the ded", "Dadu") > ContactNameMatcher.score("do the ded", "Dad"))
        assertTrue(ContactNameMatcher.score("the do", "Dadu") >= 0.85f)
        assertTrue(ContactNameMatcher.score("emma", "Amma") >= 0.85f)
        assertTrue(ContactNameMatcher.score("upper", "Appa") >= 0.85f)
        assertTrue(ContactNameMatcher.score("dadu", "SciX: Daduuu") >= 0.85f)
        assertTrue(ContactNameMatcher.score("mums", "Mum ❤️") >= 0.9f)
        assertTrue(ContactNameMatcher.score("his mama", "Mama") >= 0.9f)
        assertTrue(ContactNameMatcher.score("dadu", "Random Person") < 0.45f)
        // Regression: short relationship names like "mom" must not fuzzy-match unrelated names like "Tom" or "Sam"
        assertTrue(ContactNameMatcher.score("mom", "Tom") < 0.4f)
        assertTrue(ContactNameMatcher.score("mom", "Sam Patel") < 0.4f)
        assertTrue(ContactNameMatcher.score("mom", "Mom ❤️") >= 0.95f)
    }
}
