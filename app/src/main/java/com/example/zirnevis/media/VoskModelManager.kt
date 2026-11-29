package com.example.zirnevis.media

import android.content.Context
import android.util.Log
import com.example.zirnevis.model.VoskModelProfile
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
    data class NotInstalled(val profile: VoskModelProfile) : VoskEnModelState
    data class Downloading(val progressPercent: Int, val profile: VoskModelProfile) : VoskEnModelState
    data class Ready(val sizeMb: Int, val profile: VoskModelProfile) : VoskEnModelState
    data class Error(val message: String, val profile: VoskModelProfile) : VoskEnModelState
}

class VoskModelManager(private val context: Context) {

    private val modelsRoot: File by lazy {
        File(context.filesDir, "models").apply { mkdirs() }
    }

    @Volatile
    var activeProfile: VoskModelProfile = VoskModelProfile.FAST_SMALL
        private set

    val modelDir: File
        get() = dirFor(activeProfile)

    private val _state = MutableStateFlow<VoskEnModelState>(VoskEnModelState.NotInstalled(activeProfile))
    val state: StateFlow<VoskEnModelState> = _state.asStateFlow()

    init {
        refreshStatus()
    }

    fun dirFor(profile: VoskModelProfile): File = File(modelsRoot, profile.folderName)

    fun setActiveProfile(profile: VoskModelProfile) {
        if (activeProfile != profile) {
            activeProfile = profile
            refreshStatus()
        }
    }

    fun refreshStatus() {
        val profile = activeProfile
        val dir = dirFor(profile)
        _state.value = if (isProfileInstalled(profile)) {
            VoskEnModelState.Ready(sizeMb = directorySizeMb(dir), profile = profile)
        } else {
            VoskEnModelState.NotInstalled(profile = profile)
        }
    }

    fun isModelInstalled(): Boolean = isProfileInstalled(activeProfile)

    fun isProfileInstalled(profile: VoskModelProfile): Boolean {
        val dir = dirFor(profile)
        if (!dir.exists() || !dir.isDirectory) return false
        val amDir = File(dir, "am")
        val confDir = File(dir, "conf")
        return amDir.isDirectory && confDir.isDirectory
    }

    suspend fun downloadEnglishModel(
        profile: VoskModelProfile = activeProfile,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        activeProfile = profile
        if (isProfileInstalled(profile)) {
            refreshStatus()
            return@withContext Result.success(Unit)
        }

        val targetDir = dirFor(profile)
        val zipFile = File(modelsRoot, "${profile.folderName}.zip.tmp")
        val extractTmp = File(modelsRoot, "${profile.folderName}_tmp")
        var connection: HttpURLConnection? = null

        try {
            _state.value = VoskEnModelState.Downloading(0, profile)
            zipFile.delete()
            extractTmp.deleteRecursively()
            extractTmp.mkdirs()

            val url = URL(profile.downloadUrl)
            connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 45_000
                instanceFollowRedirects = true
                requestMethod = "GET"
            }
            connection.connect()
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("خطای سرور در دانلود مدل گفتار (کد ${connection.responseCode})")
            }

            val totalBytes = connection.contentLengthLong.takeIf { it > 0L } ?: profile.expectedZipBytes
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
                        _state.value = VoskEnModelState.Downloading(pct, profile)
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
            _state.value = VoskEnModelState.Downloading(95, profile)

            val innerRoot = extractTmp.listFiles()?.firstOrNull { it.isDirectory }
                ?: throw IllegalStateException("ساختار فایل مدل دانلودشده نامعتبر است.")

            targetDir.deleteRecursively()
            if (!innerRoot.renameTo(targetDir)) {
                innerRoot.copyRecursively(targetDir, overwrite = true)
            }
            extractTmp.deleteRecursively()
            zipFile.delete()

            if (!isProfileInstalled(profile)) {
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
            Log.e(TAG, "Failed to download Vosk EN model ($profile)", e)
            zipFile.delete()
            extractTmp.deleteRecursively()
            val msg = "خطا در دریافت مدل گفتار آفلاین: ${e.localizedMessage ?: "اتصال اینترنت را بررسی کنید"}"
            _state.value = VoskEnModelState.Error(msg, profile)
            Result.failure(IllegalStateException(msg, e))
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun deleteModel() = withContext(Dispatchers.IO) {
        VoskModelProfile.entries.forEach { profile ->
            dirFor(profile).deleteRecursively()
        }
        refreshStatus()
    }

    private fun directorySizeMb(dir: File): Int {
        val bytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return (bytes / (1024L * 1024L)).toInt().coerceAtLeast(1)
    }

    companion object {
        private const val TAG = "VoskModelManager"
    }
}
