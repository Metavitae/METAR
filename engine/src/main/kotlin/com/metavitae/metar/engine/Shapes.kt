package com.metavitae.metar.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Parts are made from code, never from 3D files. Every mesh is a list of triangles,
 * 6 floats per corner: position (mm) then normal. The app draws them two-sided, so winding does not matter.
 *
 * box     w h d            y from 0 to h, centred on x and z
 * cyl     r [r2] h [seg] [inner]   along y from 0 to h; r2 = top radius (cone), inner = hollow tube
 * extrude points [[x,y]..] t       a flat cut-out in the x-y plane, t thick along z (centred)
 * dome    rx ry rz [side]  half egg standing on y = 0; side -1 / 1 keeps only the x<0 / x>0 half (wing cases)
 * ball    r               a full ball centred on the origin
 * gear    r teeth t [hole] a toothed wheel in the x-y plane, t thick along z
 */
object Shapes {
    class Mesh { var a = FloatArray(1024); var n = 0
        fun v(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float) {
            if (n + 6 > a.size) a = a.copyOf(a.size * 2)
            a[n++] = x; a[n++] = y; a[n++] = z; a[n++] = nx; a[n++] = ny; a[n++] = nz
        }
        /** a flat triangle; normal from the corners, turned to face along the hint */
        fun flat(p: FloatArray, q: FloatArray, r: FloatArray, hint: FloatArray? = null) {
            val ux = q[0] - p[0]; val uy = q[1] - p[1]; val uz = q[2] - p[2]
            val wx = r[0] - p[0]; val wy = r[1] - p[1]; val wz = r[2] - p[2]
            var nx = uy * wz - uz * wy; var ny = uz * wx - ux * wz; var nz = ux * wy - uy * wx
            val l = sqrt(nx * nx + ny * ny + nz * nz); if (l < 1e-9f) return
            nx /= l; ny /= l; nz /= l
            if (hint != null && nx * hint[0] + ny * hint[1] + nz * hint[2] < 0) { nx = -nx; ny = -ny; nz = -nz }
            v(p[0], p[1], p[2], nx, ny, nz); v(q[0], q[1], q[2], nx, ny, nz); v(r[0], r[1], r[2], nx, ny, nz)
        }
        fun quad(p: FloatArray, q: FloatArray, r: FloatArray, s: FloatArray, hint: FloatArray? = null) { flat(p, q, r, hint); flat(p, r, s, hint) }
        fun out(): FloatArray = a.copyOf(n)
    }

