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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import io.github.bearyjd.metrologie.export.BumpoutKind
import io.github.bearyjd.metrologie.export.CaseBumpout
import io.github.bearyjd.metrologie.export.CaseCutout
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.CutoutPolygon
import io.github.bearyjd.metrologie.export.CutoutRole
import io.github.bearyjd.metrologie.export.OutlinePointMm
import io.github.bearyjd.metrologie.export.ProtrusionStatus
import io.github.bearyjd.metrologie.perception.shape.EdgeSnap
import io.github.bearyjd.metrologie.perception.shape.PhoneFrame
import io.github.bearyjd.metrologie.perception.shape.PhoneOutline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private enum class CutRole(val label: Int) { CAMERA(R.string.sketch_camera), BUTTON(R.string.sketch_button), PORT(R.string.sketch_port), SPEAKER(R.string.sketch_speaker), BUMPOUT(R.string.sketch_bumpout) }
/**
 * [protrusion] is the text the user typed for a bump-out (ADR-0017); unused for the other roles. [shape] is a camera cut-out tapped point
 * by point (ADR-0019), in phone millimetres; [r] is then its bounding box in picture pixels.
 */
private class Cut(val role: CutRole, val r: EdgeSnap.Rect, val shape: CaseCutout? = null) {
    var protrusion by mutableStateOf("")
    /** The user answered "Yes, use it" to the check that the typed number is in millimetres; cleared whenever the text changes. */
    var unitChecked by mutableStateOf(false)
}
private class Analysed(val frame: PhoneFrame, val radiusMm: Double, val radiusUnsure: Boolean)

/** Decodes [file] to grey, longest side at most [maxSide]. */
private fun decodeGray(file: File, maxSide: Int): Triple<ByteArray, Int, Int> = decodeGray(ImageDecoder.createSource(file), maxSide)

/** Decodes a picture to grey in memory, longest side at most [maxSide] (EXIF orientation is applied by the decoder; nothing is written anywhere). */
internal fun decodeGray(source: ImageDecoder.Source, maxSide: Int): Triple<ByteArray, Int, Int> {
    val bmp = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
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
    return if (fit != null && !fit.touchesBorder) Analysed(frame, fit.cornerRadiusPx / frame.pxPerMm, !fit.radiusEstimatesAgree)
    else Analysed(frame, 8.0, true)
}

