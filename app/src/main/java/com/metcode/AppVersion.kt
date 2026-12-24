package com.metcode

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Centralized utility for accessing the installed application version dynamically.
 */
object AppVersion {

    fun get(context: Context): String {
        return try {
            if (Build.VERSION.SDK_INT >= 33) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                ).versionName ?: ""
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
            }
        } catch (_: Exception) {
            ""
        }
    }
}