    /** t = the piece's sheet thickness (sheet parts and gears) */
    fun build(s: Shape, t: Float = 0f): FloatArray = when (s.type) {
        "box" -> box(s.f("w", 10f), s.f("h", 10f), s.f("d", 10f))
        "cyl" -> {
            val body = cylB(s.f("r", 5f), s.f("r2", s.f("r", 5f)), s.f("h", 10f), s.i("seg", 64), s.f("inner", 0f), s.f("bevel", 0f))
            val fr = s.f("flange_r", 0f)
            if (fr > 0f) body + cylB(fr, fr, s.f("flange_h", 2f), maxOf(s.i("seg", 64), 48), 0f, s.f("bevel", 0f).coerceAtMost(s.f("flange_h", 2f) * 0.3f)) else body
        }
        "rod" -> cyl(s.f("r", 1f), s.f("r", 1f), s.f("h", 10f), 20) + ball(s.f("tip", 0f).coerceAtLeast(0.01f)).also { b -> for (i in b.indices step 6) b[i + 1] += s.f("h", 10f) }
        "sheet" -> Sheet.build(outline(s.raw("outline")), (s.raw("cutouts") as? List<*>)?.map { outline(it) } ?: emptyList(),
            if (t > 0f) t else s.f("t", 1f), s.f("bevel", 0.3f), folds(s.raw("folds")))
        "extrude" -> extrude(s.points("points"), s.f("t", 2f))
        "dome" -> dome(s.f("rx", 10f), s.f("ry", 10f), s.f("rz", 10f), s.i("side", 0), 56, 16)
        "ball" -> ball(s.f("r", 5f), 32, 16)
        "gear" -> { val m = s.f("module", 1f); val z = s.i("teeth", 12); gear(m * z / 2 + m, z, if (t > 0f) t else s.f("t", 3f), s.f("hole", 0f)) }
        "nut" -> nut(s.f("s", 4f), s.f("m", 1.6f), s.f("hole", 1f))
        else -> error("unknown shape type ${s.type}")
    }
    /** an outline in a kit file: {"points": [[x,y]..]} | {"rect": [w, h, r, cx, cy]} | {"circle": [r, cx, cy]} */
    @Suppress("UNCHECKED_CAST")
    fun outline(o: Any?): List<FloatArray> {
        val m = o as? Map<String, Any?> ?: return emptyList()
        fun nums(k: String) = (m[k] as? List<Double>)?.map { it.toFloat() }
        nums("rect")?.let { r -> return Sheet.rect(r[0], r[1], r.getOrElse(2) { 0f }, r.getOrElse(3) { 0f }, r.getOrElse(4) { 0f }) }
        nums("circle")?.let { c -> return Sheet.circle(c[0], c.getOrElse(1) { 0f }, c.getOrElse(2) { 0f }) }
        return (m["points"] as? List<List<Double>>)?.map { floatArrayOf(it[0].toFloat(), it[1].toFloat()) } ?: emptyList()
    }
    @Suppress("UNCHECKED_CAST")
    fun folds(o: Any?): List<Sheet.Fold> = (o as? List<Map<String, Any?>>)?.map { f ->
        val a = f["a"] as List<Double>; val b = f["b"] as List<Double>
        Sheet.Fold(floatArrayOf(a[0].toFloat(), a[1].toFloat()), floatArrayOf(b[0].toFloat(), b[1].toFloat()), (f["angle"] as Double).toFloat())
    } ?: emptyList()

    /** a cylinder or cone whose top and bottom edges are bevelled (polished chamfers catch the light) */
    fun cylB(r: Float, r2: Float, h: Float, seg: Int, inner: Float, bevel: Float): FloatArray {
        val b = bevel.coerceIn(0f, minOf(h * 0.3f, minOf(r, if (r2 > 0.001f) r2 else r) * 0.3f))
        if (b <= 0f || inner > 0f) return cyl(r, r2, h, seg, inner)
        val m = Mesh(); val smooth = seg > 12
        val rb = r + (r2 - r) * (b / h); val rt = r + (r2 - r) * ((h - b) / h)
        val slope = (r - r2) / h; val sl = sqrt(1 + slope * slope)
        val topR = if (r2 > 0.001f) r2 - b else 0f
        for (i in 0 until seg) {
            val a0 = (2 * PI * i / seg).toFloat(); val a1 = (2 * PI * (i + 1) / seg).toFloat()
            val c0 = cos(a0); val s0 = sin(a0); val c1 = cos(a1); val s1 = sin(a1)
            fun p(rad: Float, y: Float, c: Float, s: Float) = floatArrayOf(rad * c, y, rad * s)
            fun ring(ra: Float, ya: Float, rb2: Float, yb: Float, nyA: Float, nhA: Float) {
                // a band between two circles; nyA/nhA = the band's normal (up part, sideways part)
                val q0 = p(ra, ya, c0, s0); val q1 = p(ra, ya, c1, s1); val q2 = p(rb2, yb, c1, s1); val q3 = p(rb2, yb, c0, s0)
                if (smooth) {
                    m.v(q0[0], q0[1], q0[2], c0 * nhA, nyA, s0 * nhA); m.v(q1[0], q1[1], q1[2], c1 * nhA, nyA, s1 * nhA); m.v(q2[0], q2[1], q2[2], c1 * nhA, nyA, s1 * nhA)
                    m.v(q0[0], q0[1], q0[2], c0 * nhA, nyA, s0 * nhA); m.v(q2[0], q2[1], q2[2], c1 * nhA, nyA, s1 * nhA); m.v(q3[0], q3[1], q3[2], c0 * nhA, nyA, s0 * nhA)
                } else m.quad(q0, q1, q2, q3, floatArrayOf((c0 + c1) / 2 * nhA, nyA, (s0 + s1) / 2 * nhA))
            }
            ring(r - b, 0f, rb, b, -0.7071f, 0.7071f)               // bottom chamfer
            ring(rb, b, rt, h - b, slope / sl, 1f / sl)             // side
            if (r2 > 0.001f) ring(rt, h - b, topR, h, 0.7071f, 0.7071f)   // top chamfer
            m.flat(floatArrayOf(0f, 0f, 0f), p(r - b, 0f, c0, s0), p(r - b, 0f, c1, s1), floatArrayOf(0f, -1f, 0f))
            if (r2 > 0.001f) m.flat(floatArrayOf(0f, h, 0f), p(topR, h, c0, s0), p(topR, h, c1, s1), floatArrayOf(0f, 1f, 0f))
        }
        return m.out()
    }

