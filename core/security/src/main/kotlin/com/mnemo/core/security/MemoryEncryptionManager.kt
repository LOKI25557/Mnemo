package com.mnemo.core.security

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.privacy.SensitivityLevel
import com.mnemo.core.model.privacy.SyncState
import com.mnemo.core.model.security.KeyStoreProvider
import com.mnemo.core.model.vault.TemporaryMemoryRecord
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class EncryptedArchivePayload(
    val memoryId: String,
    val ownerAccountKey: String,
    val encryptionVersion: Int,
    val ciphertextBytes: ByteArray,
    val nonceBase64: String,
    val ciphertextChecksumSha256: String
)

/**
 * Authenticates and encrypts approved non-confidential [TemporaryMemoryRecord] payloads on-device
 * with AES-256-GCM prior to Cloudflare D1 upload, and verifies integrity upon local retrieval.
 *
 * Security invariants:
 * - Keys are stored exclusively inside hardware-backed Android Keystore ([KeyStoreProvider.CLOUD_ARCHIVE_KEY_ALIAS])
 *   and never leave the device.
 * - Additional Authenticated Data (AAD) cryptographically binds (`version|memoryId|ownerAccountKey`) so
 *   ciphertexts cannot be moved across accounts or memory IDs without failing GCM tag verification.
 * - SHA-256 checksum over the serialized envelope detects D1 BLOB bit-rot or tampering before decryption.
 * - Key loss (e.g., uninstall or device reset without external key escrow) permanently renders cloud ciphertexts
 *   irrecoverable by design.
 */
