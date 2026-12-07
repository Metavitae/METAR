package com.metavitae.metar

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.metavitae.metar.engine.Blueprint
import com.metavitae.metar.engine.Fix
import com.metavitae.metar.engine.Mat4
import com.metavitae.metar.engine.Shapes
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The manual page for one step, drawn from the blueprint alone (nothing hand-drawn):
 * earlier steps in pale paper grey, this step's parts in their metal, its screws dark with a turning arrow.
 * No hints beyond what a printed manual would show.
 */
object ManualArt {
    private class Tri(val xs: FloatArray, val ys: FloatArray, val depth: Float, val colour: Int)

    fun page(bp: Blueprint, stepIndex: Int, lang: String): Bitmap {
        val W = 1000; val H = 720
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(Color.rgb(240, 232, 214))
        val step = bp.steps[stepIndex]
        val yaw = Math.toRadians(step.viewYaw.toDouble()); val pitch = Math.toRadians(step.viewPitch.toDouble())
        // d: from the model toward the eye; r, u: the page's right and up
        val d = floatArrayOf((sin(yaw) * cos(pitch)).toFloat(), sin(pitch).toFloat(), (cos(yaw) * cos(pitch)).toFloat())
        val r = norm(floatArrayOf(d[2], 0f, -d[0]))
        val u = cross(d, r)
        val tris = ArrayList<Tri>()
        val L = norm(floatArrayOf(0.4f, 0.9f, 0.5f))

        fun add(mesh: FloatArray, m: FloatArray, base: FloatArray, pale: Boolean) {
            var i = 0
            while (i + 17 < mesh.size) {
                val xs = FloatArray(3); val ys = FloatArray(3); var dep = 0f
                var nx = 0f; var ny = 0f; var nz = 0f
                for (k in 0 until 3) {
                    val o = i + k * 6
                    val p = Mat4.point(m, mesh[o], mesh[o + 1], mesh[o + 2])
                    xs[k] = p[0] * r[0] + p[1] * r[1] + p[2] * r[2]
                    ys[k] = p[0] * u[0] + p[1] * u[1] + p[2] * u[2]
                    dep += p[0] * d[0] + p[1] * d[1] + p[2] * d[2]
                    nx += m[0] * mesh[o + 3] + m[4] * mesh[o + 4] + m[8] * mesh[o + 5]
                    ny += m[1] * mesh[o + 3] + m[5] * mesh[o + 4] + m[9] * mesh[o + 5]
                    nz += m[2] * mesh[o + 3] + m[6] * mesh[o + 4] + m[10] * mesh[o + 5]
                }
                i += 18
                val n = norm(floatArrayOf(nx, ny, nz))
                val facing = n[0] * d[0] + n[1] * d[1] + n[2] * d[2]
                if (facing < 0f) continue
                val lit = 0.55f + 0.45f * max(0f, n[0] * L[0] + n[1] * L[1] + n[2] * L[2])
                val col = if (pale) {
                    val g = (200 + 40 * lit).toInt().coerceIn(0, 255); Color.rgb(g - 6, g - 8, g - 14)
                } else Color.rgb((base[0] * 255 * lit).toInt().coerceIn(0, 255), (base[1] * 255 * lit).toInt().coerceIn(0, 255), (base[2] * 255 * lit).toInt().coerceIn(0, 255))
                tris += Tri(xs, ys, dep / 3f, col)
            }
        }

        // whole model fits the page the same way on every step, so the steps line up
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        val fastMesh = HashMap<String, FloatArray>()
        fun fastener(id: String): FloatArray? = fastMesh.getOrPut(id) {
            val it = bp.hardware.items[id] ?: return null
            if (it.type == "pin") Shapes.pin(it.diameter, it.length) else Shapes.screw(it.headD, it.headK, it.slotN, it.slotT, 2f, it.length).first
        }
        for ((si, s) in bp.steps.withIndex()) {
            if (si > stepIndex) break
            for (pl in s.place) {
                val piece = bp.byId.getValue(pl.part)
                val mesh = Shapes.build(piece.shape, piece.thickness)
                val m = Mat4.placed(pl, bp.tabs[pl.part], 1f)
                add(mesh, m, Metal.of(piece).colour, pale = si < stepIndex)
            }
            for (f in s.fixes) if (f is Fix.Screw) fastener(f.fastener)?.let { add(it, screwMatrix(f, 0f), if (si < stepIndex) floatArrayOf(0.8f, 0.8f, 0.8f) else floatArrayOf(0.13f, 0.24f, 0.66f), pale = si < stepIndex) }
        }
        for (s in bp.steps) for (pl in s.place) {
            val m = Mat4.placed(pl, bp.tabs[pl.part], 1f)
            val pc = bp.byId.getValue(pl.part); val mesh = Shapes.build(pc.shape, pc.thickness)
            var i = 0
            while (i < mesh.size) {
                val p = Mat4.point(m, mesh[i], mesh[i + 1], mesh[i + 2]); i += 6
                val x = p[0] * r[0] + p[1] * r[1] + p[2] * r[2]; val y = p[0] * u[0] + p[1] * u[1] + p[2] * u[2]
                minX = min(minX, x); maxX = max(maxX, x); minY = min(minY, y); maxY = max(maxY, y)
            }
        }
        val top = 92f; val bottom = 92f
        val sc = min((W - 120f) / (maxX - minX), (H - top - bottom) / (maxY - minY))
        val ox = W / 2f - (minX + maxX) / 2f * sc; val oy = top + (H - top - bottom) / 2f + (minY + maxY) / 2f * sc
        tris.sortBy { it.depth }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG); val path = Path()
        paint.strokeWidth = 1.2f; paint.strokeJoin = Paint.Join.ROUND
        for (t in tris) {
            path.reset()
            path.moveTo(ox + t.xs[0] * sc, oy - t.ys[0] * sc); path.lineTo(ox + t.xs[1] * sc, oy - t.ys[1] * sc); path.lineTo(ox + t.xs[2] * sc, oy - t.ys[2] * sc); path.close()
            paint.color = t.colour; paint.style = Paint.Style.FILL_AND_STROKE; c.drawPath(path, paint)
        }

