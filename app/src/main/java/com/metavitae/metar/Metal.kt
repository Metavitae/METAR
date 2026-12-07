package com.metavitae.metar

import com.metavitae.metar.engine.Hardware
import com.metavitae.metar.engine.Piece

/**
 * How each part looks, from its material and finish in the kit file:
 * base colour, gloss, metal / enamel / crystal, brushing (straight along a direction, or circular), engraved pattern.
 */
class Surface(
    val colour: FloatArray, val alpha: Float, val gloss: Float,
    val mode: Int,            // 0 metal, 1 enamel, 2 crystal
    val brush: Int,           // 0 none (mirror), 1 straight, 2 circular
    val brushDir: FloatArray, // part's own direction of the brushing (straight)
    val axis: FloatArray,     // part's own axis: the faces looking along it carry the pattern / circular brushing
    val pattern: Int,         // 0 none, 1 sunburst, 2 perlage, 3 Geneva stripes, 4 spots
    val second: FloatArray,   // spots colour
)

object Metal {
    fun base(material: String): FloatArray = when (material) {
        "brass" -> floatArrayOf(0.93f, 0.76f, 0.42f)
        "rose copper" -> floatArrayOf(0.95f, 0.63f, 0.52f)
        "polished steel" -> floatArrayOf(0.89f, 0.90f, 0.92f)
        "blackened steel" -> floatArrayOf(0.12f, 0.12f, 0.13f)
        "gunmetal" -> floatArrayOf(0.33f, 0.34f, 0.36f)
        "blued steel" -> floatArrayOf(0.13f, 0.24f, 0.66f)
        "crystal" -> floatArrayOf(0.93f, 0.97f, 1.0f)
        else -> floatArrayOf(0.80f, 0.81f, 0.83f)   // steel
    }
    private fun pattern(p: String?) = when (p) { "sunburst" -> 1; "perlage" -> 2; "cotes" -> 3; "spots" -> 4; else -> 0 }

    fun of(p: Piece): Surface {
        val f = p.finish
        val crystal = p.material == "crystal"
        val enamel = f.type == "enamel"
        val gloss = when { crystal -> 120f; enamel -> 90f; f.type == "mirror" -> 110f; f.type == "brushed" -> 46f; else -> 20f }
        val brush = if (f.type != "brushed") 0 else if (f.circular) 2 else 1
        return Surface(if (enamel) (f.colour ?: base(p.material)) else base(p.material), if (crystal) 0.24f else 1f, gloss,
            if (crystal) 2 else if (enamel) 1 else 0, brush, f.dir ?: floatArrayOf(1f, 0f, 0f), f.axis, pattern(f.pattern), f.second ?: floatArrayOf(0.07f, 0.07f, 0.07f))
    }

    /** screws: heat-blued steel heads; pins: polished steel */
    fun fastener(item: Hardware.Item?): Surface =
        if (item?.type == "pin") Surface(base("polished steel"), 1f, 110f, 0, 0, floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), 0, floatArrayOf(0f, 0f, 0f))
        else Surface(base("blued steel"), 1f, 110f, 0, 0, floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), 0, floatArrayOf(0f, 0f, 0f))
    val SLOT = Surface(floatArrayOf(0.03f, 0.03f, 0.04f), 1f, 8f, 1, 0, floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), 0, floatArrayOf(0f, 0f, 0f))
}
