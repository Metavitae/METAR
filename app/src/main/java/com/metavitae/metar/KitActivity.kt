package com.metavitae.metar

import android.content.Intent
import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.ar.core.ArCoreApk

/** one kit on the real table: the AR picture (Stage), the manual card at the top, a calm message card, few buttons */
class KitActivity : Activity() {
    private lateinit var kitId: String
    private var stage: Stage? = null
    private var glv: GLSurfaceView? = null
    private lateinit var root: FrameLayout
    private lateinit var manual: ImageView
    private lateinit var card: LinearLayout
    private lateinit var shutter: View
    private lateinit var freeze: TextView
    private lateinit var restart: TextView
    private var restarting = false
    private lateinit var switch: TextView
    private var manualBig = false
    private var installAsked = false
    private var arReady = false
    private fun dp(v: Float) = Look.dp(this, v).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Words.lang = Kits.prefs(this).getString("lang", "en") ?: "en"
        kitId = intent.getStringExtra("kit") ?: Kits.ORDER.first()
        root = FrameLayout(this).apply { setBackgroundColor(Look.INK) }
        setContentView(root)

        manual = ImageView(this).apply {
            background = Look.rounded(this@KitActivity, Look.PAPER, 14f)
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f)); scaleType = ImageView.ScaleType.FIT_CENTER
            elevation = Look.dp(this@KitActivity, 6f); visibility = View.GONE
            setOnClickListener { manualBig = !manualBig; placeManual(); diary("manual card " + if (manualBig) "enlarged" else "made small") }
        }
        card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = Look.rounded(this@KitActivity, Look.CARD, 20f, Color.argb(120, 222, 190, 120))
            setPadding(dp(20f), dp(18f), dp(20f), dp(18f)); elevation = Look.dp(this@KitActivity, 8f); visibility = View.GONE
        }
        shutter = View(this).apply {
            background = Look.rounded(this@KitActivity, Color.argb(60, 240, 232, 214), 40f, Look.BRASS).also { it.setStroke(dp(4f), Look.BRASS) }
            visibility = View.GONE; contentDescription = Words.takePhoto
            setOnClickListener { stage?.takePhoto(); isEnabled = false }
        }
        freeze = Look.button(this, Words.freeze) { stage?.toggleFreeze() }.apply { visibility = View.GONE; textSize = 15f }
        restart = Look.button(this, Words.again) { askRestart() }.apply { textSize = 13f }
        switch = Look.button(this, Words.switchOff) { stage?.toggleSwitch() }.apply { visibility = View.GONE }

        val st = runCatching { ArCoreApk.getInstance().checkAvailability(this) }.getOrDefault(ArCoreApk.Availability.UNSUPPORTED_DEVICE_NOT_CAPABLE)
        if (st.isUnsupported) { message(Words.noAr); diary("Google AR not supported here: $st"); return }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
        else startStage()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (res.firstOrNull() == PackageManager.PERMISSION_GRANTED) { diary("camera allowed"); startStage() }
        else { diary("camera refused"); message(Words.needCamera) }
    }

    private fun startStage() {
        if (stage != null) return
        val bp = Kits.get(this, kitId)
        val s = Stage(this, bp); stage = s
        glv = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2); preserveEGLContextOnPause = true
            // 4x multisampling for clean edges on fine metal parts; plain config if the phone refuses
            setEGLConfigChooser { egl, display ->
                fun pick(samples: Int): javax.microedition.khronos.egl.EGLConfig? {
                    val attrs = intArrayOf(0x3024, 8, 0x3023, 8, 0x3022, 8, 0x3021, 8, 0x3025, 16, 0x3040, 4,
                        0x3032, if (samples > 0) 1 else 0, 0x3031, samples, 0x3038)   // RED GREEN BLUE ALPHA DEPTH, RENDERABLE=ES2, SAMPLE_BUFFERS, SAMPLES, NONE
                    val out = arrayOfNulls<javax.microedition.khronos.egl.EGLConfig>(1); val n = IntArray(1)
                    return if (egl.eglChooseConfig(display, attrs, out, 1, n) && n[0] > 0) out[0] else null
                }
                pick(4)?.also { diary("graphics: 4x multisampling") } ?: pick(0)!!.also { diary("graphics: no multisampling") }
            }
            setRenderer(s); renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        root.addView(glv, FrameLayout.LayoutParams(-1, -1))
        root.addView(manual); placeManual()
        root.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { leftMargin = dp(22f); rightMargin = dp(22f); bottomMargin = dp(140f) })
        root.addView(shutter, FrameLayout.LayoutParams(dp(78f), dp(78f), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(44f) })
        root.addView(freeze, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { leftMargin = dp(18f); bottomMargin = dp(28f) })
        root.addView(restart, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { leftMargin = dp(12f); topMargin = dp(22f) })
        root.addView(switch, FrameLayout.LayoutParams(dp(170f), -2, Gravity.BOTTOM or Gravity.END).apply { rightMargin = dp(18f); bottomMargin = dp(28f) })
        val scale = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean { s.scaleBy(d.scaleFactor); return true }
            override fun onScaleEnd(d: ScaleGestureDetector) { s.scaleEnded() }
        })
        glv?.setOnTouchListener { _, e ->
            scale.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> s.touch(Stage.DOWN, e.x, e.y)
                MotionEvent.ACTION_MOVE -> if (e.pointerCount == 1) s.touch(Stage.MOVE, e.x, e.y)
                MotionEvent.ACTION_POINTER_DOWN -> s.touch(Stage.CANCEL, e.x, e.y)
                MotionEvent.ACTION_UP -> s.touch(Stage.UP, e.x, e.y)
                MotionEvent.ACTION_CANCEL -> s.touch(Stage.CANCEL, e.x, e.y)
            }
            true
        }
    }

    private fun placeManual() {
        val w = resources.displayMetrics.widthPixels
        val lp = if (manualBig) FrameLayout.LayoutParams(-1, (w * 0.92f).toInt(), Gravity.TOP).apply { setMargins(dp(10f), dp(18f), dp(10f), 0) }
        else FrameLayout.LayoutParams((w * 0.56f).toInt(), (w * 0.56f * 0.72f).toInt(), Gravity.TOP or Gravity.END).apply { topMargin = dp(18f); rightMargin = dp(12f) }
        manual.layoutParams = lp
    }

    override fun onResume() {
        super.onResume()
        val s = stage ?: return
        if (!arReady) {
            try {
                if (ArCoreApk.getInstance().requestInstall(this, !installAsked) == ArCoreApk.InstallStatus.INSTALL_REQUESTED) { installAsked = true; return }
            } catch (e: Exception) { diary("Google AR install problem: ${e.javaClass.simpleName}"); message(Words.noAr); return }
            arReady = true
        }
        if (!s.resumeAr()) { message(Words.noAr); return }
        glv?.onResume()
    }
    override fun onPause() { super.onPause(); glv?.onPause(); stage?.pauseAr() }
    override fun onDestroy() { super.onDestroy(); stage?.closeAr(); diary("left the kit") }

    // ---------------------------------------------------------------- what the Stage asks for (any thread)
    fun diary(s: String) = Diary.write(this, s)
    fun buzz(ms: Int) {
        runCatching { getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createOneShot(ms.coerceIn(5, 300).toLong(), VibrationEffect.DEFAULT_AMPLITUDE)) }
    }
    fun buzzTwice() {
        runCatching { getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createWaveform(longArrayOf(0, 25, 90, 40), -1)) }
    }
    fun saveRun(s: String) { if (!restarting) Kits.prefs(this).edit().putString(Kits.runKey(this, kitId), s).apply() }
    /** start this kit over from step 1 (asks first; the table photo is taken again) */
    private fun askRestart() {
        message(Words.restartAsk, null, Words.again to {
            diary("started the kit over"); restarting = true
            Kits.prefs(this).edit().remove(Kits.runKey(this, kitId)).apply()
            finish(); startActivity(Intent(this, KitActivity::class.java).putExtra("kit", kitId))
        }, Words.keepBuilding to { stage?.reshowCard() })
    }
    fun savedRun(): String? = Kits.prefs(this).getString(Kits.runKey(this, kitId), null)

    /** the calm card in the middle: words, an optional photo, up to two buttons */
    fun message(text: String?, photo: Bitmap? = null, vararg buttons: Pair<String, () -> Unit>) = runOnUiThread {
        card.removeAllViews()
        if (text == null) { card.visibility = View.GONE; return@runOnUiThread }
        if (photo != null) card.addView(ImageView(this).apply { setImageBitmap(photo); adjustViewBounds = true },
            LinearLayout.LayoutParams(dp(120f), dp(120f)).apply { bottomMargin = dp(12f) })
        card.addView(Look.text(this, text, 18f).apply { gravity = Gravity.CENTER })
        if (buttons.isNotEmpty()) {
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(14f), 0, 0) }
            buttons.forEachIndexed { i, (label, act) ->
                row.addView(Look.button(this, label, filled = i == 0) { act() }, LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) leftMargin = dp(12f) })
            }
            card.addView(row)
        }
        card.visibility = View.VISIBLE
    }
    fun controls(shutterOn: Boolean, freezeOn: Boolean, frozen: Boolean, switchOn: Boolean?) = runOnUiThread {
        shutter.visibility = if (shutterOn) View.VISIBLE else View.GONE; shutter.isEnabled = shutterOn
        freeze.visibility = if (freezeOn) View.VISIBLE else View.GONE
        freeze.text = if (frozen) Words.live else Words.freeze
        switch.visibility = if (switchOn == null) View.GONE else View.VISIBLE
        if (switchOn != null) switch.text = if (switchOn) Words.switchOn else Words.switchOff
    }
    fun showManual(b: Bitmap?) = runOnUiThread {
        if (b == null) { manual.visibility = View.GONE; return@runOnUiThread }
        manual.setImageBitmap(b); manual.visibility = View.VISIBLE
        manual.alpha = 0f; manual.animate().alpha(1f).setDuration(350).start()
    }
}
