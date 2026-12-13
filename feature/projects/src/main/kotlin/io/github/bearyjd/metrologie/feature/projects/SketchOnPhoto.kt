package io.github.bearyjd.metrologie.feature.projects

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import io.github.bearyjd.metrologie.perception.shape.EdgeSnap
import io.github.bearyjd.metrologie.perception.shape.PhoneFrame
import io.github.bearyjd.metrologie.perception.shape.PhoneOutline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private enum class CutRole(val label: Int) { CAMERA(R.string.sketch_camera), BUTTON(R.string.sketch_button), PORT(R.string.sketch_port), SPEAKER(R.string.sketch_speaker) }
private class Cut(val role: CutRole, val r: EdgeSnap.Rect)
private class Analysed(val frame: PhoneFrame, val radiusMm: Double, val radiusUnsure: Boolean)

/** Decodes [file] to grey, longest side at most [maxSide]. */
private fun decodeGray(file: File, maxSide: Int): Triple<ByteArray, Int, Int> {
    val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val long = maxOf(info.size.width, info.size.height)
        if (long > maxSide) { val k = maxSide.toFloat() / long; decoder.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1)) }
    }
    val px = IntArray(bmp.width * bmp.height); bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
    val g = ByteArray(px.size) { i -> val c = px[i]; (((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000).toByte() }
    return Triple(g, bmp.width, bmp.height)
}

private fun analyse(file: File, lengthMm: Double, widthMm: Double): Pair<Analysed?, Int> { // second: message id when null
    val (g, w, h) = decodeGray(file, 1200)
    val fit = PhoneOutline.fit(g, w, h) ?: return null to R.string.sketch_no_phone
    if (fit.touchesBorder) return null to R.string.sketch_cut_off
    val frame = PhoneFrame.build(g, w, h, fit, lengthMm, widthMm) ?: return null to R.string.sketch_tilted
    return Analysed(frame, fit.cornerRadiusPx / frame.pxPerMm, !fit.radiusEstimatesAgree) to 0
}

private fun toBitmap(f: PhoneFrame): Bitmap {
    val px = IntArray(f.width * f.height) { i -> val v = f.gray[i].toInt() and 0xFF; (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
    return Bitmap.createBitmap(px, f.width, f.height, Bitmap.Config.ARGB_8888)
}

private fun fmt(v: Double) = String.format(Locale.US, "%.1f", v)

/**
 * First on-phone version of the photo sketch (docs/PHOTO_SKETCH_PLAN.md, ADR-0015): photo, found outline, drag boxes that snap to
 * edges, sizes in mm. Scale comes only from the typed length and width (the caliper readings). Nothing is saved or exported yet;
 * "Copy values" puts the numbers on the clipboard so detection quality can be judged. Everything shown is ESTIMATED from pixels.
 */
@Composable
internal fun SketchOnPhoto(lengthMm: Double, widthMm: Double, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember { File(context.cacheDir, "photo/sketch.jpg") }
    DisposableEffect(Unit) { file.delete(); onDispose { file.delete() } }
    var analysed by remember { mutableStateOf<Analysed?>(null) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    var role by remember { mutableStateOf(CutRole.CAMERA) }
    val cuts = remember { mutableStateListOf<Cut>() }
    var dragFrom by remember { mutableStateOf<Offset?>(null) }
    var dragTo by remember { mutableStateOf<Offset?>(null) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val badPhoto = stringResource(R.string.phone_lookup_bad_photo)
    val noCamera = stringResource(R.string.phone_lookup_no_camera)
    val denied = stringResource(R.string.projects_photo_denied)
    val msgNoPhone = stringResource(R.string.sketch_no_phone)
    val msgCutOff = stringResource(R.string.sketch_cut_off)
    val msgTilted = stringResource(R.string.sketch_tilted)

    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        capturing = false
        if (!ok) { file.delete(); return@rememberLauncherForActivityResult }
        working = true; note = null
        scope.launch {
            val r = try {
                withContext(Dispatchers.Default) { analyse(file, lengthMm, widthMm) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } finally { file.delete() }
            working = false
            if (r == null) { note = badPhoto; return@launch }
            val a = r.first
            if (a == null) { note = when (r.second) { R.string.sketch_no_phone -> msgNoPhone; R.string.sketch_cut_off -> msgCutOff; else -> msgTilted }; return@launch }
            analysed = a; bitmap = toBitmap(a.frame); cuts.clear()
        }
    }
    fun shoot() {
        if (capturing) return
        capturing = true; file.parentFile?.mkdirs(); file.delete()
        try { take.launch(FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)) }
        catch (_: ActivityNotFoundException) { capturing = false; note = noCamera }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) shoot() else note = denied }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.sketch_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.sketch_intro, fmt(lengthMm), fmt(widthMm)), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = {
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    if (granted) shoot() else ask.launch(Manifest.permission.CAMERA)
                }, enabled = !working && !capturing, modifier = Modifier.fillMaxWidth()) { Text(stringResource(if (analysed == null) R.string.sketch_take else R.string.sketch_retake)) }
                if (working) Text(stringResource(R.string.ask_app_working), style = MaterialTheme.typography.bodySmall)
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                val a = analysed; val bmp = bitmap
                if (a != null && bmp != null) {
                    val f = a.frame
                    Text(
                        stringResource(if (a.radiusUnsure) R.string.sketch_radius_unsure else R.string.sketch_radius, fmt(a.radiusMm)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CutRole.values().forEach { r -> FilterChip(selected = role == r, onClick = { role = r }, label = { Text(stringResource(r.label)) }) }
                    }
                    val img = remember(bmp) { bmp.asImageBitmap() }
                    Canvas(
                        Modifier.fillMaxWidth().aspectRatio(f.width.toFloat() / f.height).onSizeChanged { box = it }
                            .pointerInput(f, role) {
                                detectDragGestures(
                                    onDragStart = { dragFrom = it; dragTo = it },
                                    onDrag = { change, _ -> dragTo = change.position },
                                    onDragEnd = {
                                        val p = dragFrom; val q = dragTo
                                        dragFrom = null; dragTo = null
                                        if (p != null && q != null && box.width > 0) {
                                            val k = f.width.toDouble() / box.width
                                            val raw = EdgeSnap.Rect(minOf(p.x, q.x) * k, minOf(p.y, q.y) * k, maxOf(p.x, q.x) * k, maxOf(p.y, q.y) * k)
                                            if (raw.x1 - raw.x0 > 4 && raw.y1 - raw.y0 > 4) cuts += Cut(role, EdgeSnap.snap(f.gray, f.width, f.height, raw))
                                        }
                                    },
                                    onDragCancel = { dragFrom = null; dragTo = null },
                                )
                            },
                    ) {
                        drawImage(img, dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()))
                        val k = size.width / f.width
                        // The phone's outline from the caliper length and width, with the found corner radius.
                        val lw = (f.lengthMm * f.pxPerMm * k).toFloat(); val sw = (f.widthMm * f.pxPerMm * k).toFloat()
                        drawRoundRect(Color(0xFF00C853), topLeft = Offset((size.width - lw) / 2, (size.height - sw) / 2), size = Size(lw, sw), cornerRadius = CornerRadius((a.radiusMm * f.pxPerMm * k).toFloat()), style = Stroke(3f))
                        cuts.forEach { c -> drawRect(Color(0xFFFF1744), Offset((c.r.x0 * k).toFloat(), (c.r.y0 * k).toFloat()), Size(((c.r.x1 - c.r.x0) * k).toFloat(), ((c.r.y1 - c.r.y0) * k).toFloat()), style = Stroke(3f)) }
                        val p = dragFrom; val q = dragTo
                        if (p != null && q != null) drawRect(Color(0xFFFFD600), Offset(minOf(p.x, q.x), minOf(p.y, q.y)), Size(kotlin.math.abs(q.x - p.x), kotlin.math.abs(q.y - p.y)), style = Stroke(2f))
                    }
                    Text(stringResource(R.string.sketch_drag_hint), style = MaterialTheme.typography.bodySmall)
                    cuts.forEachIndexed { i, c ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                stringResource(R.string.sketch_cut_row, stringResource(c.role.label), fmt(f.xMm(c.r.x1) - f.xMm(c.r.x0)), fmt(f.yMm(c.r.y1) - f.yMm(c.r.y0)), fmt((f.xMm(c.r.x0) + f.xMm(c.r.x1)) / 2), fmt((f.yMm(c.r.y0) + f.yMm(c.r.y1)) / 2)),
                                style = MaterialTheme.typography.bodySmall, modifier = Modifier,
                            )
                            TextButton(onClick = { cuts.removeAt(i) }) { Text(stringResource(R.string.sketch_delete)) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val a = analysed
            TextButton(onClick = {
                if (a != null) {
                    val f = a.frame
                    val text = buildString {
                        append("phone ${fmt(lengthMm)} x ${fmt(widthMm)} mm (caliper), scale ${String.format(Locale.US, "%.3f", f.pxPerMm)} px/mm, skew ${fmt(f.skewPercent)} %\n")
                        append("corner radius ${fmt(a.radiusMm)} mm ESTIMATED${if (a.radiusUnsure) " (estimators disagree)" else ""}\n")
                        cuts.forEach { c -> append("${c.role} x ${fmt(f.xMm(c.r.x0))}..${fmt(f.xMm(c.r.x1))} y ${fmt(f.yMm(c.r.y0))}..${fmt(f.yMm(c.r.y1))} mm (centre origin, picture axes)\n") }
                    }
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("sketch", text))
                }
                onClose()
            }) { Text(stringResource(if (analysed != null) R.string.sketch_copy else R.string.projects_cancel)) }
        },
    )
}
