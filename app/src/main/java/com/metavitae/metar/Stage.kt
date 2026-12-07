package com.metavitae.metar

import android.graphics.Bitmap
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.SystemClock
import com.google.ar.core.Anchor
import com.google.ar.core.AugmentedImage
import com.google.ar.core.AugmentedImageDatabase
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.LightEstimate
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.ImageInsufficientQualityException
import com.google.ar.core.exceptions.NotYetAvailableException
import com.metavitae.metar.engine.Blueprint
import com.metavitae.metar.engine.Fix
import com.metavitae.metar.engine.KitRun
import com.metavitae.metar.engine.Mat4
import com.metavitae.metar.engine.Placement
import com.metavitae.metar.engine.Shapes
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentLinkedQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.sin

/**
 * The real table, the model and the hands.
 * 1. PHOTO: the player photographs a patterned spot; it becomes a Google AR "augmented image" added at run time.
 * 2. SEEK: Google AR looks for that picture; when found, ONE anchor holds the whole kit (fallback: tap a table plane).
 * 3. SIZE: pinch sets the model's size. 4. BUILD: step by step. 5. DONE: the on/off switch runs its motion.
 * The camera picture is copied each frame into a still picture, so Freeze simply stops copying (and holds the view),
 * and a lost table keeps the model where it was on screen while the live picture helps the player find the spot.
 * Camera code pattern from AR Build's Stage (copied, not shared).
 */
class Stage(private val a: KitActivity, private val bp: Blueprint) : GLSurfaceView.Renderer {
    companion object {
        const val DOWN = 0; const val MOVE = 1; const val UP = 2; const val CANCEL = 3
        const val SIZE_MIN = 0.4f; const val SIZE_MAX = 3f; const val ZOOM_MAX = 4f
        const val HOLD_S = 0.9f           // press and hold this long to tighten a screw / fold a tab
        const val SEEK_PATIENCE_MS = 15_000L

        const val MESH_VS = """
            attribute vec3 p; attribute vec3 n;
            uniform mat4 uMVP; uniform mat4 uM;
            varying vec3 vN; varying vec3 vW; varying vec3 vL; varying vec3 vLN;
            void main(){ vN = mat3(uM) * n; vW = (uM * vec4(p, 1.0)).xyz; vL = p; vLN = n; gl_Position = uMVP * vec4(p, 1.0); }
        """
        /*
         * Fine metal. The room light comes from Google AR (main light direction + colour, ambient); around it a soft
         * studio (warm overhead softbox, dark floor, one side window) that the metal reflects.
         * uMode 0 metal / 1 enamel / 2 crystal. uBrush 0 mirror / 1 straight brushing along uBDir / 2 circular about uAxisW.
         * uPattern on the faces looking along the part's axis: 1 sunburst, 2 perlage, 3 Geneva stripes, 4 enamel spots.
         * Polished surfaces get a clear-coat glint so highlights sparkle when the player zooms in.
         */
        const val MESH_FS = """
            precision highp float;
            varying vec3 vN; varying vec3 vW; varying vec3 vL; varying vec3 vLN;
            uniform vec3 uCol; uniform float uA; uniform vec3 uEye; uniform float uGloss;
            uniform vec3 uLdir; uniform vec3 uLcol; uniform vec3 uAmb;
            uniform int uMode; uniform int uBrush; uniform vec3 uBDir; uniform vec3 uAxisW; uniform vec3 uAxisL; uniform vec3 uO;
            uniform int uPattern; uniform vec3 uSecond; uniform float uMm; uniform float uGlow;
            vec3 studio(vec3 R){
                vec3 e = mix(vec3(0.10, 0.09, 0.085), vec3(0.98, 0.95, 0.90), smoothstep(-0.3, 0.8, R.y));
                e *= 1.0 - 0.6 * exp(-pow((R.y - 0.08) / 0.14, 2.0));
                e += vec3(1.25, 1.18, 1.05) * smoothstep(0.86, 0.97, dot(R, normalize(vec3(0.15, 1.0, 0.25))));
                e += vec3(0.65, 0.70, 0.80) * smoothstep(0.80, 0.95, dot(R, normalize(vec3(-0.75, 0.35, 0.55))));
                e += vec3(0.08) * smoothstep(0.0, 0.2, R.y) * (0.5 + 0.5 * sin(R.x * 9.0));
                return e * (0.55 + 0.45 * uAmb);
            }
            float h21(vec2 c){ return fract(sin(dot(c, vec2(12.9898, 78.233))) * 43758.5453); }
            void main(){
                vec3 N = normalize(vN);
                vec3 V = normalize(uEye - vW);
                if (dot(N, V) < 0.0) N = -N;
                vec3 L = normalize(uLdir);
                vec3 H = normalize(L + V);
                float dif = max(dot(N, L), 0.0);
                float nh = max(dot(N, H), 0.0);
                float nv = max(dot(N, V), 0.0);
                // the part's own frame for patterns: faces that look along its axis
                vec3 a = normalize(uAxisL);
                vec3 t1 = normalize(abs(a.y) < 0.9 ? cross(a, vec3(0.0, 1.0, 0.0)) : cross(a, vec3(1.0, 0.0, 0.0)));
                vec3 t2 = cross(a, t1);
                vec2 q = vec2(dot(vL, t1), dot(vL, t2));
                bool face = abs(dot(normalize(vLN), a)) > 0.9;
                vec3 col = uCol;
                float grain = 0.0;
                if (uPattern == 1 && face) grain = sin(atan(q.y, q.x) * 160.0);
                else if (uPattern == 2 && face) { vec2 cell = fract(q / 2.6) - 0.5; grain = sin(length(cell) * 2.6 * 14.0); }
                else if (uPattern == 3 && face) { float s = fract(q.x / 4.0); grain = 2.0 * pow(sin(s * 3.14159), 2.0) - 1.0; }
                else if (uPattern == 4) {
                    vec2 c = floor(q / 13.0); vec2 j = vec2(h21(c), h21(c + 7.1)) * 0.5 + 0.25;
                    if (h21(c + 3.3) > 0.45 && length(fract(q / 13.0) - j) * 13.0 < 3.3) col = uSecond;
                }
                vec3 R = reflect(-V, N);
                vec3 c;
                if (uMode == 0) {
                    float g = clamp(uGloss / 110.0, 0.0, 1.0);
                    float spec;
                    bool brushed = uBrush != 0 && (face || uBrush == 1);
                    if (brushed) {
                        vec3 T = uBrush == 1 ? normalize(uBDir) : normalize(cross(normalize(uAxisW), vW - uO) + vec3(1e-5));
                        T = normalize(T - N * dot(N, T));
                        float th = dot(T, H);
                        spec = pow(sqrt(max(1.0 - th * th, 0.0)), 70.0);
                        // fine brushing lines across the stroke
                        float line = h21(vec2(floor(dot(vW, cross(N, T)) / (0.08 * uMm)), 1.0));
                        col *= 0.93 + 0.12 * line;
                        R = normalize(mix(R, T * dot(R, T), 0.25));
                    } else spec = pow(nh, uGloss * 2.0);
                    vec3 env = studio(R);
                    c = col * env * (0.50 + 0.45 * g) + col * uAmb * 0.10 + col * uLcol * dif * 0.18;
                    c += mix(col, vec3(1.0), 0.35) * uLcol * spec * (brushed ? 0.55 : 1.2);
                    if (!brushed) c += vec3(1.0) * uLcol * pow(nh, 900.0) * 1.6 * g;          // clear-coat glint
                    c += env * pow(1.0 - nv, 4.0) * 0.18;
                    c *= 1.0 + 0.07 * grain;
                } else if (uMode == 1) {
                    float fr = 0.04 + 0.96 * pow(1.0 - nv, 5.0);
                    c = col * (uAmb * 0.35 + uLcol * dif * 0.75);
                    c += studio(R) * fr * 0.9 + vec3(1.0) * uLcol * pow(nh, 400.0) * 1.2;
                } else {
                    float fr = 0.06 + 0.94 * pow(1.0 - nv, 4.0);
                    c = studio(R) * (0.35 + fr) + vec3(1.0) * uLcol * pow(nh, 600.0) * 1.5;
                }
                float alpha = uMode == 2 ? clamp(uA + 0.45 * pow(1.0 - nv, 2.0), 0.0, 0.9) : uA;
                c += vec3(1.0, 0.78, 0.35) * uGlow * 0.45;
                gl_FragColor = vec4(c, alpha);
            }
        """
        const val SHADOW_VS = "attribute vec2 p; uniform mat4 uMVP; varying vec2 v; void main(){ v = p; gl_Position = uMVP * vec4(p.x, 0.0, p.y, 1.0); }"
        // soft contact shadow, or (uRing = 1) a hairline brass ring on the table marking where the model stands
        const val SHADOW_FS = "precision mediump float; varying vec2 v; uniform float uA; uniform float uRing; uniform vec3 uC; void main(){ float d = length(v); float a = uRing > 0.5 ? (1.0 - smoothstep(0.0, 0.018, abs(d - 0.96))) : (1.0 - smoothstep(0.35, 1.0, d)); gl_FragColor = vec4(uC, uA * a); }"
        const val CAM_VS = "attribute vec2 p; attribute vec2 t; varying vec2 v; void main(){ v = t; gl_Position = vec4(p, 0.0, 1.0); }"
        const val CAM_FS = "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 v; uniform samplerExternalOES s; void main(){ gl_FragColor = vec4(texture2D(s, v).rgb, 1.0); }"
        const val STILL_FS = "precision mediump float; varying vec2 v; uniform sampler2D s; uniform float uDim; void main(){ gl_FragColor = vec4(texture2D(s, v).rgb * uDim, 1.0); }"
    }