    /** an ISO 4032 style hex nut: across-flats s, height m, bevelled, with its threaded hole */
    fun nut(s: Float, m: Float, hole: Float): FloatArray {
        val r = s / sqrt(3f)
        val hex = (0 until 6).map { val a = Math.toRadians(30.0 + 60 * it); floatArrayOf(r * cos(a).toFloat(), r * sin(a).toFloat()) }
        val mesh = Mesh(); Sheet.slab(mesh, hex, listOf(Sheet.circle(hole, n = 20)), m, m * 0.15f)
        val a = mesh.out()
        // stand it up the y axis like the screws
        val out = FloatArray(a.size)
        for (i in a.indices step 6) { out[i] = a[i]; out[i + 1] = a[i + 2] + m / 2; out[i + 2] = -a[i + 1]; out[i + 3] = a[i + 3]; out[i + 4] = a[i + 5]; out[i + 5] = -a[i + 4] }
        return out
    }

    fun box(w: Float, h: Float, d: Float): FloatArray {
        val m = Mesh(); val x = w / 2; val z = d / 2
        fun p(a: Float, b: Float, c: Float) = floatArrayOf(a, b, c)
        m.quad(p(-x, 0f, z), p(x, 0f, z), p(x, h, z), p(-x, h, z), p(0f, 0f, 1f))
        m.quad(p(-x, 0f, -z), p(x, 0f, -z), p(x, h, -z), p(-x, h, -z), p(0f, 0f, -1f))
        m.quad(p(x, 0f, -z), p(x, 0f, z), p(x, h, z), p(x, h, -z), p(1f, 0f, 0f))
        m.quad(p(-x, 0f, -z), p(-x, 0f, z), p(-x, h, z), p(-x, h, -z), p(-1f, 0f, 0f))
        m.quad(p(-x, h, -z), p(x, h, -z), p(x, h, z), p(-x, h, z), p(0f, 1f, 0f))
        m.quad(p(-x, 0f, -z), p(x, 0f, -z), p(x, 0f, z), p(-x, 0f, z), p(0f, -1f, 0f))
        return m.out()
    }

