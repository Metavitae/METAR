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
class MainActivity : Activity() {
    private fun dp(v: Float) = Look.dp(this, v).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = Look.INK
        Diary.write(this, "app opened (METAR ${BuildConfig.VERSION_NAME})")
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
        col.addView(logo())
        col.addView(Look.text(this, Words.kits.uppercase(), 13f, Look.BRASS_DIM).apply { letterSpacing = 0.3f; setPadding(dp(4f), 0, 0, dp(8f)) })
        val prefs = Kits.prefs(this)
        Kits.ORDER.forEachIndexed { i, id ->
            val bp = Kits.get(this, id)
            val run = KitRun(bp); prefs.getString("run_$id", null)?.let { run.load(it) }
            val started = run.stepIndex > 0 || run.placed.isNotEmpty()
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Look.rounded(this@MainActivity, Color.rgb(32, 28, 24), 16f, Color.argb(90, 222, 190, 120))
                setPadding(dp(18f), dp(14f), dp(18f), dp(14f))
                setOnClickListener { open(id, fresh = run.done) }
            }
            card.addView(Look.text(this, "${i + 1}  ·  ${bp.name.of(Words.lang)}", 22f, Look.PAPER))
            val status = when { run.done -> Words.built; started -> Words.resume + " · " + Words.stepOf(run.stepIndex + 1, bp.steps.size); else -> Words.start }
            card.addView(Look.text(this, "${Words.familyOf(bp.family)} · ${Words.parts(bp.partCount)} · $status", 14f, Look.BRASS_DIM))
            if (started && !run.done) card.addView(Look.text(this, Words.again, 14f, Look.BRASS).apply {
                setPadding(0, dp(8f), 0, 0); setOnClickListener { open(id, fresh = true) }
            })
            col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12f) })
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
        if (fresh) Kits.prefs(this).edit().remove("run_$id").apply()
        Diary.write(this, "kit chosen: $id" + if (fresh) " (from the start)" else "")
        startActivity(Intent(this, KitActivity::class.java).putExtra("kit", id))
    }
}
