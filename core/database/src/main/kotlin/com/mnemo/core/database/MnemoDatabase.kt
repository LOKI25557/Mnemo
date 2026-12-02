package com.mnemo.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.mnemo.core.database.dao.ArchiveMetadataDao
import com.mnemo.core.database.dao.AuditLogDao
import com.mnemo.core.database.dao.ConnectorSettingDao
import com.mnemo.core.database.dao.MemoryDao
import com.mnemo.core.database.dao.MemoryEmbeddingDao
import com.mnemo.core.database.dao.ReminderDao
import com.mnemo.core.database.dao.TelemetryEventDao
import com.mnemo.core.database.entity.ArchiveMetadataEntity
import com.mnemo.core.database.entity.AuditLogEntity
import com.mnemo.core.database.entity.ConnectorSettingEntity
import com.mnemo.core.database.entity.FtsMemoryEntity
import com.mnemo.core.database.entity.MemoryEmbeddingEntity
import com.mnemo.core.database.entity.MemoryEntity
import com.mnemo.core.database.entity.PersonAlbumMappingEntity
import com.mnemo.core.database.entity.RelationshipMappingDao
import com.mnemo.core.database.entity.RelationshipMappingEntity
import com.mnemo.core.database.entity.ReminderEntity
import com.mnemo.core.database.entity.TelemetryEventEntity
import com.mnemo.core.database.migration.DatabasePlaintextMigrator
import com.mnemo.core.database.security.DatabaseEncryptionKeyProvider
import kotlinx.coroutines.delay
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Main Room database definition for Mnemo on-device storage.
 *
 * Fully encrypted at rest via SQLCipher with 256-bit AES passphrase
 * protected by hardware-backed Android Keystore.
 */
