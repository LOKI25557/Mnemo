package com.mnemo.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.mnemo.core.database.entity.PrivateVaultDao
import com.mnemo.core.database.entity.PrivateVaultEntity
import com.mnemo.core.database.entity.PrivateVaultFtsEntity
import com.mnemo.core.database.security.DatabaseEncryptionKeyProvider
import kotlinx.coroutines.delay
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Physically isolated SQLCipher-encrypted database strictly dedicated to Mnemo's
 * permanent local Private Memory Vault (`mnemo_private_vault.db`).
 *
 * Uses an independent Keystore key alias and passphrase envelope (`PRIVATE_VAULT_KEY_ALIAS`),
 * and is architecturally isolated from cloud synchronization layers.
 */
@Database(
    entities = [
        PrivateVaultEntity::class,
        PrivateVaultFtsEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class PrivateVaultDatabase : RoomDatabase() {
    abstract fun privateVaultDao(): PrivateVaultDao

    companion object {
        const val DATABASE_NAME = "mnemo_private_vault.db"

        @Volatile
        private var instance: PrivateVaultDatabase? = null
        private val isWiping = AtomicBoolean(false)
        private val activeOperations = AtomicInteger(0)
        private var activePassphrase: ByteArray? = null
        private val lock = Any()

        fun isWiping(): Boolean = isWiping.get()

        suspend fun <T> withOperation(block: suspend () -> T): T {
            check(!isWiping.get()) { "Private Vault operation rejected: wipe in progress" }
            activeOperations.incrementAndGet()
            try {
                check(!isWiping.get()) { "Private Vault operation cancelled: wipe initiated" }
                return block()
            } finally {
                activeOperations.decrementAndGet()
            }
        }

        suspend fun startWipe(timeoutMs: Long = 5000L): Boolean {
            if (!isWiping.compareAndSet(false, true)) return false
            val deadline = System.currentTimeMillis() + timeoutMs
            while (activeOperations.get() > 0) {
                if (System.currentTimeMillis() > deadline) {
                    isWiping.set(false)
                    return false
                }
                delay(10)
            }
            return true
        }

        fun finishWipe() {
            synchronized(lock) {
                closeInstance()
                isWiping.set(false)
            }
        }

        fun closeInstance() {
            synchronized(lock) {
                instance?.let { db ->
                    if (db.isOpen) db.close()
                    instance = null
                }
                activePassphrase?.let { pass ->
                    java.util.Arrays.fill(pass, 0.toByte())
                    activePassphrase = null
                }
            }
        }

        fun getInstance(
            context: Context,
            keyProvider: DatabaseEncryptionKeyProvider
        ): PrivateVaultDatabase {
            check(!isWiping.get()) { "Private Vault unavailable: wipe in progress" }
            return instance ?: synchronized(lock) {
                check(!isWiping.get()) { "Private Vault unavailable: wipe in progress" }
                instance ?: buildDatabase(context, keyProvider).also { instance = it }
            }
        }

        fun buildDatabase(
            context: Context,
            keyProvider: DatabaseEncryptionKeyProvider
        ): PrivateVaultDatabase {
            System.loadLibrary("sqlcipher")
            val passphrase = keyProvider.getPassphrase()
            require(passphrase.isNotEmpty()) { "Private Vault passphrase must not be empty" }
            activePassphrase = passphrase
            val factory = SupportOpenHelperFactory(passphrase)
            return Room.databaseBuilder(
                context.applicationContext,
                PrivateVaultDatabase::class.java,
                DATABASE_NAME
            )
                .openHelperFactory(factory)
                .build()
        }

        fun buildUnencryptedInMemory(context: Context): PrivateVaultDatabase {
            return Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                PrivateVaultDatabase::class.java
            )
                .allowMainThreadQueries()
                .build()
        }
    }
}
