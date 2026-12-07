package com.metavitae.metar.engine

/**
 * One kit = one blueprint file (assets/kits/<id>.json). Kits 4-30 are written as data only.
 * Units: millimetres, model space. y is up, +z faces the player when the model is set down.
 *
 * File shape:
 * { "id", "name": {"en","es"}, "family", "parts": <count>, "height": <mm>,
 *   "shapes":  { "<key>": { "type": "box|cyl|extrude|dome|ball|gear", ...sizes } },
 *   "pieces":  [ { "id", "name": {"en","es"}, "shape": "<key>", "material": "brass|steel|gunmetal|copper|glass", "finish": "polished|brushed|matte" } ],
 *   "steps":   [ { "place": [ { "part", "pos": [x,y,z], "rot": [rx,ry,rz] } ],
 *                 "fix": [ { "screw": [x,y,z], "dir": [x,y,z] } | { "tab": "<part>", "hinge": [x,y,z], "axis": [x,y,z], "angle": deg } ],
 *                 "view": [yaw, pitch] } ],
 *   "motion":  [ { "type": "spin|swing", "parts": [...], "pivot": [x,y,z], "axis": [x,y,z], "speed": deg/s, "angle": deg, "period": s } ] }
 * Rotations are degrees, applied x, then y, then z.
 */
class Text(val en: String, val es: String) { fun of(lang: String) = if (lang == "es") es else en }

class Shape(val key: String, val type: String, private val p: Map<String, Any?>) {
    fun f(name: String, def: Float = 0f): Float = (p[name] as? Double)?.toFloat() ?: def
    fun i(name: String, def: Int): Int = (p[name] as? Double)?.toInt() ?: def
    @Suppress("UNCHECKED_CAST")
    fun points(name: String): List<FloatArray> = (p[name] as? List<List<Double>>)?.map { floatArrayOf(it[0].toFloat(), it[1].toFloat()) } ?: emptyList()
}

class Piece(val id: String, val name: Text, val shape: Shape, val material: String, val finish: String)
class Placement(val part: String, val pos: FloatArray, val rot: FloatArray)

sealed class Fix {
    /** a screw that comes loose in its hole once the step's parts are in; press and hold to tighten */
    class Screw(val pos: FloatArray, val dir: FloatArray) : Fix()
    /** a tab on a part that folds about a hinge; press and hold to fold */
    class Tab(val part: String, val hinge: FloatArray, val axis: FloatArray, val angle: Float) : Fix()
}

class Step(val place: List<Placement>, val fixes: List<Fix>, val viewYaw: Float, val viewPitch: Float)
class Motion(val type: String, val parts: List<String>, val pivot: FloatArray, val axis: FloatArray, val speed: Float, val angle: Float, val period: Float)

