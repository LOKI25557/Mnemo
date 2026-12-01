package com.mnemo.connectors.media

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.MediaAccessLevel
import com.mnemo.core.model.connector.MediaAlbumSummary
import com.mnemo.core.model.connector.MediaConnector
import com.mnemo.core.model.vault.RelationshipMappingRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * On-device MediaStore Photos/Videos & Album retrieval connector.
 * Never copies full image/video payloads into SQLite; returns lazy content:// URIs
 * suitable for thumbnail display and opening inside the device Gallery / Photos viewer.
 */
class AndroidMediaConnector(
    private val context: Context,
    private val relationshipRepository: RelationshipMappingRepository? = null
) : MediaConnector {

    private val dateFormat = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())

    override fun getAccessLevel(): MediaAccessLevel {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasFullImages = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED
            val hasFullVideo = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VIDEO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasFullImages || hasFullVideo) return MediaAccessLevel.FULL

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val hasSelected = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                ) == PackageManager.PERMISSION_GRANTED
                if (hasSelected) return MediaAccessLevel.PARTIAL_USER_SELECTED
            }
            return MediaAccessLevel.NONE
        } else {
            val hasLegacy = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            return if (hasLegacy) MediaAccessLevel.FULL else MediaAccessLevel.NONE
        }
    }

    override suspend fun hasPermission(): Boolean = getAccessLevel() != MediaAccessLevel.NONE

    override suspend fun getAlbums(limit: Int): List<MediaAlbumSummary> {
        if (!hasPermission()) return emptyList()
        val albumMap = linkedMapOf<String, AlbumBuilder>()

        queryMediaRows(startTimeMs = null, endTimeMs = null, maxRows = 600).forEach { row ->
            val builder = albumMap.getOrPut(row.bucketId) {
                AlbumBuilder(
                    bucketId = row.bucketId,
                    displayName = row.bucketName,
                    coverUri = row.contentUri,
                    latestTs = row.timestampMs
                )
            }
            builder.count++
            if (row.timestampMs > builder.latestTs) {
                builder.latestTs = row.timestampMs
                builder.coverUri = row.contentUri
            }
        }

        return albumMap.values
            .sortedByDescending { it.latestTs }
            .take(limit)
            .map {
                MediaAlbumSummary(
                    bucketId = it.bucketId,
                    displayName = it.displayName,
                    itemCount = it.count,
                    coverUri = it.coverUri,
                    latestTimestampMs = it.latestTs
                )
            }
    }

    override suspend fun searchMedia(
        query: String,
        startTimeMs: Long?,
        endTimeMs: Long?,
        limit: Int
    ): List<MemoryItem> {
        if (!hasPermission()) return emptyList()

        val cleanQuery = query.trim()
        val lowerTokens = cleanQuery.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 && it !in NOISE_WORDS }

        val mappedAlbumNames = mutableSetOf<String>()
        if (relationshipRepository != null) {
            for (token in lowerTokens) {
                try {
                    relationshipRepository.findAlbumsForAlias(token).forEach { mapping ->
                        mappedAlbumNames += mapping.albumName.lowercase(Locale.ROOT)
                    }
                } catch (_: Exception) {}
            }
        }

        val allRows = queryMediaRows(startTimeMs, endTimeMs, maxRows = 800)
        if (allRows.isEmpty()) return emptyList()

        val filtered = if (lowerTokens.isEmpty() && mappedAlbumNames.isEmpty()) {
            allRows
        } else {
            allRows.filter { row ->
                val bucketLower = row.bucketName.lowercase(Locale.ROOT)
                val nameLower = row.displayName.lowercase(Locale.ROOT)
                val pathLower = row.relativePath.lowercase(Locale.ROOT)

                val directHit = lowerTokens.any { tok ->
                    bucketLower.contains(tok) || nameLower.contains(tok) || pathLower.contains(tok)
                }
                val aliasHit = mappedAlbumNames.any { mapped ->
                    bucketLower.contains(mapped) || pathLower.contains(mapped)
                }
                directHit || aliasHit
            }
        }

        return filtered.take(limit).map { row ->
            MemoryItem(
                id = "media_${row.mediaType}_${row.id}",
                sourceType = DataSourceType.PHOTO_ALBUM,
                title = "${row.bucketName} · ${row.displayName}",
                content = "Album: ${row.bucketName} | Date: ${dateFormat.format(Date(row.timestampMs))} | File: ${row.displayName}",
                personName = null,
                timestamp = row.timestampMs,
                sourceUri = row.contentUri,
                metadata = buildMap {
                    put("albumName", row.bucketName)
                    put("bucketId", row.bucketId)
                    put("mimeType", row.mimeType)
                    put("mediaType", row.mediaType)
                    put("thumbnailUri", row.contentUri)
                }
            )
        }
    }

    fun openMediaInGallery(uriString: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(uriString), "image/*")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun queryMediaRows(
        startTimeMs: Long?,
        endTimeMs: Long?,
        maxRows: Int
    ): List<MediaRow> {
        val rows = mutableListOf<MediaRow>()
        querySingleCollection(
            collectionUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            mediaType = "image",
            startTimeMs = startTimeMs,
            endTimeMs = endTimeMs,
            maxRows = maxRows,
            out = rows
        )
        if (rows.size < maxRows) {
            querySingleCollection(
                collectionUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                mediaType = "video",
                startTimeMs = startTimeMs,
                endTimeMs = endTimeMs,
                maxRows = maxRows - rows.size,
                out = rows
            )
        }
        return rows.sortedByDescending { it.timestampMs }
    }

    private fun querySingleCollection(
        collectionUri: Uri,
        mediaType: String,
        startTimeMs: Long?,
        endTimeMs: Long?,
        maxRows: Int,
        out: MutableList<MediaRow>
    ) {
        val projection = buildList {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.MIME_TYPE)
            add(MediaStore.MediaColumns.DATE_ADDED)
            add(MediaStore.MediaColumns.DATE_TAKEN)
            add("bucket_id")
            add("bucket_display_name")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.MediaColumns.RELATIVE_PATH)
            }
        }.toTypedArray()

        try {
            context.contentResolver.query(
                collectionUri,
                projection,
                null,
                null,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val addedIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                val takenIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                val bucketIdIdx = cursor.getColumnIndex("bucket_id")
                val bucketNameIdx = cursor.getColumnIndex("bucket_display_name")
                val pathIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                } else -1

                var count = 0
                while (cursor.moveToNext() && count < maxRows) {
                    val id = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val displayName = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "media_$id" else "media_$id"
                    val mimeType = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "$mediaType/*" else "$mediaType/*"
                    val taken = if (takenIdx >= 0) cursor.getLong(takenIdx) else 0L
                    val addedSec = if (addedIdx >= 0) cursor.getLong(addedIdx) else 0L
                    val ts = if (taken > 0L) taken else addedSec * 1000L

                    if (startTimeMs != null && ts < startTimeMs) continue
                    if (endTimeMs != null && ts > endTimeMs) continue

                    val bucketId = if (bucketIdIdx >= 0) cursor.getString(bucketIdIdx) ?: "default" else "default"
                    val bucketName = if (bucketNameIdx >= 0) cursor.getString(bucketNameIdx) ?: "Camera" else "Camera"
                    val relPath = if (pathIdx >= 0) cursor.getString(pathIdx) ?: "" else ""
                    val uri = Uri.withAppendedPath(collectionUri, id.toString()).toString()

                    out += MediaRow(
                        id = id,
                        mediaType = mediaType,
                        displayName = displayName,
                        mimeType = mimeType,
                        timestampMs = ts,
                        bucketId = bucketId,
                        bucketName = bucketName,
                        relativePath = relPath,
                        contentUri = uri
                    )
                    count++
                }
            }
        } catch (_: Exception) {}
    }

    private data class MediaRow(
        val id: Long,
        val mediaType: String,
        val displayName: String,
        val mimeType: String,
        val timestampMs: Long,
        val bucketId: String,
        val bucketName: String,
        val relativePath: String,
        val contentUri: String
    )

    private data class AlbumBuilder(
        val bucketId: String,
        val displayName: String,
        var coverUri: String,
        var latestTs: Long,
        var count: Int = 0
    )

    companion object {
        private val NOISE_WORDS = setOf(
            "show", "find", "open", "get", "fetch", "give", "see", "view", "look",
            "me", "my", "our", "all", "recent", "latest", "new", "some", "any",
            "photos", "photo", "pictures", "picture", "pics", "pic",
            "album", "albums", "gallery", "images", "image", "videos", "video",
            "screenshots", "screenshot", "camera",
            "from", "of", "in", "the", "a", "an", "last", "this", "month", "week", "year",
            "please", "pls"
        )
    }
}
