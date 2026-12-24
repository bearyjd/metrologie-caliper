package io.github.bearyjd.metrologie.feature.projects

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.fillMaxWidth
import io.github.bearyjd.metrologie.ui.design.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/** Longest side of the picture that leaves the phone. Enough to read a model, far less than the camera produces. */
internal const val UPLOAD_LONG_SIDE = 1024

/**
 * Decodes [file] with its orientation applied, scales it down and re-encodes it as JPEG. A re-encoded bitmap carries
 * no EXIF (no location, no device tags), which is what the privacy rule for anything that leaves the device needs.
 */
internal fun prepareUpload(file: File): ByteArray {
    val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val long = maxOf(info.size.width, info.size.height)
        if (long > UPLOAD_LONG_SIDE) { val k = UPLOAD_LONG_SIDE.toFloat() / long; decoder.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1)) }
    }
    return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
}

/** Plain-words message for a lookup failure; never includes the key. */
internal fun lookupFailureText(e: Throwable): String = if (e is LookupFailure) (e.message ?: "the lookup failed").take(160) else "The lookup failed."

/**
 * "Fill from a photo": key (once) -> consent for this one upload -> camera -> lookup -> [onFound]. Nothing is sent
 * before the consent button is pressed, and the photo file is deleted as soon as it has been read (ADR-0014).
 */
@Composable
internal fun PhoneLookup(assist: PhoneAssist, onFound: (PhoneSpec) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember { File(context.cacheDir, "photo/phone.jpg") }
    DisposableEffect(Unit) { file.delete(); onDispose { file.delete() } }
    var askKey by remember { mutableStateOf(false) }
    var consent by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var hasKey by remember { mutableStateOf(assist.hasKey()) }
    val badPhotoText = stringResource(R.string.phone_lookup_bad_photo)
    val noCameraText = stringResource(R.string.phone_lookup_no_camera)
    val deniedText = stringResource(R.string.projects_photo_denied)
    var pending by remember { mutableStateOf<ByteArray?>(null) }

    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        capturing = false
        if (!ok) { file.delete(); return@rememberLauncherForActivityResult }
        working = true; note = null
        scope.launch {
            val jpeg = try {
                withContext(Dispatchers.Default) { prepareUpload(file) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } finally { file.delete() }
            working = false
            if (jpeg == null) note = badPhotoText else pending = jpeg // nothing is sent until the user has seen this exact picture and pressed Send
        }
    }
    fun shoot() {
        if (capturing) return
        capturing = true
        file.parentFile?.mkdirs(); file.delete()
        try {
            take.launch(FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file))
        } catch (_: android.content.ActivityNotFoundException) {
            capturing = false; file.delete(); note = noCameraText
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) shoot() else note = deniedText }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = { if (!hasKey) askKey = true else consent = true }, enabled = !working && !capturing, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.phone_lookup_button))
        }
        if (working) Text(stringResource(R.string.phone_lookup_working), style = MaterialTheme.typography.bodySmall)
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        if (hasKey) TextButton(onClick = { assist.forgetKey(); hasKey = false }) { Text(stringResource(R.string.phone_lookup_forget_key)) }
    }
    if (askKey) {
        var key by remember { mutableStateOf("") }
        var keyBad by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { askKey = false },
            title = { Text(stringResource(R.string.phone_lookup_key_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.phone_lookup_key_body), style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        key, { key = it.take(200); keyBad = false }, label = { Text(stringResource(R.string.phone_lookup_key_label)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, autoCorrectEnabled = false),
                        isError = keyBad,
                    )
                    if (keyBad) Text(stringResource(R.string.phone_lookup_key_bad), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { if (assist.saveKey(key)) { hasKey = true; askKey = false; consent = true } else keyBad = true }, enabled = key.isNotBlank()) { Text(stringResource(R.string.phone_lookup_key_save)) } },
            dismissButton = { TextButton(onClick = { askKey = false }) { Text(stringResource(R.string.projects_cancel)) } },
        )
    }
    pending?.let { jpeg ->
        SendPreview(
            jpeg,
            onSend = {
                pending = null; working = true; note = null
                scope.launch {
                    assist.identify(jpeg).fold(
                        onSuccess = { onFound(it) },
                        onFailure = { if (it is kotlinx.coroutines.CancellationException) throw it; note = lookupFailureText(it) },
                    )
                    working = false
                }
            },
            onRetake = { pending = null; shoot() },
            onCancel = { pending = null },
        )
    }
    if (consent) {
        AlertDialog(
            onDismissRequest = { consent = false },
            title = { Text(stringResource(R.string.phone_lookup_consent_title)) },
            text = { Text(stringResource(R.string.phone_lookup_consent_body, assist.serviceName() ?: "")) },
            confirmButton = {
                TextButton(onClick = {
                    consent = false
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    if (granted) shoot() else ask.launch(Manifest.permission.CAMERA)
                }) { Text(stringResource(R.string.phone_lookup_consent_send)) }
            },
            dismissButton = { TextButton(onClick = { consent = false }) { Text(stringResource(R.string.projects_cancel)) } },
        )
    }
}

/** Last gate: the user sees the exact picture that will leave the phone. */
@Composable
internal fun SendPreview(jpeg: ByteArray, onSend: () -> Unit, onRetake: () -> Unit, onCancel: () -> Unit, body: Int = R.string.phone_lookup_preview_body, sendLabel: Int = R.string.phone_lookup_send) {
    val bmp = remember(jpeg) { android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.asImageBitmap() }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.phone_lookup_preview_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                bmp?.let { androidx.compose.foundation.Image(it, contentDescription = null, modifier = Modifier.fillMaxWidth()) }
                Text(stringResource(body), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onSend) { Text(stringResource(sendLabel)) } },
        dismissButton = { Row { TextButton(onClick = onRetake) { Text(stringResource(R.string.phone_lookup_retake)) }; TextButton(onClick = onCancel) { Text(stringResource(R.string.projects_cancel)) } } },
    )
}