    private enum class Phase { PHOTO, SEEK, PLANE, SIZE, BUILD, DONE }
    private var phase = Phase.PHOTO
    private val run = KitRun(bp).also { r -> a.savedRun()?.let { r.load(it) } }

    private val touches = ConcurrentLinkedQueue<FloatArray>()
    private val cmds = ConcurrentLinkedQueue<() -> Unit>()
    fun touch(kind: Int, x: Float, y: Float) { touches.add(floatArrayOf(kind.toFloat(), x, y)) }
    private fun post(c: () -> Unit) { cmds.add(c) }

    // ---------------------------------------------------------------- AR session
    private var session: Session? = null
    private var config: Config? = null
    @Volatile private var geoSet = false
    fun resumeAr(): Boolean {
        if (session == null) {
            try {
                session = Session(a).also { s ->
                    config = Config(s).apply {
                        focusMode = Config.FocusMode.AUTO
                        planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                        updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                        lightEstimationMode = Config.LightEstimationMode.ENVIRONMENTAL_HDR
                    }
                    s.configure(config)
                }
            } catch (e: Exception) { a.diary("Google AR failed to start: ${e.javaClass.simpleName} ${e.message}"); return false }
            geoSet = false
            enter(Phase.PHOTO)
        }
        return try { session?.resume(); true } catch (e: Exception) { a.diary("Google AR failed to resume: ${e.javaClass.simpleName}"); false }
    }
    fun pauseAr() { runCatching { session?.pause() } }
    fun closeAr() { runCatching { session?.close() }; session = null }

    // ---------------------------------------------------------------- what the buttons do (UI thread -> GL thread)
    @Volatile private var photoWanted = 0
    fun takePhoto() = post { photoWanted = 30 }
    fun toggleFreeze() = post {
        frozen = !frozen
        if (frozen) { System.arraycopy(viewDraw, 0, viewFrozen, 0, 16); System.arraycopy(projDraw, 0, projFrozen, 0, 16) }
        a.diary(if (frozen) "view frozen (picture held, phone can rest)" else "view live again")
        if (!frozen && lostShown) a.message(Words.lost, photoThumb)
        controls()
    }
    fun toggleSwitch() = post {
        motionOn = !motionOn; a.buzz(18); a.diary("switch " + if (motionOn) "on" else "off"); controls()
    }
    fun scaleBy(f: Float) = post {
        cancelHands()
        when (phase) {
            Phase.SIZE -> size = (size * f).coerceIn(SIZE_MIN, SIZE_MAX)
            Phase.BUILD, Phase.DONE -> zoom = (zoom * f).coerceIn(1f, ZOOM_MAX)
            else -> {}
        }
    }
    fun scaleEnded() = post {
        if (phase == Phase.SIZE) a.diary("size set ×%.2f (model %.0f mm tall)".format(size, bp.height * size))
        else a.diary("zoom ×%.1f".format(zoom))
    }

    private fun enter(p: Phase) {
        phase = p
        a.diary("phase: $p" + if (p == Phase.BUILD) " (step ${run.stepIndex + 1} of ${bp.steps.size})" else "")
        when (p) {
            Phase.PHOTO -> { tableSeen = false; a.message(Words.findTable); a.showManual(null) }
            Phase.SEEK -> a.message(Words.seeking)
            Phase.PLANE -> a.message(Words.plane)
            Phase.SIZE -> phaseCard()
            Phase.BUILD -> { phaseCard(); layoutTable(); a.showManual(ManualArt.page(bp, run.stepIndex, Words.lang)) }
            Phase.DONE -> { phaseCard(); a.showManual(null); doneAt = SystemClock.uptimeMillis() }
        }
        controls()
    }
    /** the card each model phase normally shows (after the lost-table card goes away) */
    fun reshowCard() = phaseCard()
    private fun phaseCard() {
        when (phase) {
            Phase.SIZE -> a.message(Words.size, null, Words.startBuilding to { post { if (phase == Phase.SIZE) enter(if (run.done) Phase.DONE else Phase.BUILD) } })
            Phase.DONE -> a.message(Words.finishedKit(bp.name.of(Words.lang), bp.pieces.size, bp.joints().size, bp.steps.sumOf { st -> st.fixes.count { it is Fix.Screw } }))
            else -> a.message(null)
        }
    }
    private fun controls() = a.controls(
        shutterOn = phase == Phase.PHOTO && tableSeen,
        freezeOn = phase == Phase.SIZE || phase == Phase.BUILD || phase == Phase.DONE,
        frozen = frozen,
        switchOn = if (phase == Phase.DONE) motionOn else null)

