package app.phone_usb_backup.ui.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.createBitmap
import androidx.core.graphics.set
import androidx.core.graphics.withTranslation
import androidx.print.PrintHelper
import app.phone_usb_backup.R
import app.phone_usb_backup.crypto.Encryption
import app.phone_usb_backup.ui.theme.LocalCalm
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.launch

@Composable
private fun DialogAction(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    TextButton(onClick, Modifier.heightIn(min = 48.dp), enabled = enabled) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, error: String? = null) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, isError = error != null,
        supportingText = error?.let { { Text(it) } },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
}

/** A new backup password, typed twice (at least [Encryption.MIN_PASSWORD] characters). */
@Composable
fun NewPasswordDialog(title: String, text: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var pw by rememberSaveable { mutableStateOf("") }
    var again by rememberSaveable { mutableStateOf("") }
    val short = pw.isNotEmpty() && pw.length < Encryption.MIN_PASSWORD
    val mismatch = again.isNotEmpty() && again != pw
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text, style = MaterialTheme.typography.bodyLarge)
                PasswordField(
                    pw, { pw = it }, stringResource(R.string.key_password),
                    if (short) pluralStringResource(R.plurals.key_password_short, Encryption.MIN_PASSWORD, Encryption.MIN_PASSWORD) else null,
                )
                PasswordField(again, { again = it }, stringResource(R.string.key_password_again), if (mismatch) stringResource(R.string.key_password_mismatch) else null)
            }
        },
        confirmButton = { DialogAction(stringResource(R.string.action_next), { onDone(pw) }, enabled = pw.length >= Encryption.MIN_PASSWORD && pw == again) },
        dismissButton = { DialogAction(stringResource(R.string.action_cancel), onDismiss) },
    )
}

/** The backup password, to unlock the key on a phone that lost it; [unlock] is slow (scrypt). */
@Composable
fun UnlockKeyDialog(unlock: suspend (String) -> Boolean, onDone: () -> Unit, onDismiss: () -> Unit) {
    var pw by rememberSaveable { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { Text(stringResource(R.string.key_unlock_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.key_unlock_text), style = MaterialTheme.typography.bodyLarge)
                PasswordField(pw, { pw = it; wrong = false }, stringResource(R.string.key_password), if (wrong) stringResource(R.string.key_password_wrong) else null)
                if (working) CircularProgressIndicator(Modifier.size(28.dp).align(Alignment.CenterHorizontally), color = LocalCalm.current.primary)
            }
        },
        confirmButton = {
            DialogAction(stringResource(R.string.key_unlock_confirm), {
                working = true
                scope.launch {
                    val ok = unlock(pw)
                    working = false
                    if (ok) onDone() else wrong = true
                }
            }, enabled = pw.isNotEmpty() && !working)
        },
        dismissButton = { DialogAction(stringResource(R.string.action_cancel), onDismiss, enabled = !working) },
    )
}

/** A QR code of [text], black on white. */
fun qrBitmap(text: String, size: Int): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val bmp = createBitmap(size, size, Bitmap.Config.RGB_565)
    for (y in 0 until size) for (x in 0 until size) bmp[x, y] = if (matrix[x, y]) Color.BLACK else Color.WHITE
    return bmp
}

/** A printable A4 page with the recovery key as text and as a QR code, and a few words on how to use it. */
private fun recoveryPage(context: Context, key: String): Bitmap {
    val w = 1240
    val h = 1754
    val page = createBitmap(w, h, Bitmap.Config.RGB_565)
    val canvas = Canvas(page)
    canvas.drawColor(Color.WHITE)
    val margin = 100f
    var y = margin
    fun block(text: String, size: Float, bold: Boolean = false, mono: Boolean = false) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = size
            typeface = if (mono) Typeface.MONOSPACE else if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        @Suppress("DEPRECATION")
        val layout = StaticLayout(text, paint, (w - 2 * margin).toInt(), Layout.Alignment.ALIGN_NORMAL, 1.2f, 0f, false)
        canvas.withTranslation(margin, y) { layout.draw(this) }
        y += layout.height + 40
    }
    block(context.getString(R.string.key_page_title, context.getString(R.string.app_name)), 56f, bold = true)
    block(context.getString(R.string.key_page_text), 34f)
    block(key, 40f, mono = true)
    canvas.drawBitmap(qrBitmap(key, 600), (w - 600) / 2f, y, null)
    return page
}

/**
 * The recovery key, shown once while encryption is switched on (and again from the settings): as text, as a QR code
 * and printable. "Turn on" is enabled only once the helper confirms the key was kept.
 */
@Composable
fun RecoveryKeyDialog(key: String, confirm: String?, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var kept by rememberSaveable { mutableStateOf(false) }
    val qr = remember(key) { qrBitmap(key, 512).asImageBitmap() }
    val jobName = stringResource(R.string.key_recovery_title)
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(16.dp),
        title = { Text(stringResource(R.string.key_recovery_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.key_recovery_text), style = MaterialTheme.typography.bodyLarge)
                SelectionContainer {
                    Text(key, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace))
                }
                Image(qr, stringResource(R.string.key_recovery_qr_cd), Modifier.size(220.dp).align(Alignment.CenterHorizontally))
                TextButton(
                    { PrintHelper(context).apply { scaleMode = PrintHelper.SCALE_MODE_FIT }.printBitmap(jobName, recoveryPage(context, key)) },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.key_recovery_print), style = MaterialTheme.typography.labelLarge) }
                if (confirm != null) {
                    val c = LocalCalm.current
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(kept, role = Role.Checkbox) { kept = it },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Checkbox(kept, null, colors = CheckboxDefaults.colors(checkedColor = c.primary, checkmarkColor = c.onPrimary))
                        Text(stringResource(R.string.key_recovery_kept), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            if (confirm != null) DialogAction(confirm, onConfirm, enabled = kept) else DialogAction(stringResource(R.string.action_ok), onDismiss)
        },
        dismissButton = { if (confirm != null) DialogAction(stringResource(R.string.action_cancel), onDismiss) },
    )
}