    fun cyl(r: Float, r2: Float, h: Float, seg: Int, inner: Float = 0f): FloatArray {
        val m = Mesh(); val smooth = seg > 12
        val slope = (r - r2) / h   // a cone's side normal leans up by this much
        val ri2 = if (inner > 0f) inner * r2 / r else 0f
        for (i in 0 until seg) {
            val a0 = (2 * PI * i / seg).toFloat(); val a1 = (2 * PI * (i + 1) / seg).toFloat()
            val c0 = cos(a0); val s0 = sin(a0); val c1 = cos(a1); val s1 = sin(a1)
            val b0 = floatArrayOf(r * c0, 0f, r * s0); val b1 = floatArrayOf(r * c1, 0f, r * s1)
            val t0 = floatArrayOf(r2 * c0, h, r2 * s0); val t1 = floatArrayOf(r2 * c1, h, r2 * s1)
            if (smooth) {
                fun nv(c: Float, s: Float): FloatArray { val l = sqrt(1 + slope * slope); return floatArrayOf(c / l, slope / l, s / l) }
                val n0 = nv(c0, s0); val n1 = nv(c1, s1)
                m.v(b0[0], b0[1], b0[2], n0[0], n0[1], n0[2]); m.v(b1[0], b1[1], b1[2], n1[0], n1[1], n1[2]); m.v(t1[0], t1[1], t1[2], n1[0], n1[1], n1[2])
                m.v(b0[0], b0[1], b0[2], n0[0], n0[1], n0[2]); m.v(t1[0], t1[1], t1[2], n1[0], n1[1], n1[2]); m.v(t0[0], t0[1], t0[2], n0[0], n0[1], n0[2])
            } else {
                val mid = floatArrayOf((c0 + c1) / 2, 0f, (s0 + s1) / 2)
                if (r2 > 0.001f) m.quad(b0, b1, t1, t0, mid) else m.flat(b0, b1, t0, mid)
            }
            if (inner > 0f) {
                val ib0 = floatArrayOf(inner * c0, 0f, inner * s0); val ib1 = floatArrayOf(inner * c1, 0f, inner * s1)
                val it0 = floatArrayOf(ri2 * c0, h, ri2 * s0); val it1 = floatArrayOf(ri2 * c1, h, ri2 * s1)
                m.quad(ib0, ib1, it1, it0, floatArrayOf(-(c0 + c1), 0f, -(s0 + s1)))
                m.quad(b0, b1, ib1, ib0, floatArrayOf(0f, -1f, 0f))
                m.quad(t0, t1, it1, it0, floatArrayOf(0f, 1f, 0f))
            } else {
                m.flat(floatArrayOf(0f, 0f, 0f), b0, b1, floatArrayOf(0f, -1f, 0f))
                if (r2 > 0.001f) m.flat(floatArrayOf(0f, h, 0f), t0, t1, floatArrayOf(0f, 1f, 0f))
            }
        }
        return m.out()
    }

    /** cut-out: the outline is cut into triangles (ear clipping, so notched shapes work) */
    fun extrude(pts0: List<FloatArray>, t: Float): FloatArray {
        val m = Mesh(); if (pts0.size < 3) return m.out()
        var area = 0f
        for (i in pts0.indices) { val a = pts0[i]; val b = pts0[(i + 1) % pts0.size]; area += a[0] * b[1] - b[0] * a[1] }
        val pts = if (area < 0) pts0.reversed() else pts0
        val z = t / 2
        for (tri in earClip(pts)) {
            val (a, b, c) = tri
            m.flat(floatArrayOf(a[0], a[1], z), floatArrayOf(b[0], b[1], z), floatArrayOf(c[0], c[1], z), floatArrayOf(0f, 0f, 1f))
            m.flat(floatArrayOf(a[0], a[1], -z), floatArrayOf(b[0], b[1], -z), floatArrayOf(c[0], c[1], -z), floatArrayOf(0f, 0f, -1f))
        }
        for (i in pts.indices) {
            val a = pts[i]; val b = pts[(i + 1) % pts.size]
            val out = floatArrayOf(b[1] - a[1], -(b[0] - a[0]), 0f)   // outward for a counter-clockwise outline
            m.quad(floatArrayOf(a[0], a[1], -z), floatArrayOf(b[0], b[1], -z), floatArrayOf(b[0], b[1], z), floatArrayOf(a[0], a[1], z), out)
        }
        return m.out()
    }