@Database(
    entities = [
        MemoryEntity::class,
        AuditLogEntity::class,
        FtsMemoryEntity::class,
        ReminderEntity::class,
        MemoryEmbeddingEntity::class,
        ConnectorSettingEntity::class,
        RelationshipMappingEntity::class,
        PersonAlbumMappingEntity::class,
        ArchiveMetadataEntity::class,
        TelemetryEventEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class MnemoDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao
    abstract fun auditLogDao(): AuditLogDao
    abstract fun reminderDao(): ReminderDao
    abstract fun memoryEmbeddingDao(): MemoryEmbeddingDao
    abstract fun connectorSettingDao(): ConnectorSettingDao
    abstract fun relationshipMappingDao(): RelationshipMappingDao
    abstract fun archiveMetadataDao(): ArchiveMetadataDao
    abstract fun telemetryEventDao(): TelemetryEventDao

    fun runMaintenance() {
        try {
            openHelper.writableDatabase.execSQL("PRAGMA optimize")
        } catch (_: Exception) {}
    }

    companion object {
        const val DATABASE_NAME = "mnemo_local.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reminders` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `due_at` INTEGER,
                        `status` TEXT NOT NULL,
                        `source_memory_id` TEXT,
                        `source_uri` TEXT NOT NULL,
                        `person_name` TEXT,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reminders_status` ON `reminders` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reminders_due_at` ON `reminders` (`due_at`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `memory_embeddings` (
                        `id` TEXT NOT NULL,
                        `memory_id` TEXT NOT NULL,
                        `chunk_index` INTEGER NOT NULL,
                        `chunk_text` TEXT NOT NULL,
                        `vector_blob` BLOB NOT NULL,
                        `model_version` TEXT NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_embeddings_memory_id` ON `memory_embeddings` (`memory_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_embeddings_model_version` ON `memory_embeddings` (`model_version`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `connector_settings` (
                        `connector_id` TEXT NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `allowlist_json` TEXT NOT NULL,
                        `denylist_json` TEXT NOT NULL,
                        `exclude_sensitive` INTEGER NOT NULL,
                        `last_sync_at` INTEGER,
                        `last_error` TEXT,
                        `config_json` TEXT NOT NULL,
                        PRIMARY KEY(`connector_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_connector_settings_enabled` ON `connector_settings` (`enabled`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `memory_items` ADD COLUMN `last_accessed_at` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `memory_items` ADD COLUMN `sensitivity_level` TEXT NOT NULL DEFAULT 'GENERAL_PRIVATE'")
                db.execSQL("ALTER TABLE `memory_items` ADD COLUMN `content_hash` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `memory_items` ADD COLUMN `retention_eligible` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `memory_items` ADD COLUMN `cloud_eligible` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `memory_items` ADD COLUMN `user_approved_for_cloud` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `memory_items` ADD COLUMN `sync_state` TEXT NOT NULL DEFAULT 'LOCAL_ONLY'")
                db.execSQL("ALTER TABLE `memory_items` ADD COLUMN `archived_at` INTEGER")
                db.execSQL("ALTER TABLE `memory_items` ADD COLUMN `version` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_items_content_hash` ON `memory_items` (`content_hash`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_items_sync_state` ON `memory_items` (`sync_state`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `relationship_mappings` (
                        `alias_key` TEXT NOT NULL,
                        `alias_display` TEXT NOT NULL,
                        `contact_id` TEXT NOT NULL,
                        `contact_name` TEXT NOT NULL,
                        `phone_number` TEXT,
                        `confirmed_by_user` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`alias_key`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `person_album_mappings` (
                        `mapping_id` TEXT NOT NULL,
                        `alias_key` TEXT NOT NULL,
                        `alias_display` TEXT NOT NULL,
                        `album_name` TEXT NOT NULL,
                        `bucket_id` TEXT,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`mapping_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_person_album_mappings_alias_key` ON `person_album_mappings` (`alias_key`)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `relationship_mappings` ADD COLUMN `account_id` TEXT NOT NULL DEFAULT 'default'")
                db.execSQL("ALTER TABLE `relationship_mappings` ADD COLUMN `context_type` TEXT NOT NULL DEFAULT 'CONTACT'")
                db.execSQL("ALTER TABLE `relationship_mappings` ADD COLUMN `usage_count` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_relationship_mappings_account_id` ON `relationship_mappings` (`account_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_relationship_mappings_contact_id` ON `relationship_mappings` (`contact_id`)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `archive_metadata` (
                        `memory_id` TEXT NOT NULL,
                        `account_id` TEXT NOT NULL,
                        `owner_hash` TEXT NOT NULL,
                        `object_key` TEXT NOT NULL,
                        `source_type` TEXT NOT NULL,
                        `title_preview` TEXT NOT NULL,
                        `keywords_summary` TEXT NOT NULL,
                        `content_hash` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `archived_at` INTEGER NOT NULL,
                        `ciphertext_size_bytes` INTEGER NOT NULL,
                        `ciphertext_checksum` TEXT NOT NULL,
                        `encryption_version` INTEGER NOT NULL DEFAULT 1,
                        `sync_status` TEXT NOT NULL DEFAULT 'LOCAL_ONLY',
                        `local_payload_pruned` INTEGER NOT NULL DEFAULT 0,
                        `local_payload_pruned_at` INTEGER,
                        `original_local_bytes` INTEGER NOT NULL DEFAULT 0,
                        `last_error` TEXT,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`memory_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_archive_metadata_account_id` ON `archive_metadata` (`account_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_archive_metadata_sync_status` ON `archive_metadata` (`sync_status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_archive_metadata_source_type` ON `archive_metadata` (`source_type`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_archive_metadata_archived_at` ON `archive_metadata` (`archived_at`)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `telemetry_events` (
                        `event_id` TEXT NOT NULL,
                        `device_id` TEXT NOT NULL,
                        `session_id` TEXT NOT NULL,
                        `operation_name` TEXT NOT NULL,
                        `event_type` TEXT NOT NULL,
                        `started_at` INTEGER NOT NULL,
                        `completed_at` INTEGER NOT NULL,
                        `duration_ms` INTEGER NOT NULL,
                        `success` INTEGER NOT NULL,
                        `http_status` INTEGER,
                        `error_category` TEXT NOT NULL DEFAULT 'NONE',
                        `network_status` TEXT NOT NULL DEFAULT 'UNKNOWN',
                        `app_flavor` TEXT NOT NULL DEFAULT 'hybrid',
                        `uploaded` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`event_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_telemetry_events_uploaded_completed_at` ON `telemetry_events` (`uploaded`, `completed_at`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_telemetry_events_completed_at` ON `telemetry_events` (`completed_at`)")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `memory_items` ADD COLUMN `last_content_modified_at` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `memory_items` ADD COLUMN `classification_confidence` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `memory_items` ADD COLUMN `privacy_policy_version` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `memory_items` ADD COLUMN `archive_eligible_at` INTEGER NOT NULL DEFAULT 9223372036854775807")
                db.execSQL("ALTER TABLE `memory_items` ADD COLUMN `last_sync_attempt_at` INTEGER")
                db.execSQL("ALTER TABLE `memory_items` ADD COLUMN `retry_count` INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE `archive_metadata` ADD COLUMN `delete_pending_remote` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `archive_metadata` ADD COLUMN `classification_confidence` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `archive_metadata` ADD COLUMN `privacy_policy_version` INTEGER NOT NULL DEFAULT 2")
                db.execSQL("ALTER TABLE `archive_metadata` ADD COLUMN `last_sync_attempt_at` INTEGER")
                db.execSQL("ALTER TABLE `archive_metadata` ADD COLUMN `retry_count` INTEGER NOT NULL DEFAULT 0")
            }
        }

        @Volatile
        private var instance: MnemoDatabase? = null

        private val isWiping = AtomicBoolean(false)
        private val activeOperations = AtomicInteger(0)

        private var activePassphrase: ByteArray? = null
        private val lock = Any()

        /**
         * Sets the secure wiping flag.
         */
        fun setWiping(wiping: Boolean) {
            isWiping.set(wiping)
        }

        /**
         * Returns whether a secure deletion / wipe operation is currently active.
         */
        fun isWiping(): Boolean = isWiping.get()

        /**
         * Returns the number of currently active database/repository operations.
         */
        fun getActiveOperationCount(): Int = activeOperations.get()

        /**
         * Executes an operation with concurrency tracking.
         * Rejects new operations if a secure wipe is in progress, and cancels operations if a wipe starts.
         */
        suspend fun <T> withOperation(block: suspend () -> T): T {
            if (isWiping.get()) {
                throw IllegalStateException("Database operation rejected: secure wipe in progress")
            }
            activeOperations.incrementAndGet()
            try {
                if (isWiping.get()) {
                    throw IllegalStateException("Database operation cancelled: secure wipe initiated")
                }
                return block()
            } finally {
                activeOperations.decrementAndGet()
            }
        }

        /**
         * Coordinates the initiation of a secure wipe:
         * 1. Atomically sets isWiping to true, rejecting any new database operations.
         * 2. Waits for all already-running operations to finish, up to timeoutMs.
         *
         * @param timeoutMs Maximum time in milliseconds to wait for active operations to drain.
         * @return True if all active operations drained successfully; false if another wipe is active or timeout occurred.
         */
        suspend fun startWipe(timeoutMs: Long = 5000L): Boolean {
            if (!isWiping.compareAndSet(false, true)) {
                // Another wipe is already in progress
                return false
            }
            val deadline = System.currentTimeMillis() + timeoutMs
            while (activeOperations.get() > 0) {
                if (System.currentTimeMillis() > deadline) {
                    // Timeout waiting for active operations to drain
                    isWiping.set(false)
                    return false
                }
                delay(10)
            }
            return true
        }

        /**
         * Concludes a secure wipe lifecycle, resetting the wiping gate and clearing database references.
         */
        fun finishWipe() {
            synchronized(lock) {
                closeInstance()
                isWiping.set(false)
            }
        }

        /**
         * Returns the active application singleton database instance, creating and initializing it
         * with genuine SQLCipher encryption if not already created.
         *
         * @throws IllegalStateException if a secure wipe is currently in progress.
         */
        fun getInstance(
            context: Context,
            keyProvider: DatabaseEncryptionKeyProvider
        ): MnemoDatabase {
            check(!isWiping.get()) { "Cannot access database: secure wipe operation is in progress" }
            return instance ?: synchronized(lock) {
                check(!isWiping.get()) { "Cannot access database: secure wipe operation is in progress" }
                instance ?: buildDatabase(context, keyProvider).also { instance = it }
            }
        }

        /**
         * Safely closes the active database connection pool, releases open helper resources,
         * zeros out the retained in-memory passphrase byte array, and resets the singleton reference.
         *
         * Memory Sanitization & JVM Reality Note:
         * 1. Byte array zero-filling: Arrays.fill(pass, 0) overwrites the JVM heap byte array
         *    referenced by activePassphrase.
         * 2. JVM Garbage Collector realities: The Android Runtime (ART) garbage collector can relocate
         *    objects in memory during generational compaction. Pre-compaction transient memory pages
         *    may retain historical byte copies until reclaimed by the OS kernel.
         * 3. Native library memory: SQLCipher (libsqlcipher.so) allocates native heap structures
         *    via OpenSSL/BoringSSL for AES page key material. Closing the database invokes sqlite3_close(),
         *    which deallocates these native structures.
         * 4. Complete memory hygiene is only fully guaranteed upon Android OS process termination.
         */
        fun closeInstance() {
            synchronized(lock) {
                instance?.let { db ->
                    if (db.isOpen) {
                        db.close()
                    }
                    instance = null
                }
                activePassphrase?.let { pass ->
                    java.util.Arrays.fill(pass, 0.toByte())
                    activePassphrase = null
                }
            }
        }

        /**
         * Builds a production-ready SQLCipher-encrypted Room database instance.
         *
         * Passphrase Lifecycle Details:
         * Bytecode and source inspection of [SupportOpenHelperFactory] and [net.zetetic.database.sqlcipher.SQLiteOpenHelper]
         * reveals that SQLCipher stores the exact ByteArray reference passed to [SupportOpenHelperFactory]
         * inside its helper instance (this.mPassword). Room creates SQLite connections lazily when queries or
         * transactions are executed. If the ByteArray is cleared at database build time, subsequent lazy connections
         * or connection pool expansions receive all zeros, triggering decryption failure.
         * Therefore, the passphrase array must remain valid throughout the active database lifecycle,
         * and is securely zeroized inside [closeInstance] once all database connections are closed.
         *
         * @param context Application context.
         * @param keyProvider Keystore-backed key provider supplying the 256-bit passphrase.
         * @return Encrypted Room database instance.
         */
        fun buildDatabase(
            context: Context,
            keyProvider: DatabaseEncryptionKeyProvider
        ): MnemoDatabase {
            check(!isWiping.get()) { "Cannot build database: secure wipe operation is in progress" }

            // 1. Initialize SQLCipher native binaries
            System.loadLibrary("sqlcipher")

            // 2. Check and perform plaintext migration or interrupted migration recovery
            val dbFile = context.getDatabasePath(DATABASE_NAME)
            if (DatabasePlaintextMigrator.hasInterruptedMigration(dbFile)) {
                DatabasePlaintextMigrator.recoverInterruptedMigration(dbFile)
            }

            if (dbFile.exists() && DatabasePlaintextMigrator.isPlaintextDatabase(dbFile)) {
                DatabasePlaintextMigrator.migratePlaintextToEncrypted(
                    context = context,
                    dbFile = dbFile,
                    keyProvider = keyProvider
                )
            }

            // 3. Obtain 256-bit passphrase from the Keystore key provider
            val passphrase = keyProvider.getPassphrase()
            require(passphrase.isNotEmpty()) { "Database encryption passphrase must not be empty" }
            activePassphrase = passphrase

            // 4. Configure genuine SQLCipher SupportOpenHelperFactory
            val openHelperFactory = SupportOpenHelperFactory(passphrase)

            // 5. Build Room database with SQLCipher factory
            return Room.databaseBuilder(
                context.applicationContext,
                MnemoDatabase::class.java,
                DATABASE_NAME
            )
                .openHelperFactory(openHelperFactory)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                .build()
        }

        /**
         * Builds an encrypted database using an explicit passphrase and file name.
         * Used for multi-instance tests and instrumentation test scenarios.
         */
        fun buildEncryptedDatabase(
            context: Context,
            dbName: String,
            passphrase: ByteArray
        ): MnemoDatabase {
            System.loadLibrary("sqlcipher")
            val openHelperFactory = SupportOpenHelperFactory(passphrase)
            return Room.databaseBuilder(
                context.applicationContext,
                MnemoDatabase::class.java,
                dbName
            )
                .openHelperFactory(openHelperFactory)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                .build()
        }

        /**
         * Creates an unencrypted in-memory database instance strictly for host-based JVM unit tests
         * where Android native JNI libraries (.so) cannot be loaded.
         */
        fun buildUnencryptedInMemory(context: Context): MnemoDatabase {
            return Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                MnemoDatabase::class.java
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                .allowMainThreadQueries()
                .build()
        }
    }
}