        // turning arrows by this step's screws and tabs
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(60, 48, 36); style = Paint.Style.STROKE; strokeWidth = 4f; strokeCap = Paint.Cap.ROUND }
        for (f in step.fixes) {
            val p = when (f) { is Fix.Screw -> f.pos; is Fix.Tab -> tipOf(bp, f) }
            val x = ox + (p[0] * r[0] + p[1] * r[1] + p[2] * r[2]) * sc; val y = oy - (p[0] * u[0] + p[1] * u[1] + p[2] * u[2]) * sc
            val rr = 26f
            c.drawArc(RectF(x - rr, y - rr - 30, x + rr, y + rr - 30), 200f, 250f, false, ink)
            val a = Math.toRadians(90.0); val hx = x + (rr * cos(a)).toFloat(); val hy = y - 30 + (rr * sin(a)).toFloat()
            c.drawLine(hx, hy, hx - 10, hy - 8, ink); c.drawLine(hx, hy, hx - 12, hy + 6, ink)
        }

        // the words: step number, what goes in, what gets fixed
        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(60, 48, 36); textSize = 44f; typeface = Look.SERIF }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(96, 80, 60); textSize = 30f; typeface = Look.SANS }
        val lastLang = Words.lang; Words.lang = lang
        c.drawText(Words.stepOf(stepIndex + 1, bp.steps.size), 40f, 62f, title)
        val names = step.place.groupBy { bp.byId.getValue(it.part).name.of(lang) }.map { (n, l) -> if (l.size > 1) "${l.size} × $n" else n }
        c.drawText(Words.place + ": " + names.joinToString(", "), 40f, H - 52f, small)
        val screws = step.fixes.count { it is Fix.Screw }; val tabs = step.fixes.count { it is Fix.Tab && it.slide == null }; val presses = step.fixes.count { it is Fix.Tab && it.slide != null }
        val fixLine = listOfNotNull(if (step.joints.isNotEmpty()) Words.snaps(step.joints.size) else null, if (presses > 0) Words.presses(presses) else null,
            if (tabs > 0) Words.tabs(tabs) else null, if (screws > 0) Words.screws(screws) else null).joinToString(" · ")
        if (fixLine.isNotEmpty()) c.drawText(fixLine, 40f, H - 14f, small)
        Words.lang = lastLang
        return bmp
    }

    /** the finished model, in its metals, on a clear background: the picture beside each kit on the shelf */
    fun portrait(bp: Blueprint, W: Int, H: Int): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val yaw = Math.toRadians(32.0); val pitch = Math.toRadians(20.0)
        val d = floatArrayOf((sin(yaw) * cos(pitch)).toFloat(), sin(pitch).toFloat(), (cos(yaw) * cos(pitch)).toFloat())
        val r = norm(floatArrayOf(d[2], 0f, -d[0])); val u = cross(d, r)
        val L = norm(floatArrayOf(-0.35f, 0.9f, 0.55f))
        val tris = ArrayList<Tri>()
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (pc in bp.pieces) {
            val m = Mat4.placed(bp.placementOf.getValue(pc.id), bp.tabs[pc.id], 1f)
            val mesh = Shapes.build(pc.shape, pc.thickness); val base = Metal.of(pc).colour
            var i = 0
            while (i + 17 < mesh.size) {
                val xs = FloatArray(3); val ys = FloatArray(3); var dep = 0f; var nx = 0f; var ny = 0f; var nz = 0f
                for (k in 0 until 3) {
                    val o = i + k * 6
                    val p = Mat4.point(m, mesh[o], mesh[o + 1], mesh[o + 2])
                    xs[k] = p[0] * r[0] + p[1] * r[1] + p[2] * r[2]; ys[k] = p[0] * u[0] + p[1] * u[1] + p[2] * u[2]
                    dep += p[0] * d[0] + p[1] * d[1] + p[2] * d[2]
                    minX = min(minX, xs[k]); maxX = max(maxX, xs[k]); minY = min(minY, ys[k]); maxY = max(maxY, ys[k])
                    nx += m[0] * mesh[o + 3] + m[4] * mesh[o + 4] + m[8] * mesh[o + 5]
                    ny += m[1] * mesh[o + 3] + m[5] * mesh[o + 4] + m[9] * mesh[o + 5]
                    nz += m[2] * mesh[o + 3] + m[6] * mesh[o + 4] + m[10] * mesh[o + 5]
                }
                i += 18
                val n = norm(floatArrayOf(nx, ny, nz))
                if (n[0] * d[0] + n[1] * d[1] + n[2] * d[2] < 0f) continue
                // soft studio light plus a bright rim where the surface turns away: reads as polished metal
                val lam = max(0f, n[0] * L[0] + n[1] * L[1] + n[2] * L[2])
                val rim = (1f - (n[0] * d[0] + n[1] * d[1] + n[2] * d[2])).let { it * it * it }
                val lit = 0.32f + 0.78f * lam
                fun ch(v: Float) = ((v * lit + 0.35f * rim) * 255).toInt().coerceIn(0, 255)
                tris += Tri(xs, ys, dep / 3f, Color.rgb(ch(base[0]), ch(base[1]), ch(base[2])))
            }
        }
        val pad = 0.08f * W
        val sc = min((W - 2 * pad) / (maxX - minX), (H - 2 * pad) / (maxY - minY))
        val ox = W / 2f - (minX + maxX) / 2f * sc; val oy = H / 2f + (minY + maxY) / 2f * sc
        // a soft shadow ellipse under the model
        val sh = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = android.graphics.RadialGradient(W / 2f, oy - minY * sc, W * 0.4f, Color.argb(110, 0, 0, 0), Color.TRANSPARENT, android.graphics.Shader.TileMode.CLAMP) }
        c.save(); c.scale(1f, 0.22f, W / 2f, oy - minY * sc); c.drawCircle(W / 2f, oy - minY * sc, W * 0.4f, sh); c.restore()
        tris.sortBy { it.depth }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 0.8f; strokeJoin = Paint.Join.ROUND; style = Paint.Style.FILL_AND_STROKE }
        val path = Path()
        for (t in tris) {
            path.reset()
            path.moveTo(ox + t.xs[0] * sc, oy - t.ys[0] * sc); path.lineTo(ox + t.xs[1] * sc, oy - t.ys[1] * sc); path.lineTo(ox + t.xs[2] * sc, oy - t.ys[2] * sc); path.close()
            paint.color = t.colour; c.drawPath(path, paint)
        }
        return bmp
    }

    /** where a tab's free end ends up, for its arrow */
    private fun tipOf(bp: Blueprint, t: Fix.Tab): FloatArray {
        val pl = bp.placementOf.getValue(t.part)
        val pc = bp.byId.getValue(t.part); val mesh = Shapes.build(pc.shape, pc.thickness); val m = Mat4.placed(pl, t, 1f)
        var sx = 0f; var sy = 0f; var sz = 0f; var n = 0
        var i = 0; while (i < mesh.size) { val p = Mat4.point(m, mesh[i], mesh[i + 1], mesh[i + 2]); sx += p[0]; sy += p[1]; sz += p[2]; n++; i += 6 }
        return floatArrayOf(sx / n, sy / n, sz / n)
    }

    /** a screw: stands along its direction, raised and turned while still loose (loose 1 = fully out) */
    fun screwMatrix(f: Fix.Screw, loose: Float): FloatArray {
        val d = norm(f.dir)
        val ax = floatArrayOf(d[2], 0f, -d[0])   // up × dir
        val dot = d[1].coerceIn(-1f, 1f)
        val tilt = Math.toDegrees(kotlin.math.acos(dot.toDouble())).toFloat()
        val align = if (sqrt(ax[0] * ax[0] + ax[2] * ax[2]) < 1e-5f) (if (dot < 0) Mat4.rotate(180f, 1f, 0f, 0f) else Mat4.identity()) else Mat4.rotate(tilt, ax[0], 0f, ax[2])
        val lift = 5f * loose
        return Mat4.mul(Mat4.translate(f.pos[0] + d[0] * lift, f.pos[1] + d[1] * lift, f.pos[2] + d[2] * lift), Mat4.mul(align, Mat4.rotate(loose * 900f, 0f, 1f, 0f)))
    }

    private fun norm(v: FloatArray): FloatArray { val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).coerceAtLeast(1e-9f); return floatArrayOf(v[0] / l, v[1] / l, v[2] / l) }
    private fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
}
