package spike.arscale

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.sqrt

/**
 * THROWAWAY SPIKE. Lay the phone flat on a table with texture around it, move the camera slowly until a plane is
 * found, then tap its four corners in order (around the outline). Logs, per tap: plane-hit point, hit distance, depth
 * image value at the tap. Reports four edge lengths. The truth is the caliper: this only collects numbers; it makes
 * no accuracy claim. Everything is logged under tag ARSCALE.
 */
class MainActivity : Activity(), GLSurfaceView.Renderer {
    private lateinit var surface: GLSurfaceView
    private lateinit var status: TextView
    private var session: Session? = null
    private var installRequested = false
    private var texId = 0
    private var program = 0
    private var posLoc = 0
    private var uvLoc = 0
    private val quad: FloatBuffer = floatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private val uv: FloatBuffer = floatBuffer(FloatArray(8))
    private var viewW = 1
    private var viewH = 1
    @Volatile private var pendingTap: Pair<Float, Float>? = null
    private val corners = ArrayList<FloatArray>()
    private var lastInfo = ""
    private var lastTracking: TrackingState? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        surface = GLSurfaceView(this).apply { preserveEGLContextOnPause = true; setEGLContextClientVersion(2); setRenderer(this@MainActivity); renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY }
        status = TextView(this).apply { setTextColor(0xFFFFFFFF.toInt()); setBackgroundColor(0xAA000000.toInt()); textSize = 16f; setPadding(24, 24, 24, 24) }
        val reset = Button(this).apply { text = "Reset taps"; setOnClickListener { corners.clear(); say("Taps cleared. Tap corner 1.") } }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(status); addView(reset) }
        val root = FrameLayout(this)
        root.addView(surface, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        root.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        root.setOnApplyWindowInsetsListener { v, i -> val b = i.getInsets(android.view.WindowInsets.Type.systemBars()); v.setPadding(b.left, b.top, b.right, b.bottom); i }
        setContentView(root)
        say("Starting ARCore…")
        surface.setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_UP) pendingTap = e.x to e.y; true }
    }

    private var lastSay = ""
    private fun say(s: String) {
        if (s == lastSay) return
        lastSay = s
        Log.i(TAG, "status: " + s.replace("\n", " | "))
        runOnUiThread { status.text = s }
    }

    override fun onResume() {
        super.onResume()
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.CAMERA), 1); return }
        if (session == null) {
            try {
                val avail = ArCoreApk.getInstance().checkAvailability(this)
                Log.i(TAG, "ARCore availability: $avail")
                when (ArCoreApk.getInstance().requestInstall(this, !installRequested)) {
                    ArCoreApk.InstallStatus.INSTALL_REQUESTED -> { installRequested = true; return }
                    ArCoreApk.InstallStatus.INSTALLED -> {}
                }
                val s = Session(this)
                val cfg = Config(s).apply {
                    planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                    updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    focusMode = Config.FocusMode.AUTO
                    depthMode = if (s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) Config.DepthMode.AUTOMATIC else Config.DepthMode.DISABLED
                }
                s.configure(cfg)
                Log.i(TAG, "depth mode=${cfg.depthMode} device=${android.os.Build.MODEL}")
                session = s
            } catch (e: Exception) {
                Log.e(TAG, "ARCore start failed: ${e.javaClass.simpleName}")
                say("ARCore could not start: ${e.javaClass.simpleName}"); return
            }
        }
        try { session?.resume() } catch (e: Exception) { say("resume failed: ${e.javaClass.simpleName}"); return }
        surface.onResume()
        say("Move the phone slowly over the table until a plane is found.")
    }

    override fun onPause() { super.onPause(); surface.onPause(); session?.pause() }
    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) { if (r.firstOrNull() == PackageManager.PERMISSION_GRANTED) onResume() else say("Camera permission is needed.") }

    // ---- GL
    override fun onSurfaceCreated(gl: GL10?, c: EGLConfig?) {
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0); texId = t[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        val vs = "attribute vec4 p; attribute vec2 t; varying vec2 v; void main(){gl_Position=p; v=t;}"
        val fs = "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 v; uniform samplerExternalOES s; void main(){gl_FragColor=texture2D(s,v);}"
        program = GLES20.glCreateProgram().also { p ->
            GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs)); GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs)); GLES20.glLinkProgram(p)
        }
        posLoc = GLES20.glGetAttribLocation(program, "p"); uvLoc = GLES20.glGetAttribLocation(program, "t")
        session?.setCameraTextureName(texId)
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        viewW = w; viewH = h
        GLES20.glViewport(0, 0, w, h)
        @Suppress("DEPRECATION") session?.setDisplayGeometry(windowManager.defaultDisplay.rotation, w, h)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val s = session ?: return
        s.setCameraTextureName(texId)
        val frame = try { s.update() } catch (e: Exception) { Log.w(TAG, "update failed: ${e.javaClass.simpleName}"); return }
        if (frame.hasDisplayGeometryChanged()) { quad.position(0); uv.position(0); frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, quad, Coordinates2d.TEXTURE_NORMALIZED, uv) }
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(false)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        quad.position(0); uv.position(0)
        GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 0, quad); GLES20.glEnableVertexAttribArray(posLoc)
        GLES20.glVertexAttribPointer(uvLoc, 2, GLES20.GL_FLOAT, false, 0, uv); GLES20.glEnableVertexAttribArray(uvLoc)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        val planes = s.getAllTrackables(Plane::class.java).count { it.trackingState == TrackingState.TRACKING && it.subsumedBy == null }
        val tr = frame.camera.trackingState
        if (tr != lastTracking) { lastTracking = tr; Log.i(TAG, "tracking=$tr planes=$planes") }
        if (frame.camera.trackingState != TrackingState.TRACKING) { say("Not tracking (${frame.camera.trackingFailureReason}). Move slowly."); return }
        val tap = pendingTap
        if (tap != null) { pendingTap = null; handleTap(frame, tap.first, tap.second) }
        else if (corners.isEmpty()) say("Tracking. Planes: $planes. Tap the first corner of the phone.")
    }

    private fun handleTap(frame: Frame, x: Float, y: Float) {
        val hits = frame.hitTest(x, y)
        Log.i(TAG, "hitTest results: " + hits.joinToString { it.trackable.javaClass.simpleName + "@%.3fm".format(it.distance) })
        val planeHit = hits.firstOrNull { val t = it.trackable; t is Plane && t.isPoseInPolygon(it.hitPose) && t.type == Plane.Type.HORIZONTAL_UPWARD_FACING }
        // Fallback so a run is not wasted when no plane forms: a depth-image point (labelled in the log; compare plane vs depth hits later).
        val hit = planeHit ?: hits.firstOrNull { it.trackable is com.google.ar.core.DepthPoint }
        if (hit == null) { say("Nothing to hit under that tap (no plane, no depth point). Light the table better and keep moving."); return }
        val kind = if (hit === planeHit) "plane" else "depthpoint"
        val p = hit.hitPose.translation
        val depthMm = depthAt(frame, x, y)
        corners += floatArrayOf(p[0], p[1], p[2])
        val line = "tap ${corners.size} [$kind]: world(m)=${p.joinToString(",") { "%.4f".format(it) }} hitDistance(m)=%.4f depthImageMm=$depthMm".format(hit.distance)
        Log.i(TAG, line)
        if (corners.size < 4) { lastInfo += line + "\n"; say("Corner ${corners.size} recorded. Tap corner ${corners.size + 1}.\n$lastInfo"); return }
        val e = (0..3).map { i -> dist(corners[i], corners[(i + 1) % 4]) * 1000.0 }
        val out = "edges mm (1-2, 2-3, 3-4, 4-1): " + e.joinToString(", ") { "%.1f".format(it) }
        Log.i(TAG, out)
        say(out + "\nCompare with the caliper. Reset to repeat.\n" + lastInfo)
        corners.clear(); lastInfo = ""
    }

    private fun dist(a: FloatArray, b: FloatArray): Double { val dx = a[0] - b[0]; val dy = a[1] - b[1]; val dz = a[2] - b[2]; return sqrt((dx * dx + dy * dy + dz * dz).toDouble()) }

    /** Depth value (mm) at the tap from the 16-bit depth image, or -1. */
    private fun depthAt(frame: Frame, x: Float, y: Float): Int = try {
        frame.acquireDepthImage16Bits().use { img ->
            val src = floatBuffer(floatArrayOf(x, y)); val dst = floatBuffer(FloatArray(2))
            frame.transformCoordinates2d(Coordinates2d.VIEW, src, Coordinates2d.IMAGE_NORMALIZED, dst)
            val px = (dst.get(0) * img.width).toInt().coerceIn(0, img.width - 1); val py = (dst.get(1) * img.height).toInt().coerceIn(0, img.height - 1)
            val buf = img.planes[0].buffer.order(ByteOrder.nativeOrder())
            buf.getShort(py * img.planes[0].rowStride + px * 2).toInt() and 0xFFFF
        }
    } catch (e: Exception) { -1 }

    private fun shader(type: Int, src: String): Int = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it) }
    private fun floatBuffer(a: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }
    companion object { const val TAG = "ARSCALE" }
}
