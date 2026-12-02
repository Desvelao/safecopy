package app.phone_usb_backup.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import app.phone_usb_backup.R
import app.phone_usb_backup.core.settings.RegisteredDrive

/** "Drive A" or "Drive B", with the drive's own name when Android knows it: "Drive B (SANDISK)". */
fun driveName(context: Context, slot: Int, label: String?): String {
    val name = context.getString(if (slot == 2) R.string.drive_name_b else R.string.drive_name_a)
    return if (label.isNullOrBlank()) name else context.getString(R.string.drive_name_labelled, name, label)
}

fun driveName(context: Context, drive: RegisteredDrive): String = driveName(context, drive.slot, drive.label)

@Composable
fun driveName(drive: RegisteredDrive): String = driveName(LocalContext.current, drive)
