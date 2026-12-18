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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.geometry.Mesh
import io.github.bearyjd.metrologie.geometry.MeshProjection
import io.github.bearyjd.metrologie.geometry.OrbitCamera

private class Buffers { var verts = FloatArray(0); var colors = IntArray(0) }

/**
 * Rotatable preview of a triangle mesh (software projection on a Compose canvas, no GL, no network, no GMS). Drag to
 * turn; the chips jump to Iso / Front / Back / Side / Top. Shading is a shape cue only. [description] is the TalkBack text.
 */
@Composable
fun MeshPreview(mesh: Mesh, modifier: Modifier = Modifier, description: String = stringResource(R.string.mesh_preview_description)) {
    var camera by remember { mutableStateOf(OrbitCamera.ISO) }
    val projected = remember(mesh, camera) { MeshProjection.project(mesh, camera) }
    val buffers = remember { Buffers() } // plain holder, not state: written during draw
    val vertexPaint = remember { android.graphics.Paint().apply { isAntiAlias = false } }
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
            // One drawVertices call per frame with reusable primitive buffers (was: two Compose Path draws per triangle).
            val n = projected.count
            if (buffers.verts.size < 6 * n) buffers.verts = FloatArray(6 * n)
            if (buffers.colors.size < 3 * n) buffers.colors = IntArray(3 * n)
            val verts = buffers.verts; val colors = buffers.colors
            val nv = projected.toScreen(scale, cx, cy, verts)
            projected.shadeArgb((base.red * 255f + 0.5f).toInt(), (base.green * 255f + 0.5f).toInt(), (base.blue * 255f + 0.5f).toInt(), colors)
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawVertices(
                    android.graphics.Canvas.VertexMode.TRIANGLES, nv, verts, 0, null, 0, colors, 0, null, 0, 0, vertexPaint,
                )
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
