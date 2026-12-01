package com.mnemo.connectors.framework

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.connector.CalendarConnector
import com.mnemo.core.model.connector.CallLogConnector
import com.mnemo.core.model.connector.ConnectorCapability
import com.mnemo.core.model.connector.ConnectorDescriptor
import com.mnemo.core.model.connector.ContactsConnector
import com.mnemo.core.model.connector.DataSensitivity
import com.mnemo.core.model.connector.FilesConnector
import com.mnemo.core.model.connector.InstalledAppsConnector
import com.mnemo.core.model.connector.MnemoConnector
import com.mnemo.core.model.connector.NotificationsConnector

class ContactsMnemoConnector(private val delegate: ContactsConnector) : MnemoConnector {
    override val descriptor = ConnectorDescriptor(
        id = "contacts",
        displayName = "Contacts",
        sourceType = DataSourceType.CONTACT,
        capabilities = setOf(ConnectorCapability.SEARCH, ConnectorCapability.INDEX_LOCAL, ConnectorCapability.LAUNCH_ACTION),
        requiredPermissions = listOf("android.permission.READ_CONTACTS"),
        dataSensitivity = DataSensitivity.MEDIUM
    )
    override suspend fun isPermissionGranted(): Boolean = delegate.hasPermission()
}

class CalendarMnemoConnector(private val delegate: CalendarConnector) : MnemoConnector {
    override val descriptor = ConnectorDescriptor(
        id = "calendar",
        displayName = "Calendar",
        sourceType = DataSourceType.CALENDAR,
        capabilities = setOf(ConnectorCapability.SEARCH, ConnectorCapability.INDEX_LOCAL, ConnectorCapability.CREATE_ITEM),
        requiredPermissions = listOf("android.permission.READ_CALENDAR"),
        dataSensitivity = DataSensitivity.MEDIUM
    )
    override suspend fun isPermissionGranted(): Boolean = delegate.hasPermission()
}

class CallLogMnemoConnector(private val delegate: CallLogConnector) : MnemoConnector {
    override val descriptor = ConnectorDescriptor(
        id = "call_log",
        displayName = "Call History",
        sourceType = DataSourceType.CALL_LOG,
        capabilities = setOf(ConnectorCapability.SEARCH, ConnectorCapability.READ_RECENT, ConnectorCapability.INDEX_LOCAL),
        requiredPermissions = listOf("android.permission.READ_CALL_LOG"),
        dataSensitivity = DataSensitivity.HIGH
    )
    override suspend fun isPermissionGranted(): Boolean = delegate.hasPermission()
}

class NotificationsMnemoConnector(private val delegate: NotificationsConnector) : MnemoConnector {
    override val descriptor = ConnectorDescriptor(
        id = "notifications",
        displayName = "Notifications & Messages",
        sourceType = DataSourceType.MESSAGE,
        capabilities = setOf(ConnectorCapability.SEARCH, ConnectorCapability.READ_RECENT, ConnectorCapability.INDEX_LOCAL),
        requiredPermissions = listOf("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"),
        dataSensitivity = DataSensitivity.HIGH,
        limitations = "Requires Notification Access in Android Settings; sensitive OTP/banking messages filtered locally."
    )
    override suspend fun isPermissionGranted(): Boolean = delegate.hasPermission()
}

class FilesMnemoConnector(private val delegate: FilesConnector) : MnemoConnector {
    override val descriptor = ConnectorDescriptor(
        id = "files",
        displayName = "Local Documents & PDFs",
        sourceType = DataSourceType.FILE,
        capabilities = setOf(ConnectorCapability.SEARCH, ConnectorCapability.INDEX_LOCAL, ConnectorCapability.IMPORT_ARCHIVE),
        requiredPermissions = listOf("SAF Document Picker"),
        dataSensitivity = DataSensitivity.MEDIUM,
        limitations = "Full text extraction uses user-granted SAF document/folder grants."
    )
    override suspend fun isPermissionGranted(): Boolean = delegate.hasPermission()
}

