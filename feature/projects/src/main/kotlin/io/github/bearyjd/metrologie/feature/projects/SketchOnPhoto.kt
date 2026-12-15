package io.github.bearyjd.metrologie.feature.projects

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.perception.shape.EdgeSnap
import io.github.bearyjd.metrologie.perception.shape.PhoneFrame
import io.github.bearyjd.metrologie.perception.shape.PhoneOutline
import io.github.bearyjd.metrologie.session.CaseSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private class Cut(val role: CutRole, val r: EdgeSnap.Rect)
private class Analysed(val frame: PhoneFrame, val radiusMm: Double, val basis: RadiusBasis)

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

private class Raw(val gray: ByteArray, val w: Int, val h: Int)

/** The user's four taps become the outline: straighten from them, then read the corner radius from the straightened picture if it can be found. */
private fun straighten(raw: Raw, corners: List<Offset>, lengthMm: Double, widthMm: Double): Analysed? {
    val frame = PhoneFrame.fromCorners(raw.gray, raw.w, raw.h, corners.map { it.x.toDouble() to it.y.toDouble() }, lengthMm, widthMm) ?: return null
    val fit = PhoneOutline.fit(frame.gray, frame.width, frame.height)
    val radius = radiusOf(fit, frame.pxPerMm)
    return Analysed(frame, radius.mm, radius.basis)
}