internal fun toBitmap(g: ByteArray, w: Int, h: Int): Bitmap {
    val px = IntArray(w * h) { i -> val v = g[i].toInt() and 0xFF; (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
}

private fun fmt(v: Double) = String.format(Locale.US, "%.1f", v)

/**
 * First on-phone version of the photo sketch (docs/PHOTO_SKETCH_PLAN.md, ADR-0015): photo, found outline, drag boxes that snap to
 * edges, sizes in mm. Scale comes only from the typed length and width (ASSUMED/typed, not a caliper measurement). When the project is created the sketch is saved into it as ESTIMATED, PROPOSED features (no uncertainty) and used by the case export;
 * "Copy values" puts the numbers on the clipboard so detection quality can be judged. Everything shown is ESTIMATED from pixels.
 */
@Composable
internal fun SketchOnPhoto(lengthMm: Double, widthMm: Double, onSketchChange: (CaseSketch?) -> Unit = {}) {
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
    // A camera cut-out can be a dragged box or a shape tapped point by point (ADR-0019). [shape]: the taps so far, in picture pixels.
    var tapShape by remember { mutableStateOf(false) }
    val shape = remember { mutableStateListOf<Offset>() }
    var shapeNote by remember { mutableStateOf<String?>(null) }
    var dragFrom by remember { mutableStateOf<Offset?>(null) }
    var dragTo by remember { mutableStateOf<Offset?>(null) }
    var box by remember { mutableStateOf(IntSize.Zero) }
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
            analysed = null; bitmap = null; corners.clear(); cuts.clear(); shape.clear(); shapeNote = null
        }
    }
    fun shoot() {
        if (capturing) return
        capturing = true; file.parentFile?.mkdirs(); file.delete()
        try { take.launch(FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)) }
        catch (_: ActivityNotFoundException) { capturing = false; note = noCamera }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) shoot() else note = denied }

    // The wizard's pinned button reads Done once an outline exists and Skip before (photoButton).
    // The sketch itself goes up too, so the wizard can save it into the project (ESTIMATED, PROPOSED, no uncertainty; ADR-0015).
    val current = analysed?.let { a ->
        caseSketchOf(
            a.radiusMm,
            cuts.filter { it.role != CutRole.BUMPOUT }.map { c -> c.shape ?: CaseCutout(CutoutRole.valueOf(c.role.name), a.frame.xMm(c.r.x0), a.frame.yMm(c.r.y0), a.frame.xMm(c.r.x1), a.frame.yMm(c.r.y1)) },
            cuts.filter { it.role == CutRole.BUMPOUT }.map { c -> CaseBumpout(BumpoutKind.EDGE, a.frame.xMm(c.r.x0), a.frame.yMm(c.r.y0), a.frame.xMm(c.r.x1), a.frame.yMm(c.r.y1), typedProtrusionMm(c.protrusion) ?: Double.NaN, c.unitChecked) },
        )
    }
    LaunchedEffect(current) { onSketchChange(current) }
    run {
        run {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                            if (a == null) { note = badCorners; corners.clear() } else { note = null; analysed = a; bitmap = toBitmap(a.frame.gray, a.frame.width, a.frame.height); cuts.clear(); shape.clear(); shapeNote = null }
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
                    TextButton(onClick = { analysed = null; bitmap = null; corners.clear(); cuts.clear(); shape.clear(); shapeNote = null }) { Text(stringResource(R.string.sketch_redo_corners)) }
                    val f = a.frame
                    Text(
                        stringResource(if (a.radiusUnsure) R.string.sketch_radius_unsure else R.string.sketch_radius, fmt(a.radiusMm)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CutRole.values().forEach { r -> FilterChip(selected = role == r, onClick = { role = r; shape.clear(); shapeNote = null }, label = { Text(stringResource(r.label)) }) }
                    }
                    val tapping = role == CutRole.CAMERA && tapShape
                    if (role == CutRole.CAMERA) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = !tapShape, onClick = { tapShape = false; shape.clear(); shapeNote = null }, label = { Text(stringResource(R.string.sketch_shape_box)) })
                        FilterChip(selected = tapShape, onClick = { tapShape = true }, label = { Text(stringResource(R.string.sketch_shape_points)) })
                    }
                    fun mmOf(p: Offset) = OutlinePointMm(f.xMm(p.x.toDouble()), f.yMm(p.y.toDouble()))
                    val img = remember(bmp) { bmp.asImageBitmap() }
                    Canvas(
                        Modifier.fillMaxWidth().aspectRatio(f.width.toFloat() / f.height).onSizeChanged { box = it }
                            .pointerInput(f, role, tapping) {
                                if (tapping) detectTapGestures { p ->
                                    if (box.width > 0 && shape.size < CutoutPolygon.MAX_POINTS) {
                                        val k = f.width.toFloat() / box.width; val q = Offset(p.x * k, p.y * k)
                                        val before = shape.map(::mmOf)
                                        if (addShapePoint(before, mmOf(q)).size > before.size) { shape += q; shapeNote = null }
                                    }
                                } else detectDragGestures(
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
                        cuts.forEach { c -> val s = c.shape; if (s != null) {
                            val at = s.points.map { Offset((f.xPx(it.x) * k).toFloat(), (f.yPx(it.y) * k).toFloat()) }
                            at.forEachIndexed { i, o -> drawLine(Color(0xFFFF1744), o, at[(i + 1) % at.size], 3f) }
                        } else drawRect(Color(0xFFFF1744), Offset((c.r.x0 * k).toFloat(), (c.r.y0 * k).toFloat()), Size(((c.r.x1 - c.r.x0) * k).toFloat(), ((c.r.y1 - c.r.y0) * k).toFloat()), style = Stroke(3f)) }
                        shape.forEachIndexed { i, o ->
                            val at = Offset(o.x * k, o.y * k); val next = shape[(i + 1) % shape.size]
                            drawCircle(Color(0xFFFFD600), 10f, at, style = Stroke(3f))
                            // The line back to the first point is drawn thin: the shape closes by itself.
                            if (shape.size > 1) drawLine(Color(0xFFFFD600), at, Offset(next.x * k, next.y * k), if (i == shape.size - 1) 1f else 3f)
                        }
                        val p = dragFrom; val q = dragTo
                        if (p != null && q != null) drawRect(Color(0xFFFFD600), Offset(minOf(p.x, q.x), minOf(p.y, q.y)), Size(kotlin.math.abs(q.x - p.x), kotlin.math.abs(q.y - p.y)), style = Stroke(2f))
                    }
                    Text(stringResource(if (tapping) R.string.sketch_shape_hint else R.string.sketch_drag_hint), style = MaterialTheme.typography.bodySmall)
                    if (tapping && shape.isNotEmpty()) {
                        Text(stringResource(R.string.sketch_shape_count, shape.size), style = MaterialTheme.typography.bodyMedium)
                        shapeNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                        OutlinedButton(onClick = {
                            val r = finishShape(shape.map(::mmOf), lengthMm, widthMm, current?.cutouts.orEmpty())
                            shapeNote = r.message
                            if (r.cutout != null) {
                                cuts += Cut(CutRole.CAMERA, EdgeSnap.Rect(shape.minOf { it.x }.toDouble(), shape.minOf { it.y }.toDouble(), shape.maxOf { it.x }.toDouble(), shape.maxOf { it.y }.toDouble()), r.cutout)
                                shape.clear()
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sketch_shape_finish)) }
                        Row {
                            TextButton(onClick = { if (shape.isNotEmpty()) shape.removeAt(shape.size - 1); shapeNote = null }) { Text(stringResource(R.string.sketch_shape_undo)) }
                            TextButton(onClick = { shape.clear(); shapeNote = null }) { Text(stringResource(R.string.sketch_shape_clear)) }
                        }
                    }
                    cuts.forEachIndexed { i, c ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                (c.shape?.let { stringResource(R.string.sketch_shape_row, it.points.size) + " " } ?: "") + stringResource(R.string.sketch_cut_row, stringResource(c.role.label), fmt(f.xMm(c.r.x1) - f.xMm(c.r.x0)), fmt(f.yMm(c.r.y1) - f.yMm(c.r.y0)), fmt((f.xMm(c.r.x0) + f.xMm(c.r.x1)) / 2), fmt((f.yMm(c.r.y0) + f.yMm(c.r.y1)) / 2)),
                                style = MaterialTheme.typography.bodySmall, modifier = Modifier,
                            )
                            TextButton(onClick = { cuts.removeAt(i) }) { Text(stringResource(R.string.sketch_delete)) }
                        }
                        if (c.role == CutRole.BUMPOUT) {
                            // The number is what the user typed from a caliper depth reading; it is shown back as typed and never called measured.
                            val typedMm = typedProtrusionMm(c.protrusion)
                            val askUnit = typedMm != null && CaseSketch.protrusionStatus(typedMm) == ProtrusionStatus.NEEDS_UNIT_CHECK
                            OutlinedTextField(
                                value = c.protrusion, onValueChange = { c.protrusion = it.take(8); c.unitChecked = false }, singleLine = true,
                                label = { Text(stringResource(R.string.sketch_bumpout_protrusion)) },
                                supportingText = { Text(stringResource(when { typedMm == null -> R.string.sketch_bumpout_missing; askUnit && c.unitChecked -> R.string.sketch_bumpout_typed_checked; else -> R.string.sketch_bumpout_typed }, c.protrusion.trim())) },
                                isError = typedMm == null,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            // A number above the limit that needs a question is used only after this one-line check; the sketch cannot be saved before.
                            if (askUnit && !c.unitChecked) {
                                Text(stringResource(R.string.photo_cap_out_check, c.protrusion.trim(), limitText(CaseSketch.PROTRUSION_CHECK_ABOVE)), style = MaterialTheme.typography.bodyMedium)
                                OutlinedButton(onClick = { c.unitChecked = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.photo_cap_confirm)) }
                            }
                        }
                    }
                    if (cuts.any { it.role == CutRole.BUMPOUT }) Text(stringResource(R.string.sketch_bumpout_hint), style = MaterialTheme.typography.bodySmall)
                    // The same checks the export makes, against the sizes typed so far (a guess until measured): said now, in plain words, not only at export.
                    current?.problems(lengthMm, widthMm)?.filter { it.startsWith("bump-out") && "not a number" !in it && CaseSketch.UNIT_CHECK_PHRASE !in it }?.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    // Two openings that cannot both be made: one of them must be deleted here, because the sketch cannot be changed once the project exists.
                    remember(current, lengthMm, widthMm) { current?.let { cutoutMessages(it, lengthMm, widthMm) } }?.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    // A box that missed the edge by a few millimetres is used all the same; the user is told where the bulge goes. Not an error.
                    current?.notices(lengthMm, widthMm)?.forEach { Text(it.replaceFirstChar { c -> c.uppercase() } + ".", style = MaterialTheme.typography.bodySmall) }
                }
            val done = analysed
            if (done != null) TextButton(onClick = {
                val a = done; val f = a.frame
                val text = buildString {
                    append("phone ${fmt(lengthMm)} x ${fmt(widthMm)} mm (typed size, ASSUMED until measured), scale ${String.format(Locale.US, "%.3f", f.pxPerMm)} px/mm, skew ${fmt(f.skewPercent)} %\n")
                    append("corner radius ${fmt(a.radiusMm)} mm ESTIMATED${if (a.radiusUnsure) " (estimators disagree)" else ""}\n")
                    cuts.forEach { c -> append("${c.role}${if (c.role == CutRole.BUMPOUT) " (stands out ${c.protrusion.trim().ifEmpty { "?" }} mm, typed by the user, not measured)" else ""} x ${fmt(f.xMm(c.r.x0))}..${fmt(f.xMm(c.r.x1))} y ${fmt(f.yMm(c.r.y0))}..${fmt(f.yMm(c.r.y1))} mm (centre origin, picture axes)${c.shape?.let { s -> "; tapped points " + s.points.joinToString(" ") { "${fmt(it.x)},${fmt(it.y)}" } } ?: ""}\n") }
                }
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("sketch", text))
            }) { Text(stringResource(R.string.sketch_copy)) }
            }
        }
    }
}