    fun earClip(pts: List<FloatArray>): List<Triple<FloatArray, FloatArray, FloatArray>> {
        val idx = pts.indices.toMutableList(); val out = ArrayList<Triple<FloatArray, FloatArray, FloatArray>>()
        fun cross(o: FloatArray, a: FloatArray, b: FloatArray) = (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0])
        fun same(p: FloatArray, q: FloatArray) = abs(p[0] - q[0]) < 1e-5f && abs(p[1] - q[1]) < 1e-5f
        fun inside(p: FloatArray, a: FloatArray, b: FloatArray, c: FloatArray) = cross(a, b, p) >= 0 && cross(b, c, p) >= 0 && cross(c, a, p) >= 0
        var guard = 0
        while (idx.size > 3 && guard++ < 10_000) {
            var cut = false
            for (k in idx.indices) {
                val ia = idx[(k + idx.size - 1) % idx.size]; val ib = idx[k]; val ic = idx[(k + 1) % idx.size]
                val a = pts[ia]; val b = pts[ib]; val c = pts[ic]
                if (cross(a, b, c) <= 0) continue
                if (idx.any { it != ia && it != ib && it != ic && !same(pts[it], a) && !same(pts[it], b) && !same(pts[it], c) && inside(pts[it], a, b, c) }) continue
                out += Triple(a, b, c); idx.removeAt(k); cut = true; break
            }
            if (!cut) break
        }
        if (idx.size == 3) out += Triple(pts[idx[0]], pts[idx[1]], pts[idx[2]])
        return out
    }

    fun dome(rx: Float, ry: Float, rz: Float, side: Int = 0, seg: Int = 28, rings: Int = 10): FloatArray {
        val m = Mesh()
        val a0 = when (side) { -1 -> (PI / 2).toFloat(); 1 -> (-PI / 2).toFloat(); else -> 0f }
        val span = if (side == 0) (2 * PI).toFloat() else PI.toFloat()
        val segs = if (side == 0) seg else seg / 2
        fun pt(th: Float, ph: Float) = floatArrayOf(rx * cos(ph) * cos(th), ry * sin(ph), rz * cos(ph) * sin(th))
        fun nm(p: FloatArray): FloatArray { val x = p[0] / (rx * rx); val y = p[1] / (ry * ry); val z = p[2] / (rz * rz); val l = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-9f); return floatArrayOf(x / l, y / l, z / l) }
        fun put(p: FloatArray) { val n = nm(p); m.v(p[0], p[1], p[2], n[0], n[1], n[2]) }
        for (i in 0 until segs) for (j in 0 until rings) {
            val t0 = a0 + span * i / segs; val t1 = a0 + span * (i + 1) / segs
            val p0 = (PI / 2 * j / rings).toFloat(); val p1 = (PI / 2 * (j + 1) / rings).toFloat()
            val q00 = pt(t0, p0); val q10 = pt(t1, p0); val q11 = pt(t1, p1); val q01 = pt(t0, p1)
            put(q00); put(q10); put(q11); put(q00); put(q11); put(q01)
        }
        // the flat underside
        for (i in 0 until segs) {
            val t0 = a0 + span * i / segs; val t1 = a0 + span * (i + 1) / segs
            m.flat(floatArrayOf(0f, 0f, 0f), pt(t0, 0f), pt(t1, 0f), floatArrayOf(0f, -1f, 0f))
        }
        // a half's cut face, where it met the other half
        if (side != 0) for (j in 0 until rings * 2) {
            val p0 = (PI * j / (rings * 2)).toFloat(); val p1 = (PI * (j + 1) / (rings * 2)).toFloat()
            m.flat(floatArrayOf(0f, 0f, 0f), floatArrayOf(0f, ry * sin(p0), rz * cos(p0)), floatArrayOf(0f, ry * sin(p1), rz * cos(p1)), floatArrayOf(-side.toFloat(), 0f, 0f))
        }
        return m.out()
    }

    fun ball(r: Float, seg: Int = 20, rings: Int = 10): FloatArray {
        val m = Mesh()
        fun pt(th: Float, ph: Float) = floatArrayOf(r * cos(ph) * cos(th), r * sin(ph), r * cos(ph) * sin(th))
        fun put(p: FloatArray) { m.v(p[0], p[1], p[2], p[0] / r, p[1] / r, p[2] / r) }
        for (i in 0 until seg) for (j in 0 until rings) {
            val t0 = (2 * PI * i / seg).toFloat(); val t1 = (2 * PI * (i + 1) / seg).toFloat()
            val p0 = (-PI / 2 + PI * j / rings).toFloat(); val p1 = (-PI / 2 + PI * (j + 1) / rings).toFloat()
            val q00 = pt(t0, p0); val q10 = pt(t1, p0); val q11 = pt(t1, p1); val q01 = pt(t0, p1)
            put(q00); put(q10); put(q11); put(q00); put(q11); put(q01)
        }
        return m.out()
    }

    fun gear(r: Float, teeth: Int, t: Float, hole: Float = 0f): FloatArray {
        val pts = ArrayList<FloatArray>(); val root = r * 0.84f
        for (i in 0 until teeth) {
            val a = 2 * PI / teeth
            for ((f, rad) in listOf(0.0 to root, 0.18 to r, 0.5 to r, 0.68 to root)) {
                val ang = (a * (i + f)).toFloat(); pts += floatArrayOf(rad * cos(ang), rad * sin(ang))
            }
        }
        val body = extrude(pts, t)
        if (hole <= 0f) return body
        // the axle hole: a dark disc on both faces, slightly proud so it shows
        val m = Mesh(); m.a = body.copyOf(body.size + 1024); m.n = body.size
        for (i in 0 until 16) {
            val a0 = (2 * PI * i / 16).toFloat(); val a1 = (2 * PI * (i + 1) / 16).toFloat()
            for (s in intArrayOf(-1, 1)) {
                val z = s * (t / 2 + 0.05f)
                m.flat(floatArrayOf(0f, 0f, z), floatArrayOf(hole * cos(a0), hole * sin(a0), z), floatArrayOf(hole * cos(a1), hole * sin(a1), z), floatArrayOf(0f, 0f, s.toFloat()))
            }
        }
        return m.out()
    }

    /**
     * An ISO 1207 slotted cheese-head screw standing up the y axis: head of diameter dk and height k sits on y = 0,
     * the slot (width n, depth tSlot) is cut across it, the shank (diameter d) goes down `length` mm.
     * Returns the metal, and separately the slot's floor (drawn dark).
     */
    fun screw(dk: Float = 3.8f, k: Float = 1.3f, n: Float = 0.5f, tSlot: Float = 0.6f, d: Float = 2f, length: Float = 6f): Pair<FloatArray, FloatArray> {
        val m = Mesh()
        fun add(a: FloatArray, dy: Float = 0f) { for (i in a.indices step 6) m.v(a[i], a[i + 1] + dy, a[i + 2], a[i + 3], a[i + 4], a[i + 5]) }
        add(cylB(dk / 2, dk / 2, k - tSlot, 48, 0f, 0f))
        // the two halves of the head beside the slot, as bevelled D shapes, stood up the y axis
        val r = dk / 2
        for (sgn in intArrayOf(-1, 1)) {
            val pts = ArrayList<FloatArray>()
            val x0 = n / 2
            val a0 = kotlin.math.asin((x0 / r).coerceIn(-1f, 1f))
            for (i in 0..24) { val a = -PI / 2 + a0 + (PI - 2 * a0) * i / 24; pts += floatArrayOf(sgn * r * cos(a).toFloat(), r * sin(a).toFloat()) }
            if (sgn < 0) pts.reverse()
            val sm = Mesh(); Sheet.slab(sm, pts, emptyList(), tSlot, tSlot * 0.35f)
            val a = sm.out()
            for (i in a.indices step 6) m.v(a[i], a[i + 2] + (k - tSlot / 2), -a[i + 1], a[i + 3], a[i + 5], -a[i + 4])
        }
        add(cyl(d / 2 * 0.92f, d / 2 * 0.92f, length, 16), -length)
        val floor = box(n, 0.02f, dk * 0.96f).also { for (i in it.indices step 6) it[i + 1] += k - tSlot }
        return m.out() to floor
    }
    /** an ISO 2341 style clevis pin: domed head on y = 0, shank going down */
    fun pin(d: Float, length: Float): FloatArray {
        val head = dome(d, d * 0.45f, d, 0, 32, 8)
        val shank = cyl(d / 2, d / 2, length, 20)
        val out = FloatArray(head.size + shank.size); head.copyInto(out)
        for (i in shank.indices step 6) { shank.copyInto(out, head.size + i, i, i + 6); out[head.size + i + 1] -= length }
        return out
    }

    /** lowest y of a mesh after a matrix (used to lay parts flat on the table) */
    fun lowest(mesh: FloatArray, m: FloatArray): Float {
        var lo = Float.MAX_VALUE
        for (i in mesh.indices step 6) { val y = m[1] * mesh[i] + m[5] * mesh[i + 1] + m[9] * mesh[i + 2] + m[13]; if (y < lo) lo = y }
        return lo
    }
    fun radius(mesh: FloatArray): Float {
        var r = 0f
        for (i in mesh.indices step 6) r = maxOf(r, abs(mesh[i]), abs(mesh[i + 1]), abs(mesh[i + 2]))
        return r
    }
}
