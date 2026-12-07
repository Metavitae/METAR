package com.metavitae.metar

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView

/** the METAR look: near-black, brass, a quiet serif */
object Look {
    val INK = Color.rgb(21, 18, 15)
    val CARD = Color.argb(232, 28, 25, 21)
    val BRASS = Color.rgb(222, 190, 120)
    val BRASS_DIM = Color.rgb(170, 140, 90)
    val PAPER = Color.rgb(240, 232, 214)
    /** names: a refined serif; all other text: a clean light sans */
    val SERIF: Typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
    val SANS: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)

    fun dp(c: Context, v: Float) = v * c.resources.displayMetrics.density
    fun rounded(c: Context, fill: Int, r: Float = 18f, stroke: Int = 0) = GradientDrawable().apply {
        setColor(fill); cornerRadius = dp(c, r); if (stroke != 0) setStroke(dp(c, 1f).toInt(), stroke)
    }
    fun text(c: Context, s: String, size: Float = 17f, col: Int = PAPER, serif: Boolean = false) = TextView(c).apply {
        text = s; textSize = size; setTextColor(col); typeface = if (serif) SERIF else SANS; setLineSpacing(0f, 1.2f)
    }
    /** a hairline brass rule */
    fun rule(c: Context) = android.view.View(c).apply { setBackgroundColor(Color.argb(150, 222, 190, 120)) }
    /** a quiet pill button: brass outline, brass text */
    fun button(c: Context, s: String, filled: Boolean = false, onTap: () -> Unit) = TextView(c).apply {
        text = s; textSize = 16f; typeface = SANS; gravity = Gravity.CENTER
        letterSpacing = 0.04f
        setTextColor(if (filled) INK else BRASS)
        background = rounded(c, if (filled) BRASS else Color.argb(200, 21, 18, 15), 26f, BRASS).also { it.setStroke(1, BRASS) }
        val ph = dp(c, 22f).toInt(); val pv = dp(c, 12f).toInt(); setPadding(ph, pv, ph, pv)
        setOnClickListener { onTap() }
    }
}
