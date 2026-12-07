package com.metavitae.metar

/** the metals: base colour (linear-ish 0..1), how glossy each finish is, and see-through glass */
object Metal {
    fun colour(material: String): FloatArray = when (material) {
        "brass" -> floatArrayOf(0.86f, 0.66f, 0.33f)
        "copper" -> floatArrayOf(0.84f, 0.47f, 0.32f)
        "gunmetal" -> floatArrayOf(0.33f, 0.35f, 0.38f)
        "glass" -> floatArrayOf(0.78f, 0.90f, 0.96f)
        else -> floatArrayOf(0.74f, 0.76f, 0.79f)   // steel
    }
    fun gloss(finish: String): Float = when (finish) { "polished" -> 72f; "brushed" -> 26f; else -> 9f }
    fun alpha(material: String): Float = if (material == "glass") 0.32f else 1f
    val SCREW = floatArrayOf(0.70f, 0.72f, 0.75f)
}
