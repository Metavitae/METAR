package com.metavitae.metar.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Flat sheet parts, as a laser cutter would make them: an outline, openwork cut-outs, a thickness,
 * every edge bevelled (no raw flat edges), and bends along fold lines.
 * The sheet lies in the x-y plane, thickness along z (centred). Units mm.
 */
object Sheet {
    fun rect(w: Float, h: Float, r: Float, cx: Float = 0f, cy: Float = 0f): List<FloatArray> {
        val rr = min(r, min(w, h) / 2 - 0.01f).coerceAtLeast(0f)
        if (rr <= 0f) return listOf(floatArrayOf(cx - w / 2, cy - h / 2), floatArrayOf(cx + w / 2, cy - h / 2), floatArrayOf(cx + w / 2, cy + h / 2), floatArrayOf(cx - w / 2, cy + h / 2))
        val out = ArrayList<FloatArray>()
        val corners = listOf(floatArrayOf(w / 2 - rr, -h / 2 + rr, -90f), floatArrayOf(w / 2 - rr, h / 2 - rr, 0f), floatArrayOf(-w / 2 + rr, h / 2 - rr, 90f), floatArrayOf(-w / 2 + rr, -h / 2 + rr, 180f))
        for (c in corners) for (k in 0..6) {
            val a = Math.toRadians((c[2] + 15f * k).toDouble())
            out += floatArrayOf(cx + c[0] + rr * cos(a).toFloat(), cy + c[1] + rr * sin(a).toFloat())
        }
        return out
    }
    fun circle(r: Float, cx: Float = 0f, cy: Float = 0f, n: Int = 0): List<FloatArray> {
        val seg = if (n > 0) n else (16 + r * 3).toInt().coerceIn(16, 96)
        return (0 until seg).map { val a = 2 * PI * it / seg; floatArrayOf(cx + r * cos(a).toFloat(), cy + r * sin(a).toFloat()) }
    }

    private fun area(p: List<FloatArray>): Float { var s = 0f; for (i in p.indices) { val a = p[i]; val b = p[(i + 1) % p.size]; s += a[0] * b[1] - b[0] * a[1] }; return s / 2 }
    private fun ccw(p: List<FloatArray>) = if (area(p) < 0) p.reversed() else p
    private fun cw(p: List<FloatArray>) = if (area(p) > 0) p.reversed() else p

    /** move every corner of a closed outline sideways by d (d > 0 = outward for a counter-clockwise outline) */
    fun offset(p: List<FloatArray>, d: Float): List<FloatArray> {
        val n = p.size
        return List(n) { i ->
            val a = p[(i + n - 1) % n]; val b = p[i]; val c = p[(i + 1) % n]
            fun nrm(x: Float, y: Float): FloatArray { val l = sqrt(x * x + y * y).coerceAtLeast(1e-6f); return floatArrayOf(y / l, -x / l) }
            val n1 = nrm(b[0] - a[0], b[1] - a[1]); val n2 = nrm(c[0] - b[0], c[1] - b[1])
            var mx = n1[0] + n2[0]; var my = n1[1] + n2[1]; val ml = sqrt(mx * mx + my * my)
            if (ml < 1e-4f) { mx = n1[0]; my = n1[1] } else { mx /= ml; my /= ml }
            val cosHalf = (mx * n1[0] + my * n1[1]).coerceAtLeast(0.5f)
            floatArrayOf(b[0] + mx * d / cosHalf, b[1] + my * d / cosHalf)
        }
    }