class MemoryEncryptionManager(
    private val keyStoreProvider: KeyStoreProvider? = null,
    private val keyAlias: String = KeyStoreProvider.CLOUD_ARCHIVE_KEY_ALIAS,
    private val fallbackSessionKey: SecretKey? = null
) {

    fun encryptRecord(
        record: TemporaryMemoryRecord,
        ownerAccountKey: String
    ): EncryptedArchivePayload {
        require(record.id.isNotBlank()) { "Cannot encrypt blank memory id" }
        require(ownerAccountKey.isNotBlank()) { "Owner account identifier must not be blank" }

        val plaintextBytes = serializeEnvelope(record)
        val aad = buildAad(ENCRYPTION_VERSION, record.id, ownerAccountKey)

        val rawCipher = if (keyStoreProvider != null) {
            keyStoreProvider.encryptWithAliasAad(keyAlias, plaintextBytes, aad)
        } else {
            encryptWithFallbackKey(plaintextBytes, aad)
        }

        val versionedEnvelope = ByteArray(MAGIC_HEADER.size + 1 + rawCipher.size)
        System.arraycopy(MAGIC_HEADER, 0, versionedEnvelope, 0, MAGIC_HEADER.size)
        versionedEnvelope[MAGIC_HEADER.size] = ENCRYPTION_VERSION.toByte()
        System.arraycopy(rawCipher, 0, versionedEnvelope, MAGIC_HEADER.size + 1, rawCipher.size)

        val ivBytes = rawCipher.copyOfRange(0, GCM_IV_LENGTH)
        val nonceBase64 = Base64.getEncoder().encodeToString(ivBytes)

        return EncryptedArchivePayload(
            memoryId = record.id,
            ownerAccountKey = ownerAccountKey,
            encryptionVersion = ENCRYPTION_VERSION,
            ciphertextBytes = versionedEnvelope,
            nonceBase64 = nonceBase64,
            ciphertextChecksumSha256 = sha256Hex(versionedEnvelope)
        )
    }

    fun decryptRecord(
        memoryId: String,
        ownerAccountKey: String,
        ciphertextBytes: ByteArray,
        expectedChecksumSha256: String
    ): TemporaryMemoryRecord {
        require(ciphertextBytes.size > MAGIC_HEADER.size + 1 + GCM_IV_LENGTH) {
            "Encrypted archive payload is truncated or invalid"
        }
        val actualChecksum = sha256Hex(ciphertextBytes)
        if (!actualChecksum.equals(expectedChecksumSha256.trim(), ignoreCase = true)) {
            throw SecurityException("Ciphertext SHA-256 integrity verification failed")
        }

        val headerMatches = MAGIC_HEADER.indices.all { idx -> ciphertextBytes[idx] == MAGIC_HEADER[idx] }
        if (!headerMatches) {
            throw SecurityException("Unrecognized Mnemo encrypted archive header")
        }

        val version = ciphertextBytes[MAGIC_HEADER.size].toInt() and 0xFF
        if (version != ENCRYPTION_VERSION) {
            throw SecurityException("Unsupported archive encryption version: $version")
        }

        val payloadCipher = ciphertextBytes.copyOfRange(MAGIC_HEADER.size + 1, ciphertextBytes.size)
        val aad = buildAad(version, memoryId, ownerAccountKey)

        val plaintextBytes = if (keyStoreProvider != null) {
            keyStoreProvider.decryptWithAliasAad(keyAlias, payloadCipher, aad)
        } else {
            decryptWithFallbackKey(payloadCipher, aad)
        }

        val record = deserializeEnvelope(plaintextBytes)
        if (record.id != memoryId) {
            throw SecurityException("Decrypted envelope ID mismatch")
        }
        return record
    }

    private fun serializeEnvelope(record: TemporaryMemoryRecord): ByteArray {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { out ->
            out.writeInt(ENCRYPTION_VERSION)
            out.writeUTF(record.id)
            out.writeUTF(record.sourceType.name)
            out.writeUTF(record.title)
            writeLongUtf(out, record.content)
            out.writeUTF(record.personName.orEmpty())
            out.writeUTF(record.sourceUri)
            out.writeLong(record.createdAt)
            out.writeLong(record.archivedAt ?: System.currentTimeMillis())
            out.writeUTF(record.contentHash)
            out.writeInt(record.metadata.size)
            record.metadata.forEach { (k, v) ->
                out.writeUTF(k)
                writeLongUtf(out, v)
            }
        }
        return baos.toByteArray()
    }

    private fun deserializeEnvelope(bytes: ByteArray): TemporaryMemoryRecord {
        DataInputStream(ByteArrayInputStream(bytes)).use { inp ->
            val version = inp.readInt()
            if (version != ENCRYPTION_VERSION) {
                throw SecurityException("Invalid envelope payload version: $version")
            }
            val parsedId = inp.readUTF()
            val sourceType = runCatching {
                DataSourceType.valueOf(inp.readUTF())
            }.getOrDefault(DataSourceType.FILE)
            val title = inp.readUTF()
            val content = readLongUtf(inp)
            val personName = inp.readUTF().ifBlank { null }
            val sourceUri = inp.readUTF()
            val createdAt = inp.readLong()
            val archivedAt = inp.readLong()
            val contentHash = inp.readUTF()
            val metaSize = inp.readInt().coerceIn(0, 256)
            val metaMap = linkedMapOf<String, String>()
            repeat(metaSize) {
                val k = inp.readUTF()
                val v = readLongUtf(inp)
                metaMap[k] = v
            }
            return TemporaryMemoryRecord(
                id = parsedId,
                sourceId = sourceUri.ifBlank { parsedId },
                sourceType = sourceType,
                title = title,
                content = content,
                personName = personName,
                sourceUri = sourceUri,
                metadata = metaMap,
                createdAt = createdAt,
                lastAccessedAt = System.currentTimeMillis(),
                sensitivityLevel = SensitivityLevel.CLOUD_ELIGIBLE,
                contentHash = contentHash,
                retentionEligible = true,
                cloudEligible = true,
                userApprovedForCloud = true,
                syncState = SyncState.SYNCED,
                archivedAt = archivedAt
            )
        }
    }

    private fun writeLongUtf(out: DataOutputStream, text: String) {
        val utf = text.toByteArray(Charsets.UTF_8)
        out.writeInt(utf.size)
        out.write(utf)
    }

    private fun readLongUtf(inp: DataInputStream): String {
        val len = inp.readInt()
        require(len in 0..(4 * 1024 * 1024)) { "Invalid field length in encrypted envelope: $len" }
        val buf = ByteArray(len)
        inp.readFully(buf)
        return String(buf, Charsets.UTF_8)
    }

    private fun encryptWithFallbackKey(plaintext: ByteArray, aad: ByteArray): ByteArray {
        val key = requireNotNull(fallbackSessionKey) {
            "Either KeyStoreProvider or fallbackSessionKey must be supplied"
        }
        val iv = ByteArray(GCM_IV_LENGTH).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        cipher.updateAAD(aad)
        val encrypted = cipher.doFinal(plaintext)
        return ByteArray(iv.size + encrypted.size).also { out ->
            System.arraycopy(iv, 0, out, 0, iv.size)
            System.arraycopy(encrypted, 0, out, iv.size, encrypted.size)
        }
    }

    private fun decryptWithFallbackKey(cipherPayload: ByteArray, aad: ByteArray): ByteArray {
        val key = requireNotNull(fallbackSessionKey) {
            "Either KeyStoreProvider or fallbackSessionKey must be supplied"
        }
        val iv = cipherPayload.copyOfRange(0, GCM_IV_LENGTH)
        val body = cipherPayload.copyOfRange(GCM_IV_LENGTH, cipherPayload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(body)
    }

    companion object {
        const val ENCRYPTION_VERSION = 1
        private val MAGIC_HEADER = "MNME".toByteArray(Charsets.US_ASCII)
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_LENGTH_BITS = 128

        fun generateEphemeralTestAesKey(): SecretKey =
            KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

        fun buildAad(version: Int, memoryId: String, ownerAccountKey: String): ByteArray =
            "mnemo-archive-v$version|$memoryId|$ownerAccountKey".toByteArray(Charsets.UTF_8)

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