class InstalledAppsMnemoConnector(private val delegate: InstalledAppsConnector) : MnemoConnector {
    override val descriptor = ConnectorDescriptor(
        id = "installed_apps",
        displayName = "Installed Apps Launcher",
        sourceType = DataSourceType.INSTALLED_APP,
        capabilities = setOf(ConnectorCapability.SEARCH, ConnectorCapability.LAUNCH_ACTION),
        requiredPermissions = emptyList(),
        dataSensitivity = DataSensitivity.LOW
    )
    override suspend fun isPermissionGranted(): Boolean = true
}

class VoiceCallingMnemoConnector(private val contactsConnector: ContactsConnector) : MnemoConnector {
    override val descriptor = ConnectorDescriptor(
        id = "voice_calling",
        displayName = "Direct Voice Calling",
        sourceType = DataSourceType.CONTACT,
        capabilities = setOf(ConnectorCapability.LAUNCH_ACTION),
        requiredPermissions = listOf("android.permission.CALL_PHONE"),
        dataSensitivity = DataSensitivity.MEDIUM,
        limitations = "When granted, saying 'Call Dadu' dials directly; otherwise opens pre-filled phone dialer."
    )
    override suspend fun isPermissionGranted(): Boolean = contactsConnector.hasCallPermission()
}

/**
 * Unconfigured optional cloud connector scaffolds (Gmail, Google Drive, Google Calendar).
 * Never emits placeholder/fake user records; requires real OAuth 2.0 configuration in hybrid builds.
 */
class UnconfiguredCloudConnector(
    id: String,
    displayName: String,
    sourceType: DataSourceType,
    capabilities: Set<ConnectorCapability>,
    limitations: String
) : MnemoConnector {
    override val descriptor = ConnectorDescriptor(
        id = id,
        displayName = displayName,
        sourceType = sourceType,
        capabilities = capabilities,
        requiredPermissions = listOf("OAuth 2.0 Authorization (Not Configured)"),
        isOnline = true,
        dataSensitivity = DataSensitivity.HIGH,
        limitations = limitations
    )
    override suspend fun isPermissionGranted(): Boolean = false
    override suspend fun isAvailable(): Boolean = false
}

object DefaultConnectorRegistrar {
    fun registerAll(
        registry: ConnectorRegistry,
        contactsConnector: ContactsConnector,
        calendarConnector: CalendarConnector,
        callLogConnector: CallLogConnector,
        notificationsConnector: NotificationsConnector,
        filesConnector: FilesConnector,
        installedAppsConnector: InstalledAppsConnector
    ) {
        registry.register(ContactsMnemoConnector(contactsConnector))
        registry.register(CalendarMnemoConnector(calendarConnector))
        registry.register(CallLogMnemoConnector(callLogConnector))
        registry.register(NotificationsMnemoConnector(notificationsConnector))
        registry.register(FilesMnemoConnector(filesConnector))
        registry.register(InstalledAppsMnemoConnector(installedAppsConnector))
        registry.register(VoiceCallingMnemoConnector(contactsConnector))

        // Optional OAuth cloud integrations (clearly marked Not Configured)
        registry.register(
            UnconfiguredCloudConnector(
                id = "google_gmail_oauth",
                displayName = "Gmail (Optional Cloud)",
                sourceType = DataSourceType.MESSAGE,
                capabilities = setOf(ConnectorCapability.SEARCH),
                limitations = "OAuth Client ID not configured. Offline-first sources are unaffected."
            )
        )
        registry.register(
            UnconfiguredCloudConnector(
                id = "google_drive_oauth",
                displayName = "Google Drive (Optional Cloud)",
                sourceType = DataSourceType.FILE,
                capabilities = setOf(ConnectorCapability.SEARCH),
                limitations = "OAuth Client ID not configured. Use local SAF document picker instead."
            )
        )
    }
}
