package com.example.zirnevis.media

import android.content.Context
import android.util.Log
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

sealed interface VoskEnModelState {
    data object NotInstalled : VoskEnModelState
    data class Downloading(val progressPercent: Int) : VoskEnModelState
    data class Ready(val sizeMb: Int) : VoskEnModelState
    data class Error(val message: String) : VoskEnModelState
}

class VoskModelManager(private val context: Context) {

    private val modelsRoot: File by lazy {
        File(context.filesDir, "models").apply { mkdirs() }
    }

    val modelDir: File by lazy { File(modelsRoot, MODEL_FOLDER_NAME) }

    private val _state = MutableStateFlow<VoskEnModelState>(VoskEnModelState.NotInstalled)
    val state: StateFlow<VoskEnModelState> = _state.asStateFlow()

    init {
        refreshStatus()
    }

    fun refreshStatus() {
        _state.value = if (isModelInstalled()) {
            VoskEnModelState.Ready(sizeMb = directorySizeMb(modelDir))
        } else {
            VoskEnModelState.NotInstalled
        }
    }

    fun isModelInstalled(): Boolean {
        if (!modelDir.exists() || !modelDir.isDirectory) return false
        val amDir = File(modelDir, "am")
        val confDir = File(modelDir, "conf")
        return amDir.isDirectory && confDir.isDirectory
    }

    suspend fun downloadEnglishModel(): Result<Unit> = withContext(Dispatchers.IO) {
        if (isModelInstalled()) {
            refreshStatus()
            return@withContext Result.success(Unit)
        }

        val zipFile = File(modelsRoot, "$MODEL_FOLDER_NAME.zip.tmp")
        val extractTmp = File(modelsRoot, "${MODEL_FOLDER_NAME}_tmp")
        var connection: HttpURLConnection? = null

        try {
            _state.value = VoskEnModelState.Downloading(0)
            zipFile.delete()
            extractTmp.deleteRecursively()
            extractTmp.mkdirs()

            val url = URL(VOSK_EN_SMALL_URL)
            connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                requestMethod = "GET"
            }
            connection.connect()
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("خطای سرور در دانلود مدل گفتار (کد ${connection.responseCode})")
            }

            val totalBytes = connection.contentLengthLong.takeIf { it > 0L } ?: EXPECTED_ZIP_BYTES
            var downloaded = 0L

            BufferedInputStream(connection.inputStream, 16 * 1024).use { input ->
                FileOutputStream(zipFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val pct = ((downloaded * 85L) / totalBytes).toInt().coerceIn(1, 85)
                        _state.value = VoskEnModelState.Downloading(pct)
                    }
                }
            }

            // Extract with Zip-Slip protection
            val canonicalTarget = extractTmp.canonicalPath + File.separator
            ZipInputStream(BufferedInputStream(zipFile.inputStream())).use { zis ->
                var entry = zis.nextEntry
                val buffer = ByteArray(16 * 1024)
                while (entry != null) {
                    coroutineContext.ensureActive()
                    val outFile = File(extractTmp, entry.name)
                    if (!outFile.canonicalPath.startsWith(canonicalTarget)) {
                        throw SecurityException("مسیر نامعتبر در فایل فشرده مدل")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            while (true) {
                                val count = zis.read(buffer)
                                if (count < 0) break
                                fos.write(buffer, 0, count)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            _state.value = VoskEnModelState.Downloading(95)

            val innerRoot = extractTmp.listFiles()?.firstOrNull { it.isDirectory }
                ?: throw IllegalStateException("ساختار فایل مدل دانلودشده نامعتبر است.")

            modelDir.deleteRecursively()
            if (!innerRoot.renameTo(modelDir)) {
                innerRoot.copyRecursively(modelDir, overwrite = true)
            }
            extractTmp.deleteRecursively()
            zipFile.delete()

            if (!isModelInstalled()) {
                throw IllegalStateException("مدل گفتار انگلیسی به‌طور کامل نصب نشد.")
            }

            refreshStatus()
            Result.success(Unit)
        } catch (e: CancellationException) {
            zipFile.delete()
            extractTmp.deleteRecursively()
            refreshStatus()
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to download Vosk EN model", e)
            zipFile.delete()
            extractTmp.deleteRecursively()
            val msg = "خطا در دریافت مدل گفتار آفلاین: ${e.localizedMessage ?: "اتصال اینترنت را بررسی کنید"}"
            _state.value = VoskEnModelState.Error(msg)
            Result.failure(IllegalStateException(msg, e))
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun deleteModel() = withContext(Dispatchers.IO) {
        modelDir.deleteRecursively()
        refreshStatus()
    }

    private fun directorySizeMb(dir: File): Int {
        val bytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return (bytes / (1024L * 1024L)).toInt().coerceAtLeast(1)
    }

    companion object {
        private const val TAG = "VoskModelManager"
        private const val MODEL_FOLDER_NAME = "vosk-en-small"
        private const val VOSK_EN_SMALL_URL =
            "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
        private const val EXPECTED_ZIP_BYTES = 41_200_000L
    }
}
