package com.example.zirnevis.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.R
import com.example.zirnevis.device.ExportForegroundService
import com.example.zirnevis.model.SrtFormatter
import com.example.zirnevis.model.SubtitleCue
import com.example.zirnevis.model.SubtitleProject
import com.example.zirnevis.model.SubtitleStyleConfig
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ExportedMediaResult(
    val outputUriString: String,
    val displayLabel: String,
)

/**
 * Burns Persian RTL subtitles directly onto the video on-device using Media3 Transformer
 * and hardware-accelerated MediaCodec encoders, saving the result into Samsung Gallery.
 */
class SubtitleBurnInExporter(private val context: Context) {

    @Volatile
    private var cancelAction: (() -> Unit)? = null

    fun cancelActiveExport() {
        Handler(Looper.getMainLooper()).post {
            cancelAction?.invoke()
            ExportForegroundService.stop(context)
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    suspend fun exportBurnedInMp4(
        project: SubtitleProject,
        styleConfig: SubtitleStyleConfig,
        onProgressPercent: (Int) -> Unit,
    ): ExportedMediaResult {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeName = sanitizeFilename(project.videoTitle)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val tempOutFile = File(exportDir, "${safeName}_fa_$stamp.mp4")
        if (tempOutFile.exists()) tempOutFile.delete()

        val subtitleOverlay = PersianSubtitleBitmapOverlay(
            context = context,
            cues = project.cues,
            offsetMs = project.subtitleOffsetMs,
            styleConfig = styleConfig,
        )

        val videoEffects: List<Effect> = listOf(OverlayEffect(listOf(subtitleOverlay)))
        val editedMediaItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(project.videoUriString)))
            .setEffects(androidx.media3.transformer.Effects(emptyList(), videoEffects))
            .build()

        ExportForegroundService.updateProgress(
            context,
            context.getString(R.string.notif_export_title),
            0,
        )

        try {
            runTransformerOnMainLooper(
                editedMediaItem = editedMediaItem,
                outputPath = tempOutFile.absolutePath,
                onProgressPercent = { pct ->
                    onProgressPercent(pct)
                    ExportForegroundService.updateProgress(
                        context,
                        context.getString(R.string.notif_export_title),
                        pct,
                    )
                },
            )

            val savedUri = withContext(Dispatchers.IO) {
                publishMp4ToGallery(tempOutFile, "${safeName}_زیرنویس_$stamp.mp4")
            }
            return ExportedMediaResult(
                outputUriString = savedUri.toString(),
                displayLabel = "Movies/ZirnevisYar/${safeName}_زیرنویس_$stamp.mp4",
            )
        } finally {
            ExportForegroundService.stop(context)
            subtitleOverlay.recycleBitmaps()
            withContext(Dispatchers.IO) {
                runCatching { tempOutFile.delete() }
            }
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private suspend fun runTransformerOnMainLooper(
        editedMediaItem: EditedMediaItem,
        outputPath: String,
        onProgressPercent: (Int) -> Unit,
    ) = suspendCancellableCoroutine<Unit> { cont ->
        val mainHandler = Handler(Looper.getMainLooper())
        val progressHolder = ProgressHolder()
        var pollRunnable: Runnable? = null
        var finished = false

        mainHandler.post {
            val encoderFactory = DefaultEncoderFactory.Builder(context)
                .setEnableFallback(true)
                .build()

            val transformer = Transformer.Builder(context)
                .setEncoderFactory(encoderFactory)
                .addListener(
                    object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            finished = true
                            pollRunnable?.let { mainHandler.removeCallbacks(it) }
                            cancelAction = null
                            onProgressPercent(100)
                            if (cont.isActive) cont.resume(Unit)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException,
                        ) {
                            finished = true
                            pollRunnable?.let { mainHandler.removeCallbacks(it) }
                            cancelAction = null
                            Log.e(TAG, "Media3 Transformer export failed", exportException)
                            if (cont.isActive) {
                                cont.resumeWithException(
                                    IllegalStateException(
                                        "خطا در ساخت ویدئوی خروجی: ${exportException.localizedMessage ?: "کدک دستگاه پشتیبانی نکرد"}",
                                        exportException,
                                    ),
                                )
                            }
                        }
                    },
                )
                .build()

            cancelAction = {
                if (!finished) {
                    finished = true
                    pollRunnable?.let { mainHandler.removeCallbacks(it) }
                    runCatching { transformer.cancel() }
                }
                cancelAction = null
            }

            transformer.start(editedMediaItem, outputPath)

            val runnable = object : Runnable {
                override fun run() {
                    if (finished) return
                    val state = transformer.getProgress(progressHolder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgressPercent(progressHolder.progress.coerceIn(0, 99))
                    }
                    mainHandler.postDelayed(this, 350L)
                }
            }
            pollRunnable = runnable
            mainHandler.postDelayed(runnable, 350L)
        }

        cont.invokeOnCancellation {
            mainHandler.post {
                cancelAction?.invoke()
            }
        }
    }