    // ---------------------------------------------------------------- picture and view
    private var w = 1; private var h = 1
    private var camProg = 0; private var stillProg = 0; private var meshProg = 0; private var shadowProg = 0
    private var camTex = 0; private var stillTex = 0; private var stillFbo = 0
    private val ndc = buf(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private val uvCam = buf(FloatArray(8)); private val uvStill = buf(FloatArray(8))
    private var frozen = false
    private var zoom = 1f
    // the room's light, from Google AR (smoothed); defaults = soft overhead studio light
    private val lDir = floatArrayOf(0.3f, 1f, 0.4f); private val lCol = floatArrayOf(1f, 0.97f, 0.92f); private val amb = floatArrayOf(0.8f, 0.8f, 0.8f)
    private var lightLogged = false
    private val viewLive = FloatArray(16); private val projLive = FloatArray(16)
    private val viewDraw = FloatArray(16); private val projDraw = FloatArray(16)
    private val viewFrozen = FloatArray(16); private val projFrozen = FloatArray(16)
    private var haveView = false
    private val vp = FloatArray(16); private val mvp = FloatArray(16); private val modelM = FloatArray(16); private val tmp = FloatArray(16)
    private val eye = FloatArray(3)

    // ---------------------------------------------------------------- the table and the kit
    private var anchor: Anchor? = null
    private val tableM = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private var faceX = 0f; private var faceZ = 1f
    private var size = 1f
    private var lostSince = 0L; private var lostShown = false
    private var photo: Bitmap? = null; private var photoThumb: Bitmap? = null
    private var seekSince = 0L; private var seekGaveUp = false

    private val meshes = HashMap<String, FloatBuffer>()        // shape key -> triangles
    private val centroids = HashMap<String, FloatArray>()      // shape key -> mesh centre
    private val fastMeshes = HashMap<String, Pair<FloatBuffer, FloatBuffer?>>()   // catalogue item -> metal, slot floor
    private var footR = 60f                                    // how far the built model reaches from its centre (mm)

    /** a part lying on the table, in the hand, or gliding */
    private inner class Item(var part: String, val restPos: FloatArray, val restQ: FloatArray) {
        val pos = restPos.copyOf(); val q = restQ.copyOf()
        var state = 0      // 0 rest, 1 held, 2 gliding in, 3 gliding back
        var t = 0f; var fromPos = pos.copyOf(); var fromQ = q.copyOf(); var toPos = pos.copyOf(); var toQ = q.copyOf(); var spot: String? = null
        val shapeKey get() = bp.byId.getValue(part).shape.key
        fun matrix(): FloatArray = Mat4.mul(Mat4.translate(pos[0], pos[1], pos[2]), qMat(q))
        fun centre(): FloatArray { val c = centroids.getValue(shapeKey); return Mat4.point(matrix(), c[0], c[1], c[2]) }
    }
    private val items = ArrayList<Item>()
    private var held: Item? = null
    private var heldPlaneY = 0f
    private var holdFix = -1; private var holdX = 0f; private var holdY = 0f
    private val fixProgress = HashMap<Int, Float>()
    private var stepDoneAt = 0L
    private var motionOn = false; private var motionT = 0f
    private var lastMs = 0L

    // ---------------------------------------------------------------- GL setup
    override fun onSurfaceCreated(g: GL10?, c: EGLConfig?) {
        GLES20.glClearColor(0.08f, 0.07f, 0.06f, 1f)
        camProg = program(CAM_VS, CAM_FS); stillProg = program(CAM_VS, STILL_FS)
        meshProg = program(MESH_VS, MESH_FS); shadowProg = program(SHADOW_VS, SHADOW_FS)
        locs.clear()
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0); camTex = t[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, camTex)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        if (meshes.isEmpty()) buildMeshes()
        stillTex = 0; stillFbo = 0
    }
    override fun onSurfaceChanged(g: GL10?, width: Int, height: Int) {
        w = width; h = height; GLES20.glViewport(0, 0, w, h); geoSet = false
        if (stillTex != 0) { GLES20.glDeleteTextures(1, intArrayOf(stillTex), 0); GLES20.glDeleteFramebuffers(1, intArrayOf(stillFbo), 0) }
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0); stillTex = t[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stillTex)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val f = IntArray(1); GLES20.glGenFramebuffers(1, f, 0); stillFbo = f[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, stillFbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, stillTex, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    private fun buildMeshes() {
        for (p in bp.pieces) if (p.shape.key !in meshes) {
            val m = Shapes.build(p.shape, p.thickness)
            meshes[p.shape.key] = buf(m)
            var sx = 0f; var sy = 0f; var sz = 0f; var n = 0
            var i = 0; while (i < m.size) { sx += m[i]; sy += m[i + 1]; sz += m[i + 2]; n++; i += 6 }
            centroids[p.shape.key] = floatArrayOf(sx / n, sy / n, sz / n)
        }
        for ((id, item) in bp.hardware.items) {
            if (item.type == "pin") fastMeshes[id] = buf(Shapes.pin(item.diameter, item.length)) to null
            else if (item.type == "screw") { val (body, slot) = Shapes.screw(item.headD, item.headK, item.slotN, item.slotT, item.thread.removePrefix("M").toFloatOrNull() ?: 2f, item.length); fastMeshes[id] = buf(body) to buf(slot) }
        }
        var r = 30f
        for (p in bp.pieces) {
            val m = Shapes.build(p.shape, p.thickness); val pm = Mat4.placed(bp.placementOf.getValue(p.id), bp.tabs[p.id], 1f)
            var i = 0; while (i < m.size) { val v = Mat4.point(pm, m[i], m[i + 1], m[i + 2]); r = max(r, hypot(v[0], v[2])); i += 6 }
        }
        footR = r
    }

    // ---------------------------------------------------------------- one frame
    override fun onDrawFrame(g: GL10?) {
        val now = SystemClock.uptimeMillis()
        val dt = if (lastMs == 0L) 0f else ((now - lastMs) / 1000f).coerceIn(0f, 0.05f)
        lastMs = now
        while (true) { val c = cmds.poll() ?: break; c() }
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val s = session ?: return
        val f: Frame
        try {
            if (!geoSet) { @Suppress("DEPRECATION") s.setDisplayGeometry(a.windowManager.defaultDisplay.rotation, w, h); geoSet = true }
            s.setCameraTextureName(camTex)
            f = s.update()
        } catch (e: Exception) { a.diary("frame error: ${e.javaClass.simpleName}"); return }
        if (f.hasDisplayGeometryChanged()) {
            ndc.position(0); uvCam.position(0)
            f.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, ndc, Coordinates2d.TEXTURE_NORMALIZED, uvCam)
        }
        val cam = f.camera
        val tracking = cam.trackingState == TrackingState.TRACKING
        if (tracking) { cam.getViewMatrix(viewLive, 0); cam.getProjectionMatrix(projLive, 0, 0.01f, 30f) }
        f.lightEstimate?.let { le -> if (le.state == LightEstimate.State.VALID) runCatching {
            val d = le.environmentalHdrMainLightDirection; val c = le.environmentalHdrMainLightIntensity; val sh = le.environmentalHdrAmbientSphericalHarmonics
            // lights in a room shine from above: if the estimate points down, it is the direction the light travels
            val sgn = if (d[1] < -0.2f) -1f else 1f
            val k = 0.05f
            for (i in 0..2) {
                lDir[i] += (sgn * d[i] - lDir[i]) * k
                lCol[i] += ((c[i] * 1.6f).coerceIn(0.35f, 2.2f) - lCol[i]) * k
                amb[i] += ((sh[i] * 0.282f * 3.2f).coerceIn(0.25f, 1.6f) - amb[i]) * k
            }
            if (!lightLogged) { lightLogged = true; a.diary("room light from Google AR: direction %.2f,%.2f,%.2f · light %.2f · ambient %.2f".format(d[0], d[1], d[2], c[1], sh[1] * 0.282f)) }
        } }

        // the picture: copied into the still unless frozen; dimmed a little while the table is lost
        if (!frozen && f.timestamp != 0L) copyCamera()
        drawStill(if (lostShown && !frozen) 0.7f else 1f)

        try {
            when (phase) {
                Phase.PHOTO -> photoFrame(f)
                Phase.SEEK -> seekFrame(f, cam, now)
                Phase.PLANE -> planeFrame(f, cam, tracking)
                Phase.SIZE, Phase.BUILD, Phase.DONE -> modelFrame(cam, tracking, now, dt)
            }
        } catch (e: Exception) { a.diary("frame error in $phase: ${e.javaClass.simpleName} ${e.message}") }
    }

