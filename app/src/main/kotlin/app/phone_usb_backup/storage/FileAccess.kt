package app.phone_usb_backup.storage

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.net.toUri

/** Android 8-10: reading shared storage for backups, and writing it to restore files and to free up space. */
val LEGACY_STORAGE_PERMISSIONS = arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)

/** Whether the app may read and write the phone's shared storage (all-files access on Android 11+). */
fun hasFileAccess(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
    else LEGACY_STORAGE_PERMISSIONS.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

/**
 * Opens Android's screen where the person allows the app to read the phone's files: the all-files access page on
 * Android 11+, the app's own settings page (Permissions) before that.
 */
fun openFileAccessSettings(context: Context) {
    val pkg = "package:${context.packageName}".toUri()
    val first = if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg)
    else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
    val fallback = if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
    else Intent(Settings.ACTION_SETTINGS)
    runCatching { context.startActivity(first) }.onFailure { runCatching { context.startActivity(fallback) } }
}

/** Opens the app's notification settings, where its notifications are switched on (the app's page as a fallback). */
fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    runCatching { context.startActivity(intent) }.onFailure { openAppSettings(context) }
}

/** Opens the app's own page in Android's settings, where its permissions (contacts, calendar) are switched on. */
fun openAppSettings(context: Context) {
    runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())) }
}
