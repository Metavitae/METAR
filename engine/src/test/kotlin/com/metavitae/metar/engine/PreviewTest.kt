package com.metavitae.metar.engine

import org.junit.Test
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Renders every finished kit from three sides into engine/build/previews (a design check without a phone). */
class PreviewTest {
    private val hw = Hardware.parse(javaClass.classLoader.getResource("hardware.json")!!.readText())
    private fun col(m: String, p: Piece): FloatArray = p.finish.colour ?: when (m) {
        "brass" -> floatArrayOf(0.93f, 0.76f, 0.42f); "rose copper" -> floatArrayOf(0.95f, 0.63f, 0.52f)
        "polished steel" -> floatArrayOf(0.85f, 0.86f, 0.9f); "blackened steel" -> floatArrayOf(0.2f, 0.2f, 0.22f)
        "gunmetal" -> floatArrayOf(0.38f, 0.39f, 0.42f); "blued steel" -> floatArrayOf(0.2f, 0.32f, 0.7f)
        "crystal" -> floatArrayOf(0.75f, 0.88f, 0.95f); else -> floatArrayOf(0.8f, 0.8f, 0.82f)
    }

    @Test fun renderPreviews() {
        val out = File("build/previews").apply { mkdirs() }
        for (id in listOf("windmill", "ladybug", "lighthouse", "skylark", "eagle")) {
            val bp = Blueprint.parse(javaClass.classLoader.getResource("kits/$id.json")!!.readText(), hw)
            class Tri(val p: Array<FloatArray>, val c: FloatArray)
            val tris = ArrayList<Tri>()
            for (pc in bp.pieces) {
                val m = Mat4.placed(bp.placementOf.getValue(pc.id), bp.tabs[pc.id], 1f)
                val mesh = Shapes.build(pc.shape, pc.thickness); val c = col(pc.material, pc)
                var i = 0
                while (i < mesh.size) { tris += Tri(Array(3) { k -> Mat4.point(m, mesh[i + k * 6], mesh[i + k * 6 + 1], mesh[i + k * 6 + 2]) }, c); i += 18 }
            }
            for ((name, yaw, pitch) in listOf(Triple("front", 30.0, 22.0), Triple("side", 100.0, 12.0), Triple("top", 20.0, 65.0))) {
                val W = 1000; val img = BufferedImage(W, W, BufferedImage.TYPE_INT_RGB); val g = img.createGraphics()
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g.color = Color(236, 232, 224); g.fillRect(0, 0, W, W)
                val cy = cos(Math.toRadians(yaw)); val sy = sin(Math.toRadians(yaw)); val cp = cos(Math.toRadians(pitch)); val sp = sin(Math.toRadians(pitch))
                fun view(v: FloatArray): DoubleArray { val x = v[0] * cy - v[2] * sy; val z = v[0] * sy + v[2] * cy; val y = v[1] * cp - z * sp; val d = v[1] * sp + z * cp; return doubleArrayOf(x, y, d) }
                val pv = tris.map { t -> t to t.p.map { view(it) } }
                val xs = pv.flatMap { it.second.map { v -> v[0] } }; val ys = pv.flatMap { it.second.map { v -> v[1] } }
                val span = maxOf(xs.max() - xs.min(), ys.max() - ys.min()); val s = W * 0.86 / span
                val ox = W / 2 - (xs.max() + xs.min()) / 2 * s; val oy = W / 2 + (ys.max() + ys.min()) / 2 * s
                val L = doubleArrayOf(-0.4, 0.8, 0.45).let { l -> val n = sqrt(l.sumOf { it * it }); l.map { it / n } }
                for ((t, v) in pv.sortedBy { (_, v) -> v.sumOf { it[2] } }) {
                    val a = v[0]; val b = v[1]; val c = v[2]
                    val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]; val wx = c[0] - a[0]; val wy = c[1] - a[1]; val wz = c[2] - a[2]
                    var nx = uy * wz - uz * wy; var ny = uz * wx - ux * wz; var nz = ux * wy - uy * wx
                    val nl = sqrt(nx * nx + ny * ny + nz * nz); if (nl < 1e-9) continue; nx /= nl; ny /= nl; nz /= nl
                    val lam = 0.35 + 0.65 * abs(nx * L[0] + ny * L[1] + nz * L[2])
                    g.color = Color((t.c[0] * lam).coerceIn(0.0, 1.0).toFloat(), (t.c[1] * lam).coerceIn(0.0, 1.0).toFloat(), (t.c[2] * lam).coerceIn(0.0, 1.0).toFloat())
                    g.fillPolygon(intArrayOf((ox + a[0] * s).toInt(), (ox + b[0] * s).toInt(), (ox + c[0] * s).toInt()), intArrayOf((oy - a[1] * s).toInt(), (oy - b[1] * s).toInt(), (oy - c[1] * s).toInt()), 3)
                }
                g.dispose(); ImageIO.write(img, "png", File(out, "$id-$name.png"))
            }
        }
    }
}
