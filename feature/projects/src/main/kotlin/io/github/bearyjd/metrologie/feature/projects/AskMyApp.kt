package io.github.bearyjd.metrologie.feature.projects

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import java.io.File

/**
 * "Ask my Claude or ChatGPT app": this app has no connection to any assistant. It prepares a picture and the question,
 * the user picks the chat app in the system share sheet (their own plan, their own account), then pastes the answer
 * back. No key, no network code, all flavours. The answer is a claim to be checked, never a measurement (ADR-0014).
 */
@Composable
internal fun AskMyApp(onFound: (PhoneSpec) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember { File(context.cacheDir, "photo/ask.jpg") }
    val shareFile = remember { File(context.cacheDir, "photo/ask_share.jpg") }
    DisposableEffect(Unit) { file.delete(); shareFile.delete(); onDispose { file.delete(); shareFile.delete() } }
    var pending by remember { mutableStateOf<ByteArray?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val badPhotoText = stringResource(R.string.phone_lookup_bad_photo)
    val noCameraText = stringResource(R.string.phone_lookup_no_camera)
    val deniedText = stringResource(R.string.projects_photo_denied)
    val noChatText = stringResource(R.string.ask_app_no_chat)
    val emptyClipText = stringResource(R.string.ask_app_empty_clip)
    val chooserTitle = stringResource(R.string.ask_app_chooser)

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
            if (jpeg == null) note = badPhotoText else pending = jpeg
        }
    }
    fun shoot() {
        if (capturing) return
        capturing = true
        file.parentFile?.mkdirs(); file.delete()
        try {
            take.launch(FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file))
        } catch (_: ActivityNotFoundException) { capturing = false; file.delete(); note = noCameraText }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) shoot() else note = deniedText }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            if (granted) shoot() else ask.launch(Manifest.permission.CAMERA)
        }, enabled = !working && !capturing, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ask_app_share)) }
        OutlinedButton(onClick = {
            val text = clipboardText(context)
            if (text.isNullOrBlank()) note = emptyClipText
            else PhoneAnswer.parse(text).fold(onSuccess = { note = null; onFound(it) }, onFailure = { note = lookupFailureText(it) })
        }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ask_app_paste)) }
        Text(stringResource(R.string.ask_app_hint), style = MaterialTheme.typography.bodySmall)
        if (working) Text(stringResource(R.string.ask_app_working), style = MaterialTheme.typography.bodySmall)
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
    pending?.let { jpeg ->
        SendPreview(
            jpeg,
            onSend = {
                pending = null
                try {
                    shareFile.parentFile?.mkdirs(); shareFile.writeBytes(jpeg)
                    // Copy the question too: some chat apps drop the text that comes with a shared picture.
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("question", PhoneAnswer.PROMPT))
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", shareFile)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "image/jpeg"; putExtra(Intent.EXTRA_STREAM, uri); putExtra(Intent.EXTRA_TEXT, PhoneAnswer.PROMPT)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                } catch (_: ActivityNotFoundException) { note = noChatText } catch (_: java.io.IOException) { note = badPhotoText }
            },
            onRetake = { pending = null; shoot() },
            onCancel = { pending = null },
            body = R.string.ask_app_preview_body, sendLabel = R.string.ask_app_share_send,
        )
    }
}

private fun clipboardText(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()?.take(20_000)
}