class Blueprint(
    val id: String, val name: Text, val family: String, val partCount: Int, val height: Float,
    val pieces: List<Piece>, val steps: List<Step>, val motions: List<Motion>,
) {
    val byId = pieces.associateBy { it.id }
    /** where each part ends up (its placement) and in which step */
    val placementOf: Map<String, Placement> = steps.flatMap { it.place }.associateBy { it.part }
    val stepOf: Map<String, Int> = steps.withIndex().flatMap { (i, s) -> s.place.map { it.part to i } }.toMap()
    val tabs: Map<String, Fix.Tab> = steps.flatMap { it.fixes }.filterIsInstance<Fix.Tab>().associateBy { it.part }

    /** problems a kit writer should fix; empty = the kit is sound */
    fun check(): List<String> {
        val out = ArrayList<String>()
        if (pieces.size != partCount) out += "box says ${partCount} parts, list has ${pieces.size}"
        val placed = steps.flatMap { it.place.map { p -> p.part } }
        for (p in pieces) { val n = placed.count { it == p.id }; if (n != 1) out += "part ${p.id} is placed $n times" }
        for (id in placed) if (id !in byId) out += "step places unknown part $id"
        steps.forEachIndexed { i, s ->
            if (s.place.isEmpty()) out += "step ${i + 1} has no parts"
            for (f in s.fixes) if (f is Fix.Tab && (stepOf[f.part] ?: 99) > i) out += "step ${i + 1} folds ${f.part} before it is placed"
        }
        for (m in motions) for (id in m.parts) if (id !in byId) out += "motion moves unknown part $id"
        if (motions.isEmpty()) out += "no on/off motion"
        return out
    }

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun parse(text: String): Blueprint {
            val j = Json.parse(text) as Map<String, Any?>
            fun txt(o: Any?): Text { val m = o as Map<String, Any?>; return Text(m["en"] as String, (m["es"] ?: m["en"]) as String) }
            fun v3(o: Any?, def: FloatArray = floatArrayOf(0f, 0f, 0f)): FloatArray = (o as? List<Double>)?.let { floatArrayOf(it[0].toFloat(), it[1].toFloat(), it[2].toFloat()) } ?: def
            val shapes = (j["shapes"] as Map<String, Any?>).mapValues { (k, v) -> val m = v as Map<String, Any?>; Shape(k, m["type"] as String, m) }
            val pieces = (j["pieces"] as List<Map<String, Any?>>).map {
                val sk = it["shape"] as String
                Piece(it["id"] as String, txt(it["name"]), shapes[sk] ?: error("unknown shape $sk"),
                    (it["material"] as? String) ?: "steel", (it["finish"] as? String) ?: "polished")
            }
            val steps = (j["steps"] as List<Map<String, Any?>>).map { s ->
                val place = (s["place"] as List<Map<String, Any?>>).map { Placement(it["part"] as String, v3(it["pos"]), v3(it["rot"])) }
                val fixes = ((s["fix"] as? List<Map<String, Any?>>) ?: emptyList()).map { f ->
                    if (f["screw"] != null) Fix.Screw(v3(f["screw"]), v3(f["dir"], floatArrayOf(0f, 1f, 0f)))
                    else Fix.Tab(f["tab"] as String, v3(f["hinge"]), v3(f["axis"], floatArrayOf(1f, 0f, 0f)), ((f["angle"] as? Double) ?: 90.0).toFloat())
                }
                val view = (s["view"] as? List<Double>) ?: listOf(30.0, 30.0)
                Step(place, fixes, view[0].toFloat(), view[1].toFloat())
            }
            val motions = ((j["motion"] as? List<Map<String, Any?>>) ?: emptyList()).map {
                Motion(it["type"] as String, it["parts"] as List<String>, v3(it["pivot"]), v3(it["axis"], floatArrayOf(0f, 1f, 0f)),
                    ((it["speed"] as? Double) ?: 90.0).toFloat(), ((it["angle"] as? Double) ?: 45.0).toFloat(), ((it["period"] as? Double) ?: 4.0).toFloat())
            }
            return Blueprint(j["id"] as String, txt(j["name"]), (j["family"] as? String) ?: "", (j["parts"] as Double).toInt(),
                ((j["height"] as? Double) ?: 150.0).toFloat(), pieces, steps, motions)
        }
    }
}

/** 4x4 matrices, column-major like OpenGL (same layout as android.opengl.Matrix) */
object Mat4 {
    fun identity() = FloatArray(16).also { it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f }
    fun translate(x: Float, y: Float, z: Float) = identity().also { it[12] = x; it[13] = y; it[14] = z }
    fun scale(s: Float) = identity().also { it[0] = s; it[5] = s; it[10] = s }
    fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(16)
        for (c in 0 until 4) for (row in 0 until 4) {
            var s = 0f
            for (k in 0 until 4) s += a[k * 4 + row] * b[c * 4 + k]
            r[c * 4 + row] = s
        }
        return r
    }
    /** rotation by deg about the axis (x,y,z) */
    fun rotate(deg: Float, x: Float, y: Float, z: Float): FloatArray {
        val l = kotlin.math.sqrt(x * x + y * y + z * z); if (l < 1e-6f || deg == 0f) return identity()
        val ax = x / l; val ay = y / l; val az = z / l
        val a = Math.toRadians(deg.toDouble()); val c = kotlin.math.cos(a).toFloat(); val s = kotlin.math.sin(a).toFloat(); val t = 1 - c
        val m = identity()
        m[0] = t * ax * ax + c; m[1] = t * ax * ay + s * az; m[2] = t * ax * az - s * ay
        m[4] = t * ax * ay - s * az; m[5] = t * ay * ay + c; m[6] = t * ay * az + s * ax
        m[8] = t * ax * az + s * ay; m[9] = t * ay * az - s * ax; m[10] = t * az * az + c
        return m
    }
    /** x first, then y, then z */
    fun euler(r: FloatArray) = mul(rotate(r[2], 0f, 0f, 1f), mul(rotate(r[1], 0f, 1f, 0f), rotate(r[0], 1f, 0f, 0f)))
    /** rotation by deg about an axis through the point p */
    fun about(p: FloatArray, axis: FloatArray, deg: Float) = mul(translate(p[0], p[1], p[2]), mul(rotate(deg, axis[0], axis[1], axis[2]), translate(-p[0], -p[1], -p[2])))
    fun point(m: FloatArray, x: Float, y: Float, z: Float) = floatArrayOf(
        m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13], m[2] * x + m[6] * y + m[10] * z + m[14])
    /** where a placed part sits in model space: its own pose, then (if folding) the fold */
    fun placed(p: Placement, tab: Fix.Tab? = null, fold: Float = 1f): FloatArray {
        val m = mul(translate(p.pos[0], p.pos[1], p.pos[2]), euler(p.rot))
        return if (tab == null || fold == 0f) m else mul(about(tab.hinge, tab.axis, tab.angle * fold), m)
    }
}
