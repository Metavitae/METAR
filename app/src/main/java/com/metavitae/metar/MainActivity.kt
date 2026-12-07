package com.metavitae.metar

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.metavitae.metar.engine.KitRun

/** first open: English or Spanish. Then the kit shelf. */
/** finished-model pictures, drawn once per app run */
private val portraits = java.util.concurrent.ConcurrentHashMap<String, android.graphics.Bitmap>()

class MainActivity : Activity() {
    private fun dp(v: Float) = Look.dp(this, v).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = Look.INK
        Diary.write(this, "app opened (METAR ${BuildConfig.VERSION_NAME})")
        // "Kithe presents METAR" plays at every start (not when Android rebuilds the screen)
        if (b == null) { startActivity(android.content.Intent(this, IntroActivity::class.java)); @Suppress("DEPRECATION") overridePendingTransition(0, 0) }
    }
    override fun onResume() {
        super.onResume()
        val p = Kits.prefs(this)
        val lang = p.getString("lang", null)
        if (lang == null) showLanguage() else { Words.lang = lang; showShelf() }
    }

    private fun page(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setBackgroundColor(Look.INK); setPadding(dp(24f), dp(36f), dp(24f), dp(24f))
    }
    private fun logo() = ImageView(this).apply {
        setImageResource(R.drawable.logo); adjustViewBounds = true
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18f) }
    }

    private fun showLanguage() {
        val col = page(); col.gravity = Gravity.CENTER
        col.addView(logo())
        for ((code, label) in listOf("en" to "English", "es" to "Español")) {
            col.addView(Look.button(this, label) {
                Kits.prefs(this).edit().putString("lang", code).apply(); Words.lang = code
                Diary.write(this, "language chosen: $code"); showShelf()
            }, LinearLayout.LayoutParams(dp(220f), -2).apply { topMargin = dp(14f) })
        }
        setContentView(col)
    }

    private fun showShelf() {
        val col = page()
        col.addView(logo(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = -dp(28f); bottomMargin = -dp(36f) })
        col.addView(Look.text(this, Words.kits.uppercase(), 12f, Look.BRASS_DIM).apply { letterSpacing = 0.35f; setPadding(dp(6f), dp(8f), 0, dp(10f)) })
        val prefs = Kits.prefs(this)
        col.addView(Look.rule(this), LinearLayout.LayoutParams(-1, 1))
        Kits.ORDER.forEachIndexed { i, id ->
            val bp = Kits.get(this, id)
            val run = KitRun(bp); prefs.getString(Kits.runKey(this, id), null)?.let { run.load(it) }
            val started = run.stepIndex > 0 || run.placed.isNotEmpty()
            val outer = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setOnClickListener { open(id, fresh = run.done) }
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(6f), dp(22f), dp(6f), dp(22f)) }
            val pic = ImageView(this).apply { alpha = 0f }
            outer.addView(row, LinearLayout.LayoutParams(0, -2, 1f))
            outer.addView(pic, LinearLayout.LayoutParams(dp(128f), dp(128f)))
            portraits[id]?.let { pic.setImageBitmap(it); pic.alpha = 1f } ?: Thread {
                val b = runCatching { ManualArt.portrait(bp, 384, 384) }.getOrNull() ?: return@Thread
                portraits[id] = b
                runOnUiThread { pic.setImageBitmap(b); pic.animate().alpha(1f).setDuration(420).start() }
            }.start()
            row.addView(Look.text(this, "${i + 1}", 13f, Look.BRASS_DIM).apply { letterSpacing = 0.2f })
            row.addView(Look.text(this, bp.name.of(Words.lang), 26f, Look.PAPER, serif = true))
            val status = when { run.done -> Words.built; started -> Words.resume + " · " + Words.stepOf(run.stepIndex + 1, bp.steps.size); else -> Words.start }
            row.addView(Look.text(this, "${Words.familyOf(bp.family)}  ·  ${Words.parts(bp.partCount)}", 13f, Look.BRASS_DIM).apply { letterSpacing = 0.04f })
            row.addView(Look.text(this, status, 14f, Look.BRASS).apply { letterSpacing = 0.06f; setPadding(0, dp(6f), 0, 0) })
            if (started || run.done) row.addView(Look.button(this, Words.again) { open(id, fresh = true) }.apply { textSize = 14f },
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12f) })
            col.addView(outer, LinearLayout.LayoutParams(-1, -2))
            col.addView(Look.rule(this), LinearLayout.LayoutParams(-1, 1))
        }
        col.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        col.addView(Look.text(this, Words.language, 15f, Look.BRASS_DIM).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(18f), 0, dp(6f))
            setOnClickListener {
                val n = if (Words.lang == "es") "en" else "es"
                Kits.prefs(this@MainActivity).edit().putString("lang", n).apply(); Words.lang = n
                Diary.write(this@MainActivity, "language changed: $n"); showShelf()
            }
        })
        setContentView(ScrollView(this).apply { setBackgroundColor(Look.INK); isFillViewport = true; addView(col) })
    }

    private fun open(id: String, fresh: Boolean) {
        if (fresh) Kits.prefs(this).edit().remove(Kits.runKey(this, id)).apply()
        Diary.write(this, "kit chosen: $id" + if (fresh) " (from the start)" else "")
        startActivity(Intent(this, KitActivity::class.java).putExtra("kit", id))
    }
}