    /** the cap of a sheet with holes: holes are bridged into the outline, then cut into triangles */
    fun triangulate(outer0: List<FloatArray>, holes0: List<List<FloatArray>>): List<Triple<FloatArray, FloatArray, FloatArray>> {
        var poly = ccw(outer0).toMutableList()
        val holes = holes0.map { cw(it) }.sortedByDescending { h -> h.maxOf { it[0] } }
        for (h in holes) {
            val hi = h.indices.maxByOrNull { h[it][0] }!!; val hp = h[hi]
            // the nearest outline corner the hole's right-most corner can see
            val order = poly.indices.filter { poly[it][0] >= hp[0] - 1e-4f }.sortedBy { dist2(poly[it], hp) } + poly.indices.sortedBy { dist2(poly[it], hp) }
            var oi = order.first()
            for (cand in order) {
                val op = poly[cand]
                if (!crossesAny(hp, op, poly) && holes.none { crossesAny(hp, op, it) }) { oi = cand; break }
            }
            val merged = ArrayList<FloatArray>()
            for (k in 0..oi) merged += poly[k]
            for (k in 0..h.size) merged += h[(hi + k) % h.size]
            merged += poly[oi]
            for (k in oi + 1 until poly.size) merged += poly[k]
            poly = merged
        }
        return Shapes.earClip(poly)
    }
    private fun dist2(a: FloatArray, b: FloatArray) = (a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1])
    private fun crossesAny(p: FloatArray, q: FloatArray, poly: List<FloatArray>): Boolean {
        for (i in poly.indices) {
            val a = poly[i]; val b = poly[(i + 1) % poly.size]
            if (same(a, p) || same(a, q) || same(b, p) || same(b, q)) continue
            if (segs(p, q, a, b)) return true
        }
        return false
    }
    private fun same(a: FloatArray, b: FloatArray) = abs(a[0] - b[0]) < 1e-5f && abs(a[1] - b[1]) < 1e-5f
    private fun segs(p: FloatArray, q: FloatArray, a: FloatArray, b: FloatArray): Boolean {
        fun o(x: FloatArray, y: FloatArray, z: FloatArray) = (y[0] - x[0]) * (z[1] - x[1]) - (y[1] - x[1]) * (z[0] - x[0])
        val d1 = o(a, b, p); val d2 = o(a, b, q); val d3 = o(p, q, a); val d4 = o(p, q, b)
        return ((d1 > 0) != (d2 > 0)) && ((d3 > 0) != (d4 > 0))
    }

    /** one flat piece of sheet with bevelled edges */
    fun slab(m: Shapes.Mesh, outer0: List<FloatArray>, holes0: List<List<FloatArray>>, t: Float, bevel0: Float) {
        val outer = ccw(outer0); val holes = holes0.map { ccw(it) }
        val b = min(bevel0, t * 0.4f).coerceAtLeast(0f)
        val z = t / 2; val zi = z - b
        // caps: the outline pulled in by the bevel, the holes pushed out by it
        val capO = if (b > 0) offset(outer, -b) else outer
        val capH = holes.map { if (b > 0) offset(it, b) else it }
        for ((p, q, r) in triangulate(capO, capH)) {
            m.flat(floatArrayOf(p[0], p[1], z), floatArrayOf(q[0], q[1], z), floatArrayOf(r[0], r[1], z), floatArrayOf(0f, 0f, 1f))
            m.flat(floatArrayOf(p[0], p[1], -z), floatArrayOf(q[0], q[1], -z), floatArrayOf(r[0], r[1], -z), floatArrayOf(0f, 0f, -1f))
        }
        // walls and bevels: the outline faces outward, each hole's wall faces into the hole
        fun ring(edge: List<FloatArray>, cap: List<FloatArray>, outward: Float) {
            for (i in edge.indices) {
                val a = edge[i]; val c = edge[(i + 1) % edge.size]; val ca = cap[i]; val cc = cap[(i + 1) % cap.size]
                val nx = (c[1] - a[1]) * outward; val ny = -(c[0] - a[0]) * outward
                val side = floatArrayOf(nx, ny, 0f)
                m.quad(floatArrayOf(a[0], a[1], -zi), floatArrayOf(c[0], c[1], -zi), floatArrayOf(c[0], c[1], zi), floatArrayOf(a[0], a[1], zi), side)
                if (b > 0) {
                    val l = sqrt(nx * nx + ny * ny).coerceAtLeast(1e-6f)
                    m.quad(floatArrayOf(a[0], a[1], zi), floatArrayOf(c[0], c[1], zi), floatArrayOf(cc[0], cc[1], z), floatArrayOf(ca[0], ca[1], z), floatArrayOf(nx / l, ny / l, 1f))
                    m.quad(floatArrayOf(a[0], a[1], -zi), floatArrayOf(c[0], c[1], -zi), floatArrayOf(cc[0], cc[1], -z), floatArrayOf(ca[0], ca[1], -z), floatArrayOf(nx / l, ny / l, -1f))
                }
            }
        }
        ring(outer, capO, 1f)
        for ((k, h) in holes.withIndex()) ring(h, capH[k], -1f)
    }

    /** a fold: the part of the sheet to the LEFT of the line a->b turns about that line by deg */
    class Fold(val a: FloatArray, val b: FloatArray, val deg: Float)

    fun build(outline: List<FloatArray>, cutouts: List<List<FloatArray>>, t: Float, bevel: Float, folds: List<Fold>): FloatArray {
        val m = Shapes.Mesh()
        if (folds.isEmpty()) { slab(m, outline, cutouts, t, bevel); return m.out() }
        // cut the sheet into regions along the fold lines; each region bends rigidly about its own line
        var regions = listOf(ccw(outline) to -1)
        for ((fi, f) in folds.withIndex()) {
            val next = ArrayList<Pair<List<FloatArray>, Int>>()
            for ((poly, owner) in regions) {
                for (piece in pieces(poly, f.a, f.b, true)) next += piece to fi
                for (piece in pieces(poly, f.a, f.b, false)) next += piece to owner
            }
            regions = next
        }
        for ((poly, owner) in regions) {
            val holes = cutouts.filter { h -> h.all { inside(it, poly) } }
            val sub = Shapes.Mesh(); slab(sub, poly, holes, t, bevel)
            val arr = sub.out()
            if (owner >= 0) {
                val f = folds[owner]
                val rot = Mat4.about(floatArrayOf(f.a[0], f.a[1], 0f), floatArrayOf(f.b[0] - f.a[0], f.b[1] - f.a[1], 0f), f.deg)
                var i = 0
                while (i < arr.size) {
                    val p = Mat4.point(rot, arr[i], arr[i + 1], arr[i + 2])
                    val nx = rot[0] * arr[i + 3] + rot[4] * arr[i + 4] + rot[8] * arr[i + 5]
                    val ny = rot[1] * arr[i + 3] + rot[5] * arr[i + 4] + rot[9] * arr[i + 5]
                    val nz = rot[2] * arr[i + 3] + rot[6] * arr[i + 4] + rot[10] * arr[i + 5]
                    arr[i] = p[0]; arr[i + 1] = p[1]; arr[i + 2] = p[2]; arr[i + 3] = nx; arr[i + 4] = ny; arr[i + 5] = nz
                    i += 6
                }
            }
            for (i in arr.indices step 6) m.v(arr[i], arr[i + 1], arr[i + 2], arr[i + 3], arr[i + 4], arr[i + 5])
        }
        return m.out()
    }
    private fun side(p: FloatArray, a: FloatArray, b: FloatArray) = (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0])
    /** keep the part of a polygon on one side of the line through a, b (Sutherland-Hodgman) */
    fun clip(poly: List<FloatArray>, a: FloatArray, b: FloatArray, left: Boolean): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        fun keep(p: FloatArray) = if (left) side(p, a, b) >= 0 else side(p, a, b) <= 0
        for (i in poly.indices) {
            val p = poly[i]; val q = poly[(i + 1) % poly.size]
            val kp = keep(p); val kq = keep(q)
            if (kp) out += p
            if (kp != kq) {
                val sp = side(p, a, b); val sq = side(q, a, b); val t = sp / (sp - sq)
                out += floatArrayOf(p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t)
            }
        }
        return out
    }
    /**
     * The part of a polygon on one side of a line, as separate pieces: a line across three leg strips leaves three
     * strips, not one shape glued along the line (plain clipping would bridge them).
     */
    fun pieces(poly: List<FloatArray>, a: FloatArray, b: FloatArray, left: Boolean): List<List<FloatArray>> {
        val eps = 1e-4f
        fun sd(p: FloatArray) = side(p, a, b).let { if (left) it else -it }
        val n = poly.size
        var crossings = 0
        for (i in 0 until n) { val s1 = sd(poly[i]); val s2 = sd(poly[(i + 1) % n]); if ((s1 > eps && s2 < -eps) || (s1 < -eps && s2 > eps)) crossings++ }
        if (crossings <= 2) return listOf(clean(clip(poly, a, b, left))).filter { it.size >= 3 }
        // walk the outline with the crossing points inserted; pair crossings along the line; jump across each pair
        val dx = b[0] - a[0]; val dy = b[1] - a[1]
        class V(val p: FloatArray, val cross: Boolean) { var partner = -1 }
        val vs = ArrayList<V>()
        for (i in 0 until n) {
            val p = poly[i]; val q = poly[(i + 1) % n]; val sp = sd(p); val sq = sd(q)
            vs += V(p, false)
            if ((sp > eps && sq < -eps) || (sp < -eps && sq > eps)) { val t = sp / (sp - sq); vs += V(floatArrayOf(p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t), true) }
        }
        val crossIdx = vs.indices.filter { vs[it].cross }.sortedBy { vs[it].p[0] * dx + vs[it].p[1] * dy }
        for (k in 0 until crossIdx.size - 1 step 2) { vs[crossIdx[k]].partner = crossIdx[k + 1]; vs[crossIdx[k + 1]].partner = crossIdx[k] }
        val used = BooleanArray(vs.size); val out = ArrayList<List<FloatArray>>()
        for (start in vs.indices) {
            if (used[start] || vs[start].cross || sd(vs[start].p) <= eps) continue
            val piece = ArrayList<FloatArray>(); var i = start; var guard = 0
            while (guard++ < vs.size * 2) {
                if (used[i] && i == start) break
                used[i] = true; piece += vs[i].p
                val nx = (i + 1) % vs.size
                if (vs[nx].cross) { used[nx] = true; piece += vs[nx].p; val pt = vs[nx].partner; if (pt < 0) break; used[pt] = true; piece += vs[pt].p; i = (pt + 1) % vs.size }
                else i = nx
                if (i == start) break
            }
            val c = clean(piece); if (c.size >= 3) out += c
        }
        return out
    }
    /** drop repeated and in-line points (clipping at a corner makes them; they confuse triangulation) */
    private fun clean(p: List<FloatArray>): List<FloatArray> {
        val o = ArrayList<FloatArray>()
        for (q in p) if (o.isEmpty() || abs(o.last()[0] - q[0]) + abs(o.last()[1] - q[1]) > 1e-4f) o += q
        while (o.size > 1 && abs(o.first()[0] - o.last()[0]) + abs(o.first()[1] - o.last()[1]) <= 1e-4f) o.removeAt(o.size - 1)
        var changed = true
        while (changed && o.size > 3) {
            changed = false
            for (i in o.indices) {
                val p0 = o[(i + o.size - 1) % o.size]; val p1 = o[i]; val p2 = o[(i + 1) % o.size]
                if (abs((p1[0] - p0[0]) * (p2[1] - p0[1]) - (p1[1] - p0[1]) * (p2[0] - p0[0])) < 1e-5f) { o.removeAt(i); changed = true; break }
            }
        }
        return o
    }
    private fun inside(p: FloatArray, poly: List<FloatArray>): Boolean {
        var c = false; var j = poly.size - 1
        for (i in poly.indices) {
            val a = poly[i]; val b = poly[j]
            if ((a[1] > p[1]) != (b[1] > p[1]) && p[0] < (b[0] - a[0]) * (p[1] - a[1]) / (b[1] - a[1]) + a[0]) c = !c
            j = i
        }
        return c
    }
}
