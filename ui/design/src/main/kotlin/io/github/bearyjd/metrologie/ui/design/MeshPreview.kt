package io.github.bearyjd.metrologie.ui.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.geometry.Mesh
import io.github.bearyjd.metrologie.geometry.MeshProjection
import io.github.bearyjd.metrologie.geometry.OrbitCamera

/**
 * Rotatable preview of a triangle mesh (software projection on a Compose canvas, no GL, no network, no GMS). Drag to
 * turn; the chips jump to Iso / Front / Back / Side / Top. Shading is a shape cue only. [description] is the TalkBack text.
 */
@Composable
fun MeshPreview(mesh: Mesh, modifier: Modifier = Modifier, description: String = stringResource(R.string.mesh_preview_description)) {
    var camera by remember { mutableStateOf(OrbitCamera.ISO) }
    val projected = remember(mesh, camera) { MeshProjection.project(mesh, camera) }
    val base = MaterialTheme.colorScheme.primary
    val edge = MaterialTheme.colorScheme.outline
    val bg = MaterialTheme.colorScheme.surfaceVariant
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            Modifier.fillMaxWidth().aspectRatio(1.4f).heightIn(min = 200.dp)
                .semantics { contentDescription = description }
                .pointerInput(Unit) { detectDragGestures { change, drag -> change.consume(); camera = camera.dragged(drag.x.toDouble(), drag.y.toDouble()) } },
        ) {
            drawRect(bg)
            val scale = (minOf(size.width, size.height) / 2 * 0.92f) / projected.fitRadiusMm.toFloat()
            val cx = size.width / 2; val cy = size.height / 2
            val path = Path()
            for (t in 0 until projected.count) {
                path.reset()
                for (k in 0 until 3) {
                    val x = cx + projected.xy[6 * t + 2 * k].toFloat() * scale
                    val y = cy - projected.xy[6 * t + 2 * k + 1].toFloat() * scale
                    if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                val l = projected.light[t].toFloat()
                val c = Color(base.red * l, base.green * l, base.blue * l)
                drawPath(path, c, style = Fill)
                drawPath(path, c, style = Stroke(width = 0.6f)) // closes hairline gaps between neighbours
            }
            drawRect(edge, style = Stroke(width = 1f))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                R.string.mesh_view_iso to OrbitCamera.ISO, R.string.mesh_view_front to OrbitCamera.FRONT, R.string.mesh_view_back to OrbitCamera.BACK,
                R.string.mesh_view_side to OrbitCamera.SIDE, R.string.mesh_view_top to OrbitCamera.TOP,
            ).forEach { (label, cam) ->
                FilterChip(selected = camera == cam, onClick = { camera = cam }, label = { Text(stringResource(label)) }, modifier = Modifier.padding(vertical = 4.dp))
            }
        }
        Text(stringResource(R.string.mesh_preview_hint), style = MaterialTheme.typography.bodySmall)
    }
}
