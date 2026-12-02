package app.phone_usb_backup.ui.settings

import app.phone_usb_backup.ui.ActionRow
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import kotlinx.coroutines.delay
import app.phone_usb_backup.core.settings.UnlockResult
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.phone_usb_backup.BuildConfig
import app.phone_usb_backup.R
import app.phone_usb_backup.core.settings.PinHasher
import app.phone_usb_backup.ui.RadioRow
import app.phone_usb_backup.ui.theme.LocalCalm
import kotlinx.coroutines.launch

@Composable
private fun DialogButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    TextButton(onClick, Modifier.heightIn(min = 48.dp), enabled = enabled) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

@Composable
private fun PinField(value: String, onChange: (String) -> Unit, label: String, error: String? = null, onDone: (() -> Unit)? = null) {
    OutlinedTextField(
        value, { v -> onChange(v.filter { it.isDigit() }.take(8)) },
        label = { Text(label) }, singleLine = true, isError = error != null,
        supportingText = error?.let { { Text(it) } },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        textStyle = MaterialTheme.typography.titleLarge,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Asks for the helper PIN. [onForgot] offers the full reset. */
@Composable
fun UnlockDialog(check: suspend (String) -> UnlockResult, onDone: () -> Unit, onDismiss: () -> Unit, onForgot: () -> Unit) {
    var pin by rememberSaveable { mutableStateOf("") }
    var wrong by rememberSaveable { mutableStateOf(false) }
    var waitSeconds by rememberSaveable { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    // Count down the wait after too many wrong PINs, so the dialog says when to try again.
    LaunchedEffect(waitSeconds > 0) {
        while (waitSeconds > 0) {
            delay(1_000)
            waitSeconds--
        }
    }
    val error = when {
        waitSeconds > 0 -> pluralStringResource(R.plurals.pin_wait, waitSeconds, waitSeconds)
        wrong -> stringResource(R.string.pin_wrong)
        else -> null
    }
    var checking by remember { mutableStateOf(false) }
    val canSubmit = pin.length >= 4 && waitSeconds == 0 && !checking
    val submit = {
        checking = true
        scope.launch {
            try {
                when (val r = check(pin)) {
                    UnlockResult.Ok -> onDone()
                    UnlockResult.Wrong -> wrong = true
                    is UnlockResult.Wait -> { pin = ""; waitSeconds = ((r.ms + 999) / 1000).toInt() }
                }
            } finally {
                checking = false
            }
        }
        Unit
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pin_unlock_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.pin_unlock_text), style = MaterialTheme.typography.bodyLarge)
                PinField(pin, { pin = it; wrong = false }, stringResource(R.string.pin_label), error, onDone = { if (canSubmit) submit() })
                // Checking a PIN takes a moment on a slow phone: show it, and take one tap at a time.
                if (checking) CircularProgressIndicator(Modifier.size(28.dp).align(Alignment.CenterHorizontally), color = LocalCalm.current.primary)
                TextButton(onForgot, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.pin_forgot)) }
            }
        },
        confirmButton = { DialogButton(stringResource(R.string.pin_unlock), submit, canSubmit) },
        dismissButton = { DialogButton(stringResource(R.string.action_cancel), onDismiss) },
    )
}

@Composable
fun SetPinDialog(onSet: (String) -> Unit, onDismiss: () -> Unit) {
    var pin by rememberSaveable { mutableStateOf("") }
    var again by rememberSaveable { mutableStateOf("") }
    val mismatch = again.length >= pin.length && again.isNotEmpty() && again != pin
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pin_set_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.pin_set_text), style = MaterialTheme.typography.bodyLarge)
                PinField(pin, { pin = it }, stringResource(R.string.pin_new))
                PinField(again, { again = it }, stringResource(R.string.pin_again), if (mismatch) stringResource(R.string.pin_mismatch) else null)
            }
        },
        confirmButton = { DialogButton(stringResource(R.string.action_save), { onSet(pin) }, PinHasher.isValid(pin) && pin == again) },
        dismissButton = { DialogButton(stringResource(R.string.action_cancel), onDismiss) },
    )
}

@Composable
fun ChoiceDialog(title: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEachIndexed { i, o -> RadioRow(o, i == selected, { onSelect(i); onDismiss() }) }
            }
        },
        confirmButton = { DialogButton(stringResource(R.string.action_cancel), onDismiss) },
    )
}

/** A short menu of actions (not a choice between options): each row does something and closes the dialog. */
@Composable
fun ActionDialog(title: String, actions: List<String>, onAction: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                actions.forEachIndexed { i, a -> ActionRow(a, { onAction(i); onDismiss() }) }
            }
        },
        confirmButton = { DialogButton(stringResource(R.string.action_cancel), onDismiss) },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
        confirmButton = { DialogButton(confirm, { onConfirm(); onDismiss() }) },
        dismissButton = { DialogButton(stringResource(R.string.action_cancel), onDismiss) },
    )
}

@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val url = BuildConfig.APP_URL
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.about_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE), style = MaterialTheme.typography.bodyMedium)
                if (url.isNotBlank()) {
                    // The URL is the link: underlined (not colour alone) and at least 48dp tall to tap.
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button) {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                } catch (_: Exception) {
                                    Toast.makeText(context, R.string.about_no_browser, Toast.LENGTH_SHORT).show()
                                }
                            },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            url,
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalCalm.current.primary,
                            textDecoration = TextDecoration.Underline,
                        )
                    }
                }
                Text(
                    stringResource(R.string.about_dedication),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalCalm.current.textSecondary,
                )
            }
        },
        confirmButton = { DialogButton(stringResource(R.string.action_close), onDismiss) },
    )
}

/** Opens the system folder picker for the USB drive and keeps read/write access to what is picked. */
@Composable
fun rememberDrivePicker(onPicked: (Uri) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            onPicked(uri)
        }
    }
    return { launcher.launch(null) }
}

fun Context.toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_LONG).show()
