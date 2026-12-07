package com.metavitae.metar

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Bundle
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebView
import java.util.Locale

/**
 * "Kithe presents METAR", concept "Snapped from the fret" (founder's pick, 2026-12-07). About 14.6 s of three.js in
 * assets/intro/intro.html: Kithe's K is cut into a brass fret, its six tabs snap, it stands up in its own colours;
 * then METAR's gear rolls in and its screw drives home. Original music on real recorded instruments (CC0,
 * assets/intro/LICENSES-sounds.md), played here through SoundPool. Plays at every start; one tap skips.
 * Phone on silent or vibrate = no music; Android "Remove animations" = the last picture for a moment.
 */
class IntroActivity : Activity() {
    private var web: WebView? = null
    private lateinit var pool: SoundPool
    private val streams = ArrayList<Int>()
    private val inst = HashMap<String, List<Pair<Int, Float>>>()
    private val hits = HashMap<String, Int>()
    private fun snd(n: String) = assets.openFd("intro/snd/$n.ogg").use { pool.load(it, 1) }
    @Volatile private var finished = false
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        pool = SoundPool.Builder().setMaxStreams(24).setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()).build()
        val mute = getSystemService(AudioManager::class.java).ringerMode != AudioManager.RINGER_MODE_NORMAL
        if (!mute) {
            inst["cello"] = listOf("cello_C2" to 36f, "cello_G2" to 43f, "cello_D3" to 50f, "cello_A3" to 57f).map { snd(it.first) to it.second }
            inst["strings"] = listOf("strings_G3" to 55f, "strings_D4" to 62f, "strings_A4" to 69f, "strings_E5" to 76f).map { snd(it.first) to it.second }
            inst["harp"] = listOf("harp_A2" to 45f, "harp_G3" to 55f, "harp_G4" to 67f, "harp_G5" to 79f).map { snd(it.first) to it.second }
            inst["horn"] = listOf("horn_l_D3" to 50f, "horn_l_A3" to 57f, "horn_l_C4" to 60f).map { snd(it.first) to it.second }
            inst["clar"] = listOf("clarinet_D4" to 62f, "clarinet_As4" to 70f).map { snd(it.first) to it.second }
            hits["timp"] = snd("timpani_1")
        }
        val calm = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        val es = (Kits.prefs(this).getString("lang", null) ?: Locale.getDefault().language) == "es"
        val w = WebView(this)
        w.setBackgroundColor(Color.parseColor("#15120F"))
        w.settings.javaScriptEnabled = true
        w.settings.allowFileAccess = true
        w.addJavascriptInterface(object {
            /** one note: an instrument at a MIDI pitch (the nearest recording, re-pitched), or a drum (midi ignored) */
            @JavascriptInterface fun note(name: String, midi: Int, vol: Float) { play(name, midi, vol) }
            /** the same, stopped after ms milliseconds with a short fade, so a melody doesn't smear */
            @JavascriptInterface fun note2(name: String, midi: Int, vol: Float, ms: Int) {
                val s = play(name, midi, vol)
                if (s != 0 && ms > 0) {
                    ui.postDelayed({ pool.setVolume(s, vol * 0.4f, vol * 0.4f) }, ms.toLong())
                    ui.postDelayed({ pool.setVolume(s, vol * 0.12f, vol * 0.12f) }, ms + 50L)
                    ui.postDelayed({ pool.stop(s) }, ms + 110L)
                }
            }
            /** tap to skip: the sound fades with the picture (0.3 s) */
            @JavascriptInterface fun skip() {
                Thread { for (k in 5 downTo 0) { val v = k / 5f; synchronized(streams) { for (s in streams) pool.setVolume(s, v, v) }; try { Thread.sleep(60) } catch (_: Exception) {} } }.start()
            }
            @JavascriptInterface fun stats(json: String) { Diary.write(this@IntroActivity, "opening $json") }
            @JavascriptInterface fun done() { runOnUiThread { close() } }
        }, "Kithe")
        web = w
        setContentView(w)
        Diary.write(this, "opening started · music ${if (mute) "off (silent/vibrate)" else "on"}${if (calm) " · animations off" else ""}")
        w.loadUrl("file:///android_asset/intro/intro.html?es=${if (es) 1 else 0}&calm=${if (calm) 1 else 0}")
    }

    private fun play(name: String, midi: Int, vol: Float): Int {
        if (finished) return 0
        val hit = hits[name]
        val s = if (hit != null) pool.play(hit, vol, vol, 1, 0, 1f) else {
            val set = inst[name] ?: return 0
            val (id, base) = set.minByOrNull { kotlin.math.abs(it.second - midi) } ?: return 0
            pool.play(id, vol, vol, 1, 0, Math.pow(2.0, (midi - base) / 12.0).toFloat().coerceIn(0.5f, 2f))
        }
        if (s != 0) synchronized(streams) { streams += s }
        return s
    }

    private fun close() {
        if (finished) return
        finished = true
        finish(); @Suppress("DEPRECATION") overridePendingTransition(0, android.R.anim.fade_out)
    }
    override fun onPause() { super.onPause(); if (isFinishing) web?.loadUrl("about:blank") }
    // the last notes ring out for a moment after the picture fades
    override fun onDestroy() { web?.destroy(); web = null; val p = pool; android.os.Handler(mainLooper).postDelayed({ p.release() }, 1500); super.onDestroy() }
    @Deprecated("Deprecated in Java") override fun onBackPressed() { close() }
}