    private fun publishMp4ToGallery(tempFile: File, displayName: String): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_MOVIES}/ZirnevisYar",
                )
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("امکان ذخیره ویدئو در گالری فراهم نشد.")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(tempFile).use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: throw IllegalStateException("خطا در باز کردن فایل گالری")

                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                return uri
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        } else {
            val moviesDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
                ?: File(context.filesDir, "exports")
            val destDir = File(moviesDir, "ZirnevisYar").apply { mkdirs() }
            val destFile = File(destDir, displayName)
            tempFile.copyTo(destFile, overwrite = true)
            return FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                destFile,
            )
        }
    }

    suspend fun exportSrtFile(
        project: SubtitleProject,
        includeEnglish: Boolean,
    ): ExportedMediaResult = withContext(Dispatchers.IO) {
        val srtText = SrtFormatter.formatSrt(
            cues = project.cues,
            offsetMs = project.subtitleOffsetMs,
            includeEnglish = includeEnglish,
        )
        val safeName = sanitizeFilename(project.videoTitle)
        val fileName = "${safeName}_fa.srt"

        val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
        val localFile = File(exportDir, fileName)
        localFile.writeText(srtText, Charsets.UTF_8)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Files.FileColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.Files.FileColumns.MIME_TYPE, "application/x-subrip")
                    put(
                        MediaStore.Files.FileColumns.RELATIVE_PATH,
                        "${Environment.DIRECTORY_DOCUMENTS}/ZirnevisYar",
                    )
                    put(MediaStore.Files.FileColumns.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val docUri = resolver.insert(MediaStore.Files.getContentUri("external"), values)
                if (docUri != null) {
                    resolver.openOutputStream(docUri)?.use { out ->
                        out.write(srtText.toByteArray(Charsets.UTF_8))
                    }
                    values.clear()
                    values.put(MediaStore.Files.FileColumns.IS_PENDING, 0)
                    resolver.update(docUri, values, null, null)
                }
            }
        }

        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            localFile,
        )
        ExportedMediaResult(
            outputUriString = shareUri.toString(),
            displayLabel = "Documents/ZirnevisYar/$fileName",
        )
    }

    private fun sanitizeFilename(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9آ-ی _-]"), "_").trim()
        return cleaned.ifBlank { "video" }.take(40)
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private class PersianSubtitleBitmapOverlay(
        context: Context,
        private val cues: List<SubtitleCue>,
        private val offsetMs: Long,
        private val styleConfig: SubtitleStyleConfig,
    ) : BitmapOverlay() {

        private val overlayWidth = 1080
        private val overlayHeight = 280
        private val emptyBitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        private val bitmapA = Bitmap.createBitmap(overlayWidth, overlayHeight, Bitmap.Config.ARGB_8888)
        private val bitmapB = Bitmap.createBitmap(overlayWidth, overlayHeight, Bitmap.Config.ARGB_8888)
        private var useA = true
        private var lastRenderedCueId: String? = "__INIT__"
        private var currentBitmap: Bitmap = emptyBitmap

        private val typeface: Typeface = runCatching {
            ResourcesCompat.getFont(context, R.font.vazirmatn)
        }.getOrNull() ?: Typeface.DEFAULT_BOLD

        private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (styleConfig.useAmberText) Color.rgb(251, 191, 36) else Color.WHITE
            textSize = (styleConfig.fontSizeSp * 2.15f).coerceIn(28f, 64f)
            this.typeface = this@PersianSubtitleBitmapOverlay.typeface
            setShadowLayer(4f, 0f, 2f, Color.argb(210, 0, 0, 0))
        }

        private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((styleConfig.backgroundAlpha * 255).toInt().coerceIn(0, 235), 9, 14, 26)
            style = Paint.Style.FILL
        }

        private val settings: OverlaySettings = OverlaySettings.Builder()
            .setBackgroundFrameAnchor(0f, -0.76f)
            .setOverlayFrameAnchor(0f, 0f)
            .build()

        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = settings

        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            val timeMs = presentationTimeUs / 1_000L
            val cue = findActiveCue(timeMs)
            val cueId = cue?.id

            if (cueId == lastRenderedCueId) {
                return currentBitmap
            }
            lastRenderedCueId = cueId

            if (cue == null) {
                currentBitmap = emptyBitmap
                return currentBitmap
            }

            val target = if (useA) bitmapA else bitmapB
            useA = !useA
            drawCueOnto(target, cue)
            currentBitmap = target
            return currentBitmap
        }

        private fun findActiveCue(timeMs: Long): SubtitleCue? {
            for (c in cues) {
                val s = c.startMs + offsetMs
                val e = c.endMs + offsetMs
                if (timeMs in s..e) return c
            }
            return null
        }

        private fun drawCueOnto(bitmap: Bitmap, cue: SubtitleCue) {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

            val persian = cue.persianText.ifBlank { cue.englishText }.trim()
            val textToDraw = if (styleConfig.showEnglishAlongside && cue.englishText.isNotBlank() && cue.persianText.isNotBlank()) {
                "$persian\n${cue.englishText.trim()}"
            } else {
                persian
            }

            val maxTextWidth = overlayWidth - 96
            val layout = StaticLayout.Builder
                .obtain(textToDraw, 0, textToDraw.length, textPaint, maxTextWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(6f, 1.05f)
                .setIncludePad(true)
                .build()

            var maxLineWidth = 0f
            for (i in 0 until layout.lineCount) {
                maxLineWidth = maxOf(maxLineWidth, layout.getLineWidth(i))
            }
            val boxW = (maxLineWidth + 56f).coerceAtMost(overlayWidth - 24f)
            val boxH = (layout.height + 28f).coerceAtMost(overlayHeight - 16f)
            val left = (overlayWidth - boxW) / 2f
            val top = (overlayHeight - boxH) / 2f

            if (styleConfig.backgroundAlpha > 0.05f) {
                canvas.drawRoundRect(
                    RectF(left, top, left + boxW, top + boxH),
                    22f,
                    22f,
                    boxPaint,
                )
            }

            canvas.save()
            canvas.translate((overlayWidth - maxTextWidth) / 2f, top + 14f)
            layout.draw(canvas)
            canvas.restore()
        }

        fun recycleBitmaps() {
            runCatching { emptyBitmap.recycle() }
            runCatching { bitmapA.recycle() }
            runCatching { bitmapB.recycle() }
        }
    }

    companion object {
        private const val TAG = "SubtitleBurnInExporter"
    }
}
