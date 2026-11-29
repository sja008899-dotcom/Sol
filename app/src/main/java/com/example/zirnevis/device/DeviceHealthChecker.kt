package com.example.zirnevis.device

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs

data class DeviceHealthStatus(
    val deviceModel: String,
    val androidVersion: String,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val freeStorageGb: Double,
    val isLowRamClass: Boolean,
)

class DeviceHealthChecker(private val context: Context) {

    fun inspect(): DeviceHealthStatus {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        val totalRamMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(0L)
        val availRamMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(0L)
        val statFs = StatFs(Environment.getDataDirectory().path)
        val freeBytes = statFs.availableBytes
        val freeStorageGb = freeBytes / (1024.0 * 1024.0 * 1024.0)

        return DeviceHealthStatus(
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            totalRamMb = totalRamMb,
            availableRamMb = availRamMb,
            freeStorageGb = freeStorageGb,
            isLowRamClass = totalRamMb in 1L..4200L || am?.isLowRamDevice == true,
        )
    }
}