private fun toBitmap(g: ByteArray, w: Int, h: Int): Bitmap {
    val px = IntArray(w * h) { i -> val v = g[i].toInt() and 0xFF; (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
}

private fun fmt(v: Double) = String.format(Locale.US, "%.1f", v)

/**
 * Photo sketch of the corner radius and cut-outs (docs/PHOTO_SKETCH_PLAN.md, ADR-0015, docs/prp/m10-slice1-sketch-to-case.md): photo,
 * found outline, drag boxes that snap to edges, sizes in mm. Scale comes only from the measured length and width in [phone].
 * Everything shown is ESTIMATED from pixels, except a corner radius that could not be found: that is the default, shown and exported as ASSUMED. [onConfirmed] is called only after the person has seen every cut-out with its values
 * and ticked the confirmation; closing any other way hands nothing on. UNVERIFIED-ON-HARDWARE: not run on a phone.
 */
@Composable
public fun CaseSketchEditor(phone: CaseSize, onConfirmed: (CaseSketch) -> Unit, onClose: () -> Unit) {
    val lengthMm = phone.lengthMm; val widthMm = phone.widthMm
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember { File(context.cacheDir, "photo/sketch.jpg") }
    DisposableEffect(Unit) { file.delete(); onDispose { file.delete() } }
    var analysed by remember { mutableStateOf<Analysed?>(null) }
    var raw by remember { mutableStateOf<Raw?>(null) }
    var rawBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val corners = remember { mutableStateListOf<Offset>() }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    var role by remember { mutableStateOf(CutRole.CAMERA) }
    val cuts = remember { mutableStateListOf<Cut>() }
    var dragFrom by remember { mutableStateOf<Offset?>(null) }
    var dragTo by remember { mutableStateOf<Offset?>(null) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    var ticked by remember { mutableStateOf<CaseSketch?>(null) }
    val badCorners = stringResource(R.string.sketch_bad_corners)
    val badPhoto = stringResource(R.string.phone_lookup_bad_photo)
    val noCamera = stringResource(R.string.phone_lookup_no_camera)
    val denied = stringResource(R.string.projects_photo_denied)

    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        capturing = false
        if (!ok) { file.delete(); return@rememberLauncherForActivityResult }
        working = true; note = null
        scope.launch {
            val r = try {
                withContext(Dispatchers.Default) { decodeGray(file, 1200) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } finally { file.delete() }
            working = false
            if (r == null) { note = badPhoto; return@launch }
            raw = Raw(r.first, r.second, r.third); rawBitmap = toBitmap(r.first, r.second, r.third)
            analysed = null; bitmap = null; corners.clear(); cuts.clear()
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
                }, enabled = !working && !capturing, modifier = Modifier.fillMaxWidth()) { Text(stringResource(if (raw == null) R.string.sketch_take else R.string.sketch_retake)) }
                if (working) Text(stringResource(R.string.ask_app_working), style = MaterialTheme.typography.bodySmall)
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                val rw = raw; val rb = rawBitmap
                if (rw != null && rb != null && analysed == null) {
                    Text(stringResource(R.string.sketch_tap_corners, corners.size), style = MaterialTheme.typography.bodyMedium)
                    val rimg = remember(rb) { rb.asImageBitmap() }
                    Canvas(
                        Modifier.fillMaxWidth().aspectRatio(rw.w.toFloat() / rw.h).onSizeChanged { box = it }
                            .pointerInput(rw) {
                                detectTapGestures { p ->
                                    if (corners.size < 4 && box.width > 0) {
                                        val k = rw.w.toFloat() / box.width
                                        corners += Offset(p.x * k, p.y * k)
                                        if (corners.size == 4) {
                                            val a = straighten(rw, corners.toList(), lengthMm, widthMm)
                                            if (a == null) { note = badCorners; corners.clear() } else { note = null; analysed = a; bitmap = toBitmap(a.frame.gray, a.frame.width, a.frame.height); cuts.clear() }
                                        }
                                    }
                                }
                            },
                    ) {
                        drawImage(rimg, dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()))
                        val k = size.width / rw.w
                        corners.forEachIndexed { i, c ->
                            drawCircle(Color(0xFFFFD600), 14f, Offset(c.x * k, c.y * k), style = Stroke(4f))
                            if (i > 0) drawLine(Color(0xFFFFD600), Offset(corners[i - 1].x * k, corners[i - 1].y * k), Offset(c.x * k, c.y * k), 3f)
                        }
                    }
                    if (corners.isNotEmpty()) TextButton(onClick = { corners.clear() }) { Text(stringResource(R.string.sketch_redo)) }
                }
                val a = analysed; val bmp = bitmap
                if (a != null && bmp != null) {
                    TextButton(onClick = { analysed = null; bitmap = null; corners.clear(); cuts.clear() }) { Text(stringResource(R.string.sketch_redo_corners)) }
                    val f = a.frame
                    Text(
                        stringResource(
                            when (a.basis) {
                                RadiusBasis.FITTED -> R.string.sketch_radius
                                RadiusBasis.FITTED_UNSURE -> R.string.sketch_radius_unsure
                                RadiusBasis.DEFAULT -> R.string.sketch_radius_default
                            },
                            fmt(a.radiusMm),
                        ),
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
                    val review = reviewSketch(a.radiusMm, cuts.map { cutoutOf(it.role, it.r, f) }, phone, a.basis != RadiusBasis.DEFAULT)
                    Text(stringResource(R.string.sketch_review_title), style = MaterialTheme.typography.titleSmall)
                    val (basisText, confirmText) = reviewStringsFor(a.basis)
                    Text(stringResource(basisText), style = MaterialTheme.typography.bodySmall)
                    if (cuts.isEmpty()) Text(stringResource(R.string.sketch_review_none), style = MaterialTheme.typography.bodySmall)
                    review.problems.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    val agreed = ticked == review.sketch && review.problems.isEmpty()
                    Row(
                        Modifier.fillMaxWidth().toggleable(agreed, enabled = review.problems.isEmpty(), role = Role.Checkbox) { ticked = if (it) review.sketch else null },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(checked = agreed, onCheckedChange = null, enabled = review.problems.isEmpty())
                        Text(stringResource(confirmText), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            val agreed = ticked
            TextButton(onClick = { agreed?.let(onConfirmed) }, enabled = agreed != null && analysed != null && agreed == currentSketch(analysed, cuts, phone)) { Text(stringResource(R.string.sketch_use)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.sketch_close_without)) } },
    )
}

/** The sketch as it stands now, for comparing with the one that was confirmed; null before the corners are placed. */
private fun currentSketch(a: Analysed?, cuts: List<Cut>, size: CaseSize): CaseSketch? =
    a?.let { reviewSketch(it.radiusMm, cuts.map { c -> cutoutOf(c.role, c.r, it.frame) }, size, it.basis != RadiusBasis.DEFAULT).sketch }