    // ---------------------------------------------------------------- 1. the photo of the player's own spot
    private var tableSeen = false
    private fun photoFrame(f: Frame) {
        drainTaps()
        // the photo is allowed only once Google AR sees the table under the middle of the screen, so its size can be measured
        val seen = f.camera.trackingState == TrackingState.TRACKING && f.hitTest(w / 2f, h / 2f).isNotEmpty()
        if (seen != tableSeen) {
            tableSeen = seen; a.diary(if (seen) "table seen under the middle of the screen: photo allowed" else "table not seen yet")
            a.message(if (seen) Words.photo else Words.findTable); controls()
        }
        if (photoWanted <= 0) return
        val img = try { f.acquireCameraImage() } catch (e: NotYetAvailableException) { photoWanted--; if (photoWanted == 0) failPhoto("camera picture not ready"); return }
        photoWanted = 0
        val iw = img.width; val ih = img.height
        val side = (min(iw, ih) * 0.72f).toInt(); val x0 = (iw - side) / 2; val y0 = (ih - side) / 2
        val bmp: Bitmap = try {
            val plane = img.planes[0]; val yb = plane.buffer; val rs = plane.rowStride; val ps = plane.pixelStride
            val px = IntArray(side * side)
            for (y in 0 until side) for (x in 0 until side) {
                val v = yb.get((y0 + y) * rs + (x0 + x) * ps).toInt() and 0xff
                px[y * side + x] = (0xff shl 24) or (v shl 16) or (v shl 8) or v
            }
            Bitmap.createBitmap(px, side, side, Bitmap.Config.ARGB_8888)
        } finally { img.close() }
        // how wide the photographed square is on the real table: Google AR hits at its left and right edges
        val ip = floatArrayOf(x0.toFloat(), ih / 2f, (x0 + side).toFloat(), ih / 2f); val vp2 = FloatArray(4)
        f.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS, ip, Coordinates2d.VIEW, vp2)
        val h1 = f.hitTest(vp2[0], vp2[1]).firstOrNull(); val h2 = f.hitTest(vp2[2], vp2[3]).firstOrNull()
        var widthM = 0f; var how = "edges"
        if (h1 != null && h2 != null) {
            val p = h1.hitPose; val q = h2.hitPose
            widthM = sqrt((p.tx() - q.tx()).let { it * it } + (p.ty() - q.ty()).let { it * it } + (p.tz() - q.tz()).let { it * it })
        }
        if (widthM !in 0.04f..1.5f) {
            // fallback: distance to the middle of the spot × the photo's width in camera pixels ÷ the camera's focal length
            val c = f.hitTest(w / 2f, h / 2f).firstOrNull()
            if (c != null) { widthM = c.distance * side / f.camera.imageIntrinsics.focalLength[0]; how = "distance" }
        }
        val known = widthM in 0.04f..1.5f
        a.diary("photo taken: ${side}×${side} px from a ${iw}×${ih} camera picture; width on the table " + if (known) "%.2f m (measured by $how)".format(widthM) else "unknown (Google AR will learn it)")
        val s = session ?: return
        val db = AugmentedImageDatabase(s)
        try {
            if (known) db.addImage("spot", bmp, widthM) else db.addImage("spot", bmp)
        } catch (e: ImageInsufficientQualityException) {
            a.diary("photo refused by Google AR: too plain to track"); a.buzz(40)
            a.message(Words.tooPlain, null, Words.tryAgain to { post { enter(Phase.PHOTO) } }); controls(); return
        } catch (e: Exception) { failPhoto("${e.javaClass.simpleName} ${e.message}"); return }
        val c = config ?: return
        c.augmentedImageDatabase = db
        try { s.configure(c) } catch (e: Exception) {
            a.diary("reconfigure while running failed (${e.javaClass.simpleName}); pausing to add the photo")
            runCatching { s.pause(); s.configure(c); s.resume() }.onFailure { failPhoto("could not add the photo: ${it.javaClass.simpleName}"); return }
        }
        photo = bmp
        photoThumb = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, android.graphics.Matrix().apply { postRotate(90f) }, true)
        a.buzz(20)
        seekSince = SystemClock.uptimeMillis(); seekGaveUp = false
        imgGuesses.clear(); enter(Phase.SEEK)
    }
    private fun failPhoto(why: String) {
        a.diary("photo failed: $why")
        a.message(Words.tooPlain, null, Words.tryAgain to { post { enter(Phase.PHOTO) } })
        controls()
    }

    // ---------------------------------------------------------------- 2. finding the photo on the table
    private fun seekFrame(f: Frame, cam: com.google.ar.core.Camera, now: Long) {
        drainTaps()
        for (img in f.getUpdatedTrackables(AugmentedImage::class.java)) {
            if (img.trackingState == TrackingState.TRACKING && img.trackingMethod == AugmentedImage.TrackingMethod.FULL_TRACKING) {
                // Google AR's guess of where a small photo lies wobbles by centimetres; average ~half a second of guesses,
                // then pin the kit to the room itself (steady), not to the photo
                val p = img.centerPose; imgGuesses.add(floatArrayOf(p.tx(), p.ty(), p.tz()))
                if (imgGuesses.size < SEEN_FRAMES) continue
                val m = FloatArray(3); for (q in imgGuesses) for (i in 0..2) m[i] += q[i] / imgGuesses.size
                var spread = 0f; for (q in imgGuesses) spread = max(spread, sqrt((q[0] - m[0]) * (q[0] - m[0]) + (q[1] - m[1]) * (q[1] - m[1]) + (q[2] - m[2]) * (q[2] - m[2])))
                imgGuesses.clear()
                val s = session ?: return
                val an = runCatching { s.createAnchor(com.google.ar.core.Pose.makeTranslation(m[0], m[1], m[2])) }.getOrNull() ?: continue
                a.diary("found your spot after %.1f s: picture %.0f×%.0f mm on the table; guesses spread %.1f cm; kit pinned to the room there".format((now - seekSince) / 1000f, img.extentX * 1000, img.extentZ * 1000, spread * 100f))
                pin(an, cam); a.buzz(25)
                enter(Phase.SIZE); return
            }
        }
        if (!seekGaveUp && now - seekSince > SEEK_PATIENCE_MS) {
            seekGaveUp = true
            a.diary("spot not found after ${SEEK_PATIENCE_MS / 1000} s (camera ${cam.trackingState}); offering a new photo or the table")
            a.message(Words.notFound, photoThumb, Words.photoAgain to { post { enter(Phase.PHOTO) } }, Words.useTable to { post { enter(Phase.PLANE) } })
        }
    }

    // ---------------------------------------------------------------- 2b. fallback: a plain table anchor
    private fun planeFrame(f: Frame, cam: com.google.ar.core.Camera, tracking: Boolean) {
        while (true) {
            val t = touches.poll() ?: break
            if (t[0].toInt() != UP || !tracking) continue
            val hit = f.hitTest(t[1], t[2]).firstOrNull { r -> val tr = r.trackable; tr is Plane && tr.type == Plane.Type.HORIZONTAL_UPWARD_FACING && tr.isPoseInPolygon(r.hitPose) }
            if (hit == null) { a.diary("tap at %.0f,%.0f: no table found there yet".format(t[1], t[2])); continue }
            val an = runCatching { hit.createAnchor() }.getOrNull() ?: continue
            a.diary("kit anchored to the table plane (no photo)"); pin(an, cam); a.buzz(25)
            enter(Phase.SIZE); return
        }
    }
    private val imgGuesses = ArrayList<FloatArray>()
    private val SEEN_FRAMES = 15
    private fun pin(an: Anchor, cam: com.google.ar.core.Camera) {
        anchor?.detach(); anchor = an
        val p = an.pose; val c = cam.pose
        val dx = c.tx() - p.tx(); val dz = c.tz() - p.tz(); val l = hypot(dx, dz)
        if (l > 1e-4f) { faceX = dx / l; faceZ = dz / l }
        smoothOk = false; steady(p.tx(), p.ty(), p.tz())
        lostSince = 0L; lostShown = false
    }

    /** Google AR nudges an anchor a few millimetres every frame: glide toward it instead of shaking; accept a big jump only if it stays (from AR Build) */
    private var smX = 0f; private var smY = 0f; private var smZ = 0f; private var smoothOk = false; private var jumpFrames = 0
    private fun steady(x: Float, y: Float, z: Float) {
        val dx = x - smX; val dy = y - smY; val dz = z - smZ
        val d = sqrt(dx * dx + dy * dy + dz * dz)
        if (!smoothOk) { smX = x; smY = y; smZ = z; smoothOk = true; jumpFrames = 0 }
        else if (d > 0.03f) { if (++jumpFrames >= 30) { a.diary("Google AR moved the kit's spot %.1f cm and kept it there".format(d * 100f)); smX = x; smY = y; smZ = z; jumpFrames = 0 } }
        else { jumpFrames = 0; if (d > 0.002f) { val k = 0.06f; smX += dx * k; smY += dy * k; smZ += dz * k } }
        java.util.Arrays.fill(tableM, 0f)
        tableM[0] = faceZ; tableM[2] = -faceX; tableM[5] = 1f; tableM[8] = faceX; tableM[10] = faceZ
        tableM[12] = smX; tableM[13] = smY; tableM[14] = smZ; tableM[15] = 1f
    }

    // ---------------------------------------------------------------- 3-5. the model on the table
    private fun modelFrame(cam: com.google.ar.core.Camera, tracking: Boolean, now: Long, dt: Float) {
        val an = anchor ?: return
        val good = tracking && an.trackingState == TrackingState.TRACKING
        if (good && !frozen) {
            System.arraycopy(viewLive, 0, viewDraw, 0, 16); System.arraycopy(projLive, 0, projDraw, 0, 16); haveView = true
            val p = an.pose; steady(p.tx(), p.ty(), p.tz())
        }
        // lost-table rescue: the model stays where it was on screen, nothing is undone, a calm card asks for the spot
        if (!good && !frozen) {
            if (lostSince == 0L) { lostSince = now; a.diary("table lost (camera ${cam.trackingState}" + (if (!tracking) ", ${cam.trackingFailureReason}" else ", kit anchor ${an.trackingState}") + ")"); cancelHands() }
            if (!lostShown && now - lostSince > 500) { lostShown = true; a.message(Words.lost, photoThumb) }
        } else if (good && lostSince != 0L) {
            a.diary("table back after %.1f s".format((now - lostSince) / 1000f))
            lostSince = 0L
            if (lostShown) { lostShown = false; phaseCard() }
        }
        if (!haveView) { drainTaps(); return }
        val v = if (frozen) viewFrozen else viewDraw; val pr = (if (frozen) projFrozen else projDraw).copyOf()
        if (zoom != 1f) for (i in intArrayOf(0, 4, 8, 12, 1, 5, 9, 13)) pr[i] *= zoom
        Matrix.multiplyMM(vp, 0, pr, 0, v, 0)
        Matrix.invertM(tmp, 0, v, 0); eye[0] = tmp[12]; eye[1] = tmp[13]; eye[2] = tmp[14]
        val sc = size / 1000f
        // the finish moment: the model makes one slow, eased turn on the table
        val doneK = if (phase == Phase.DONE && doneAt > 0L) ((now - doneAt) / 6000f).coerceIn(0f, 1f) else 1f
        val turn = if (doneK < 1f) 360f * (doneK * doneK * (3f - 2f * doneK)) else 0f
        Matrix.multiplyMM(modelM, 0, tableM, 0, Mat4.mul(Mat4.rotate(turn, 0f, 1f, 0f), Mat4.scale(sc)), 0)

        if (phase == Phase.BUILD && !lostShown) { handleTouches(); hands(now, dt) } else drainTaps()
        if (phase == Phase.DONE && motionOn) motionT += dt

        drawScene()
    }

    // ---------------------------------------------------------------- the hands
    private fun cancelHands() {
        held?.let { glideBack(it) }; held = null; holdFix = -1
    }
    private fun handleTouches() {
        while (true) {
            val t = touches.poll() ?: break
            val kind = t[0].toInt(); val x = t[1]; val y = t[2]
            when (kind) {
                DOWN -> {
                    val it = pickItem(x, y)
                    if (it != null) {
                        held = it; it.state = 1; it.t = 0f
                        val spot = freeSpots(it.part).firstOrNull()
                        heldPlaneY = spot?.let { s -> spotCentre(s)[1] } ?: 20f
                        a.diary("picked up ${it.part}"); a.buzz(8)
                        moveHeld(x, y)
                    } else {
                        val fx = pickFix(x, y)
                        if (fx >= 0) { holdFix = fx; holdX = x; holdY = y; a.diary("pressing ${fixName(fx)}") }
                        else a.diary("touch at %.0f,%.0f: nothing there".format(x, y))
                    }
                }
                MOVE -> {
                    held?.let { moveHeld(x, y) }
                    // a pressed part moves under the finger, so pressing it home may drift further than a screw or tab
                    val slideOK = (run.step?.fixes?.getOrNull(holdFix) as? Fix.Tab)?.slide != null
                    if (holdFix >= 0 && hypot(x - holdX, y - holdY) > w * (if (slideOK) 0.35f else 0.09f)) { a.diary("let go of ${fixName(holdFix)} (finger slid off) at %.0f%%".format((fixProgress[holdFix] ?: 0f) * 100)); holdFix = -1 }
                }
                UP, CANCEL -> {
                    held?.let { if (it.state == 1) releaseHeld(it, x, y) }
                    held = null
                    if (holdFix >= 0) { a.diary("let go of ${fixName(holdFix)} at %.0f%%".format((fixProgress[holdFix] ?: 0f) * 100)); holdFix = -1 }
                }
            }
        }
    }
    private fun drainTaps() { touches.clear() }

    /** the held part follows the finger at the height of its spot; near the spot (on screen) it glides in */
    private fun moveHeld(x: Float, y: Float) {
        val it = held ?: return
        if (it.state != 1) return
        val hit = rayToPlane(x, y, heldPlaneY) ?: return
        val spots = freeSpots(it.part); if (spots.isEmpty()) return
        val near = spots.minByOrNull { s -> screenDist(spotCentre(s), x, y) }!!
        val c = centroids.getValue(it.shapeKey)
        val rq = qFromMat(Mat4.euler(near.rot))
        qSlerpInto(it.q, it.q, rq, 0.35f)
        val rc = Mat4.point(qMat(it.q), c[0], c[1], c[2])
        it.pos[0] = hit[0] - rc[0]; it.pos[1] = hit[1] - rc[1] + 6f; it.pos[2] = hit[2] - rc[2]
        if (screenDist(spotCentre(near), x, y) < reach()) { glideIn(it, near); a.diary("${it.part} glides into its spot (${near.part})") }
    }
    private fun freeSpots(part: String) = run.spotsFor(part).filter { s -> items.none { o -> o.state == 2 && o.spot == s.part } }
    private fun glideBack(it: Item) {
        it.state = 3; it.t = 0f
        System.arraycopy(it.pos, 0, it.fromPos, 0, 3); System.arraycopy(it.q, 0, it.fromQ, 0, 4)
        System.arraycopy(it.restPos, 0, it.toPos, 0, 3); System.arraycopy(it.restQ, 0, it.toQ, 0, 4)
    }
    private fun reach() = w * 0.14f
    /** let go: near enough (a generous reach) it still glides in; otherwise back to its place on the table */
    private fun releaseHeld(it: Item, x: Float, y: Float) {
        val spots = freeSpots(it.part)
        val near = spots.minByOrNull { s -> screenDist(spotCentre(s), x, y) }
        val d = near?.let { s -> screenDist(spotCentre(s), x, y) } ?: Float.MAX_VALUE
        val sp = near?.let { s -> project(spotCentre(s)) }
        if (near != null && d < w * 0.24f) { glideIn(it, near); a.diary("let go of ${it.part} %.0f px from its spot: glides in".format(d)); return }
        a.diary("put ${it.part} back on the table: let go at %.0f,%.0f, its spot is at %s (%.0f px away)".format(x, y, sp?.let { p -> "%.0f,%.0f".format(p[0], p[1]) } ?: "off screen", d))
        glideBack(it)
    }
    private fun glideIn(it: Item, near: Placement) {
        it.state = 2; it.t = 0f; it.spot = near.part
        System.arraycopy(it.pos, 0, it.fromPos, 0, 3); System.arraycopy(it.q, 0, it.fromQ, 0, 4)
        System.arraycopy(near.pos, 0, it.toPos, 0, 3); System.arraycopy(qFromMat(Mat4.euler(near.rot)), 0, it.toQ, 0, 4)
        // a part that is pressed home stops short, where the player's press will start
        bp.tabs[near.part]?.slide?.let { sl -> for (i in 0..2) it.toPos[i] -= sl[i] }
        if (held === it) held = null
    }

    private fun hands(now: Long, dt: Float) {
        // glides
        val iter = items.iterator()
        while (iter.hasNext()) {
            val it = iter.next()
            if (it.state != 2 && it.state != 3) continue
            it.t = min(1f, it.t + dt / (if (it.state == 2) 0.28f else 0.32f))
            val e = 1f - (1f - it.t) * (1f - it.t) * (1f - it.t)
            for (k in 0..2) it.pos[k] = it.fromPos[k] + (it.toPos[k] - it.fromPos[k]) * e
            qSlerpInto(it.q, it.fromQ, it.toQ, e)
            if (it.t >= 1f) {
                if (it.state == 2) {
                    val spot = it.spot!!
                    // twin parts: whichever twin was dragged, the spot is filled; the twin still on the table takes the dragged one's name
                    if (!run.place(spot)) { a.diary("spot $spot was already filled; ${it.part} goes back"); it.state = 3; it.t = 0f
                        System.arraycopy(it.pos, 0, it.fromPos, 0, 3); System.arraycopy(it.q, 0, it.fromQ, 0, 4)
                        System.arraycopy(it.restPos, 0, it.toPos, 0, 3); System.arraycopy(it.restQ, 0, it.toQ, 0, 4); continue }
                    if (spot != it.part) items.firstOrNull { o -> o !== it && o.part == spot }?.part = it.part
                    iter.remove(); a.buzz(14); a.saveRun(run.save())
                    a.diary("placed $spot · ${run.loose().size} part(s) of this step left" + if (run.allIn() && run.openFixes().isNotEmpty()) " · screws/tabs ready" else "")
                } else it.state = 0
            }
        }
        // press and hold
        if (holdFix >= 0 && holdFix in run.openFixes()) {
            val p = (fixProgress[holdFix] ?: 0f) + dt / HOLD_S
            fixProgress[holdFix] = min(1f, p)
            if (p >= 1f) {
                run.fix(holdFix); a.buzz(32); a.saveRun(run.save())
                a.diary("${fixName(holdFix)} done · ${run.openFixes().size} left in this step")
                holdFix = -1
            }
        }
        // the step is complete: a breath, then the next page
        if (run.stepComplete()) {
            if (stepDoneAt == 0L) stepDoneAt = now
            if (now - stepDoneAt > 700) {
                stepDoneAt = 0L; fixProgress.clear()
                val finished = run.stepIndex + 1
                run.advance(); a.saveRun(run.save()); a.buzzTwice()
                a.diary("step $finished of ${bp.steps.size} complete")
                if (run.done) { a.diary("kit ${bp.id} finished"); a.buzzTwice(); enter(Phase.DONE) }
                else { layoutTable(); a.showManual(ManualArt.page(bp, run.stepIndex, Words.lang)); a.diary("now step ${run.stepIndex + 1}: ${run.loose().joinToString()}") }
            }
        } else stepDoneAt = 0L
    }

    private fun fixName(i: Int): String = when (val f = run.step?.fixes?.getOrNull(i)) { is Fix.Screw -> (if (bp.hardware.items[f.fastener]?.type == "pin") "pin " else "screw ") + (i + 1); is Fix.Tab -> (if (f.slide != null) "press on " else "tab on ") + f.part; else -> "fix $i" }

    // ---------------------------------------------------------------- laying the step's parts on the table, in front of the model
    private fun layoutTable() {
        items.clear(); held = null; holdFix = -1
        val loose = run.loose(); if (loose.isEmpty()) return
        class Lay(val part: String, val rot: FloatArray, val lowY: Float, val cx: Float, val cz: Float, val r: Float)
        val lays = loose.map { id ->
            val piece = bp.byId.getValue(id); val pl = bp.placementOf.getValue(id)
            val mesh = Shapes.build(piece.shape, piece.thickness)
            var rot = if (piece.shape.type == "extrude" || piece.shape.type == "sheet") Mat4.rotate(-90f, 1f, 0f, 0f) else Mat4.euler(pl.rot)
            fun ext(m: FloatArray): FloatArray {   // minY, maxY, minX, maxX, minZ, maxZ
                val e = floatArrayOf(Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE)
                var i = 0; while (i < mesh.size) { val v = Mat4.point(m, mesh[i], mesh[i + 1], mesh[i + 2]); i += 6
                    e[0] = min(e[0], v[1]); e[1] = max(e[1], v[1]); e[2] = min(e[2], v[0]); e[3] = max(e[3], v[0]); e[4] = min(e[4], v[2]); e[5] = max(e[5], v[2]) }
                return e
            }
            var e = ext(rot)
            // tall parts lie down, so they never hide the model
            if (e[1] - e[0] > 1.3f * max(e[3] - e[2], e[5] - e[4])) { rot = Mat4.mul(Mat4.rotate(90f, 0f, 0f, 1f), rot); e = ext(rot) }
            Lay(id, rot, e[0], (e[2] + e[3]) / 2, (e[4] + e[5]) / 2, max(e[3] - e[2], e[5] - e[4]) / 2)
        }
        val gap = 14f
        val rows = if (lays.size >= 4) 2 else 1
        val perRow = (lays.size + rows - 1) / rows
        var z = footR + 22f
        for (r in 0 until rows) {
            val row = lays.drop(r * perRow).take(perRow); if (row.isEmpty()) break
            val rowR = row.maxOf { it.r }
            val total = row.sumOf { (2 * it.r).toDouble() }.toFloat() + gap * (row.size - 1)
            var x = -total / 2
            for (l in row) {
                x += l.r
                val pos = floatArrayOf(x - l.cx, -l.lowY, z + rowR - l.cz)
                items += Item(l.part, pos, qFromMat(l.rot))
                x += l.r + gap
            }
            z += 2 * rowR + gap
        }
        a.diary("table laid with ${items.size} part(s): ${items.joinToString { it.part }}")
    }

    // ---------------------------------------------------------------- picking
    private fun project(p: FloatArray): FloatArray? {
        Matrix.multiplyMM(mvp, 0, vp, 0, modelM, 0)
        val v = floatArrayOf(p[0], p[1], p[2], 1f); val o = FloatArray(4); Matrix.multiplyMV(o, 0, mvp, 0, v, 0)
        if (o[3] <= 1e-5f) return null
        return floatArrayOf((o[0] / o[3] * 0.5f + 0.5f) * w, (1f - (o[1] / o[3] * 0.5f + 0.5f)) * h)
    }
    private fun screenDist(p: FloatArray, x: Float, y: Float): Float = project(p)?.let { hypot(it[0] - x, it[1] - y) } ?: Float.MAX_VALUE
    private fun spotCentre(s: Placement): FloatArray { val c = centroids.getValue(bp.byId.getValue(s.part).shape.key); return Mat4.point(Mat4.placed(s), c[0], c[1], c[2]) }
    private fun pickItem(x: Float, y: Float): Item? {
        var best: Item? = null; var bd = Float.MAX_VALUE
        for (it in items) {
            if (it.state == 2) continue
            val c = it.centre(); val sp = project(c) ?: continue
            val edge = project(floatArrayOf(c[0] + 12f, c[1], c[2]))
            val r = max(w * 0.08f, edge?.let { e -> hypot(e[0] - sp[0], e[1] - sp[1]) * 2.2f } ?: 0f)
            val d = hypot(sp[0] - x, sp[1] - y)
            if (d < r && d < bd) { bd = d; best = it }
        }
        return best
    }
    private fun pickFix(x: Float, y: Float): Int {
        val st = run.step ?: return -1
        var best = -1; var bd = w * 0.09f
        for (i in run.openFixes()) {
            val d = when (val f = st.fixes[i]) {
                is Fix.Screw -> screenDist(f.pos, x, y)
                // a tab: touching anywhere on its part counts (a ring's centre is empty air)
                is Fix.Tab -> tabPoints(f).minOf { screenDist(it, x, y) }
            }
            if (d < bd) { bd = d; best = i }
        }
        return best
    }
    private val tabPts = HashMap<String, List<FloatArray>>()
    private fun tabPoints(t: Fix.Tab): List<FloatArray> = tabPts.getOrPut(t.part) {
        val pc = bp.byId.getValue(t.part); val m = Shapes.build(pc.shape, pc.thickness); val pm = Mat4.placed(bp.placementOf.getValue(t.part))
        val n = m.size / 6; val step = max(1, n / 60)
        (0 until n step step).map { Mat4.point(pm, m[it * 6], m[it * 6 + 1], m[it * 6 + 2]) }
    }
    private fun tabCentre(t: Fix.Tab): FloatArray {
        val c = centroids.getValue(bp.byId.getValue(t.part).shape.key)
        return Mat4.point(Mat4.placed(bp.placementOf.getValue(t.part)), c[0], c[1], c[2])
    }
    /** the finger's ray, in model millimetres, meeting the level y = py */
    private fun rayToPlane(x: Float, y: Float, py: Float): FloatArray? {
        Matrix.multiplyMM(mvp, 0, vp, 0, modelM, 0)
        val inv = FloatArray(16); if (!Matrix.invertM(inv, 0, mvp, 0)) return null
        val nx = 2f * x / w - 1f; val ny = 1f - 2f * y / h
        val a4 = FloatArray(4); val b4 = FloatArray(4)
        Matrix.multiplyMV(a4, 0, inv, 0, floatArrayOf(nx, ny, -1f, 1f), 0); Matrix.multiplyMV(b4, 0, inv, 0, floatArrayOf(nx, ny, 1f, 1f), 0)
        val ax = a4[0] / a4[3]; val ay = a4[1] / a4[3]; val az = a4[2] / a4[3]
        val dx = b4[0] / b4[3] - ax; val dy = b4[1] / b4[3] - ay; val dz = b4[2] / b4[3] - az
        if (abs(dy) < 1e-6f) return null
        val t = (py - ay) / dy; if (t < 0f) return null
        val p = floatArrayOf(ax + dx * t, py, az + dz * t)
        // keep the hand within reach of the table around the model
        val lim = footR * 4f; p[0] = p[0].coerceIn(-lim, lim); p[2] = p[2].coerceIn(-lim, lim)
        return p
    }

    // ---------------------------------------------------------------- drawing
    private fun drawScene() {
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(true)
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
        // soft contact shadows first (on the table, no depth write)
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false)
        val built = phase != Phase.SIZE && (run.placed.isNotEmpty() || run.done)
        if (built || phase == Phase.SIZE) shadow(0f, 0f, footR * 1.05f, 0.30f)
        // 0.1.2 (founder test 12-07: the base never found its place): a hairline ring shows where the model stands
        if (phase == Phase.BUILD) shadow(0f, 0f, footR * 1.1f, if (run.placed.isEmpty()) 0.85f else 0.35f, ring = true)
        // ...and on finishing, two brass ripples spread out from it
        if (phase == Phase.DONE && doneAt > 0L) {
            val t = (SystemClock.uptimeMillis() - doneAt) / 1000f
            for (k0 in floatArrayOf(0f, 0.55f)) { val k = ((t - k0) / 2.2f); if (k in 0f..1f) shadow(0f, 0f, footR * (1.1f + 0.9f * k), 0.9f * (1f - k) * (1f - k), ring = true) }
        }
        for (it in items) { val c = it.centre(); shadow(c[0], c[2], 22f, 0.22f * (1f - min(1f, max(0f, it.pos[1]) / 60f))) }
        GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND)

        GLES20.glUseProgram(meshProg)
        GLES20.glUniform3f(loc("uEye"), eye[0], eye[1], eye[2])
        GLES20.glUniform3f(loc("uLdir"), lDir[0], lDir[1], lDir[2]); GLES20.glUniform3f(loc("uLcol"), lCol[0], lCol[1], lCol[2]); GLES20.glUniform3f(loc("uAmb"), amb[0], amb[1], amb[2])
        GLES20.glUniform1f(loc("uMm"), size / 1000f)

        if (phase == Phase.SIZE) {
            // the finished model, faint, so the player can judge the size
            GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            for (p in bp.pieces) drawPart(p.id, Mat4.placed(bp.placementOf.getValue(p.id), bp.tabs[p.id], 1f), 0.38f)
            GLES20.glDisable(GLES20.GL_BLEND)
            return
        }
        val glass = ArrayList<Pair<String, FloatArray>>()
        val curStep = run.stepIndex
        // placed parts
        for (id in bp.pieces.map { it.id }) {
            val si = bp.stepOf[id] ?: continue
            if (!(si < curStep || id in run.placed || run.done)) continue
            val m = Mat4.mul(motionOf(id), Mat4.placed(bp.placementOf.getValue(id), bp.tabs[id], foldOf(id)))
            if (bp.byId.getValue(id).material == "crystal") glass += id to m else { glowNow = openTab(id); drawPart(id, m, 1f); glowNow = false }
        }
        // screws: earlier steps tight; this step's appear once all its parts are in
        for ((si, s) in bp.steps.withIndex()) {
            if (si > curStep && !run.done) break
            val showLoose = si == curStep && !run.done
            if (showLoose && !run.allIn()) continue
            for ((fi, f) in s.fixes.withIndex()) if (f is Fix.Screw) {
                val loose = if (showLoose && fi !in run.fixed) 1f - (fixProgress[fi] ?: 0f) else 0f
                val owner = f.holes.first().substringBefore(".")
                val m = Mat4.mul(if (bp.motions.any { it.type == "spin" && owner in it.parts }) motionOf(owner) else Mat4.identity(), ManualArt.screwMatrix(f, loose))
                val fm = fastMeshes[f.fastener] ?: continue
                drawMesh(fm.first, m, Metal.fastener(bp.hardware.items[f.fastener]), 1f)
                fm.second?.let { drawMesh(it, m, Metal.SLOT, 1f) }
            }
        }
        // the step's parts on the table and in the hand
        for (it in items) drawPart(it.part, it.matrix(), 1f)
        if (glass.isNotEmpty()) {
            GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false)
            for ((id, m) in glass) drawPart(id, m, 1f)
            GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND)
        }
    }
    private var glowNow = false
    private var doneAt = 0L
    /** this part still has a tab to fold in the current step (all parts in): it pulses so the player knows to press it */
    private fun openTab(id: String): Boolean {
        val st = run.step ?: return false
        if (run.done || !run.allIn()) return false
        return run.openFixes().any { (st.fixes[it] as? Fix.Tab)?.part == id }
    }
    private fun foldOf(id: String): Float {
        val tab = bp.tabs[id] ?: return 1f
        val si = bp.stepOf[id] ?: return 1f
        if (run.done || si < run.stepIndex) return 1f
        val st = run.step ?: return 1f
        val fi = st.fixes.indexOf(tab)
        return if (fi in run.fixed) 1f else (fixProgress[fi] ?: 0f)
    }
    private fun motionOf(id: String): FloatArray {
        if (phase != Phase.DONE || motionT == 0f) return Mat4.identity()
        var m = Mat4.identity()
        for (mo in bp.motions) if (id in mo.parts) {
            val ang = if (mo.type == "spin") mo.speed * motionT
            else mo.angle * (0.5f - 0.5f * cos(2.0 * Math.PI * motionT / mo.period).toFloat())
            m = Mat4.mul(Mat4.about(mo.pivot, mo.axis, ang), m)
        }
        return m
    }
    private fun drawPart(id: String, local: FloatArray, fade: Float) {
        val piece = bp.byId.getValue(id)
        val sf = Metal.of(piece)
        GLES20.glUniform1f(loc("uGlow"), if (glowNow) 0.5f + 0.5f * sin(SystemClock.uptimeMillis() / 160.0).toFloat() else 0f)
        drawMesh(meshes.getValue(piece.shape.key), local, sf, sf.alpha * fade)
        GLES20.glUniform1f(loc("uGlow"), 0f)
    }
    private val worldM = FloatArray(16)
    private fun drawMesh(fb: FloatBuffer, local: FloatArray, sf: Surface, alpha: Float) {
        if (fb.capacity() < 18) return
        Matrix.multiplyMM(worldM, 0, modelM, 0, local, 0)
        Matrix.multiplyMM(mvp, 0, vp, 0, worldM, 0)
        GLES20.glUniformMatrix4fv(loc("uMVP"), 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(loc("uM"), 1, false, worldM, 0)
        GLES20.glUniform3f(loc("uCol"), sf.colour[0], sf.colour[1], sf.colour[2])
        GLES20.glUniform1f(loc("uA"), alpha); GLES20.glUniform1f(loc("uGloss"), sf.gloss)
        GLES20.glUniform1i(loc("uMode"), sf.mode); GLES20.glUniform1i(loc("uBrush"), sf.brush); GLES20.glUniform1i(loc("uPattern"), sf.pattern)
        fun w3(v: FloatArray, name: String) { val x = worldM[0] * v[0] + worldM[4] * v[1] + worldM[8] * v[2]; val y = worldM[1] * v[0] + worldM[5] * v[1] + worldM[9] * v[2]; val z = worldM[2] * v[0] + worldM[6] * v[1] + worldM[10] * v[2]; GLES20.glUniform3f(loc(name), x, y, z) }
        w3(sf.brushDir, "uBDir"); w3(sf.axis, "uAxisW")
        GLES20.glUniform3f(loc("uAxisL"), sf.axis[0], sf.axis[1], sf.axis[2])
        GLES20.glUniform3f(loc("uO"), worldM[12], worldM[13], worldM[14])
        GLES20.glUniform3f(loc("uSecond"), sf.second[0], sf.second[1], sf.second[2])
        val ap = GLES20.glGetAttribLocation(meshProg, "p"); val an = GLES20.glGetAttribLocation(meshProg, "n")
        fb.position(0); GLES20.glVertexAttribPointer(ap, 3, GLES20.GL_FLOAT, false, 24, fb); GLES20.glEnableVertexAttribArray(ap)
        fb.position(3); GLES20.glVertexAttribPointer(an, 3, GLES20.GL_FLOAT, false, 24, fb); GLES20.glEnableVertexAttribArray(an)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, fb.capacity() / 6)
        fb.position(0)
    }
    private val shadowQuad = buf(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private fun shadow(x: Float, z: Float, r: Float, alpha: Float, ring: Boolean = false) {
        if (alpha <= 0.01f) return
        GLES20.glUseProgram(shadowProg)
        val local = Mat4.mul(Mat4.translate(x, 0.4f, z), Mat4.scale(r))
        Matrix.multiplyMM(worldM, 0, modelM, 0, local, 0); Matrix.multiplyMM(mvp, 0, vp, 0, worldM, 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(shadowProg, "uMVP"), 1, false, mvp, 0)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(shadowProg, "uA"), alpha)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(shadowProg, "uRing"), if (ring) 1f else 0f)
        if (ring) GLES20.glUniform3f(GLES20.glGetUniformLocation(shadowProg, "uC"), 0.87f, 0.75f, 0.47f) else GLES20.glUniform3f(GLES20.glGetUniformLocation(shadowProg, "uC"), 0f, 0f, 0f)
        val ap = GLES20.glGetAttribLocation(shadowProg, "p")
        shadowQuad.position(0); GLES20.glVertexAttribPointer(ap, 2, GLES20.GL_FLOAT, false, 0, shadowQuad); GLES20.glEnableVertexAttribArray(ap)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glUseProgram(meshProg)
    }

    private fun copyCamera() {
        if (stillFbo == 0) return
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, stillFbo); GLES20.glViewport(0, 0, w, h)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUseProgram(camProg)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, camTex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(camProg, "s"), 0)
        quad(camProg, uvCam)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }
    private fun drawStill(dim: Float) {
        if (stillTex == 0) return
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_BLEND); GLES20.glDepthMask(false)
        GLES20.glUseProgram(stillProg)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stillTex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(stillProg, "s"), 0)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(stillProg, "uDim"), dim)
        val z = if (phase == Phase.BUILD || phase == Phase.DONE) zoom else 1f
        for (i in 0 until 4) { uvStill.put(i * 2, 0.5f + (ndc.get(i * 2) * 0.5f) / z); uvStill.put(i * 2 + 1, 0.5f + (ndc.get(i * 2 + 1) * 0.5f) / z) }
        quad(stillProg, uvStill)
        GLES20.glDepthMask(true)
    }
    private fun quad(prog: Int, uv: FloatBuffer) {
        val ap = GLES20.glGetAttribLocation(prog, "p"); val at = GLES20.glGetAttribLocation(prog, "t")
        ndc.position(0); uv.position(0)
        GLES20.glVertexAttribPointer(ap, 2, GLES20.GL_FLOAT, false, 0, ndc); GLES20.glEnableVertexAttribArray(ap)
        GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, uv); GLES20.glEnableVertexAttribArray(at)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(ap); GLES20.glDisableVertexAttribArray(at)
    }

    private val locs = HashMap<String, Int>()
    private fun loc(n: String) = locs.getOrPut(n) { GLES20.glGetUniformLocation(meshProg, n) }
    private fun buf(f: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(max(4, f.size * 4)).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(f); position(0) }
    private fun program(vs: String, fs: String): Int {
        fun sh(type: Int, src: String) = GLES20.glCreateShader(type).also {
            GLES20.glShaderSource(it, src); GLES20.glCompileShader(it)
            val ok = IntArray(1); GLES20.glGetShaderiv(it, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) a.diary("shader error: " + GLES20.glGetShaderInfoLog(it))
        }
        return GLES20.glCreateProgram().also { p -> GLES20.glAttachShader(p, sh(GLES20.GL_VERTEX_SHADER, vs)); GLES20.glAttachShader(p, sh(GLES20.GL_FRAGMENT_SHADER, fs)); GLES20.glLinkProgram(p) }
    }

    // ---------------------------------------------------------------- turning, smoothly (quaternions x,y,z,w)
    private fun qFromMat(m: FloatArray): FloatArray {
        val tr = m[0] + m[5] + m[10]
        val q = FloatArray(4)
        if (tr > 0) { val s = sqrt(tr + 1f) * 2f; q[3] = 0.25f * s; q[0] = (m[6] - m[9]) / s; q[1] = (m[8] - m[2]) / s; q[2] = (m[1] - m[4]) / s }
        else if (m[0] > m[5] && m[0] > m[10]) { val s = sqrt(1f + m[0] - m[5] - m[10]) * 2f; q[3] = (m[6] - m[9]) / s; q[0] = 0.25f * s; q[1] = (m[4] + m[1]) / s; q[2] = (m[8] + m[2]) / s }
        else if (m[5] > m[10]) { val s = sqrt(1f + m[5] - m[0] - m[10]) * 2f; q[3] = (m[8] - m[2]) / s; q[0] = (m[4] + m[1]) / s; q[1] = 0.25f * s; q[2] = (m[9] + m[6]) / s }
        else { val s = sqrt(1f + m[10] - m[0] - m[5]) * 2f; q[3] = (m[1] - m[4]) / s; q[0] = (m[8] + m[2]) / s; q[1] = (m[9] + m[6]) / s; q[2] = 0.25f * s }
        return q
    }
    private fun qMat(q: FloatArray): FloatArray {
        val x = q[0]; val y = q[1]; val z = q[2]; val ww = q[3]
        val m = Mat4.identity()
        m[0] = 1 - 2 * (y * y + z * z); m[1] = 2 * (x * y + z * ww); m[2] = 2 * (x * z - y * ww)
        m[4] = 2 * (x * y - z * ww); m[5] = 1 - 2 * (x * x + z * z); m[6] = 2 * (y * z + x * ww)
        m[8] = 2 * (x * z + y * ww); m[9] = 2 * (y * z - x * ww); m[10] = 1 - 2 * (x * x + y * y)
        return m
    }
    private fun qSlerpInto(out: FloatArray, a0: FloatArray, b0: FloatArray, t: Float) {
        var bx = b0[0]; var by = b0[1]; var bz = b0[2]; var bw = b0[3]
        var d = a0[0] * bx + a0[1] * by + a0[2] * bz + a0[3] * bw
        if (d < 0) { d = -d; bx = -bx; by = -by; bz = -bz; bw = -bw }
        val k0: Float; val k1: Float
        if (d > 0.9995f) { k0 = 1 - t; k1 = t } else {
            val th = kotlin.math.acos(d.toDouble()); val s = kotlin.math.sin(th)
            k0 = (kotlin.math.sin((1 - t) * th) / s).toFloat(); k1 = (kotlin.math.sin(t * th) / s).toFloat()
        }
        val x = k0 * a0[0] + k1 * bx; val y = k0 * a0[1] + k1 * by; val z = k0 * a0[2] + k1 * bz; val ww = k0 * a0[3] + k1 * bw
        val l = sqrt(x * x + y * y + z * z + ww * ww).coerceAtLeast(1e-9f)
        out[0] = x / l; out[1] = y / l; out[2] = z / l; out[3] = ww / l
    }
}
