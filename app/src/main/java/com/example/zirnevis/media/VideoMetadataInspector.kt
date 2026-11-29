package com.example.zirnevis.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.zirnevis.model.VideoMetadataInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object VideoMetadataInspector {

    suspend fun inspect(context: Context, uri: Uri): VideoMetadataInfo = withContext(Dispatchers.IO) {
        var title = "ویدئوی گالری"
        var fileSize = 0L

        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) {
                        title = cursor.getString(nameIdx)?.substringBeforeLast('.')?.ifBlank { title } ?: title
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        fileSize = cursor.getLong(sizeIdx)
                    }
                }
            }
        }

        if (fileSize <= 0L) {
            runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length > 0L) fileSize = afd.length
                }
            }
        }

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                ?.equals("yes", ignoreCase = true) ?: true

            VideoMetadataInfo(
                uriString = uri.toString(),
                title = title,
                durationMs = durationMs,
                fileSizeBytes = fileSize,
                width = width,
                height = height,
                hasAudioTrack = hasAudio,
            )
        } finally {
            runCatching { retriever.release() }
        }
    }
}
