package com.metavitae.metar.engine

/**
 * One kit = one blueprint file (assets/kits/<id>.json), format version 2. Kits 4-30 are written as data only.
 * Every kit is also a real maker blueprint (laser-cut sheet metal or 3D print), so the file holds real-world data:
 *  - "units": "mm", every length at real model size (a finished kit about 10-20 cm)
 *  - pieces: a sheet part (outline, cut-outs, thickness, bevel, fold lines) or a standard solid (cyl, dome, gear by module...)
 *  - material + thickness + finish per piece
 *  - holes as features naming the fastener size they take ("M2", "pin1.5"); diameters come from hardware.json (ISO 273)
 *  - joints: every fix says which fastener (from the shared hardware catalogue) joins which holes, or which tab goes into which slot
 * Model space: y up, +z faces the player. Rotations are degrees, applied x, then y, then z.
 */
class Text(val en: String, val es: String) { fun of(lang: String) = if (lang == "es") es else en }

class Shape(val key: String, val type: String, private val p: Map<String, Any?>) {
    fun f(name: String, def: Float = 0f): Float = (p[name] as? Double)?.toFloat() ?: def
    fun i(name: String, def: Int): Int = (p[name] as? Double)?.toInt() ?: def
    fun raw(name: String): Any? = p[name]
    @Suppress("UNCHECKED_CAST")
    fun points(name: String): List<FloatArray> = (p[name] as? List<List<Double>>)?.map { floatArrayOf(it[0].toFloat(), it[1].toFloat()) } ?: emptyList()
}

/** how a surface is finished: mirror, brushed (along dir, or circular about axis), satin, enamel (colour); an engraved pattern on the faces facing along axis */
class Finish(val type: String, val dir: FloatArray?, val circular: Boolean, val axis: FloatArray, val pattern: String?, val colour: FloatArray?, val second: FloatArray?)

class Hole(val id: String, val at: FloatArray, val dir: FloatArray, val fits: String)

/**
 * A joining feature cut or moulded into a part, the way real model kits hold together without bolts:
 * tab (w × t) into a slot (len × w); peg (d) pressed into a socket (d); notch (w) for slot-together crossings.
 */
class Feature(val id: String, val kind: String, val at: FloatArray, val w: Float, val t: Float, val len: Float, val d: Float)

/** a self-holding joint: kind slot (tab → slot), peg (peg → socket), cross (notch ↔ notch), slide (part's notch over another sheet) */
class Joint(val kind: String, val a: String, val b: String)

class Piece(val id: String, val name: Text, val shape: Shape, val material: String, val thickness: Float, val finish: Finish, val holes: List<Hole>,
            val features: List<Feature> = emptyList()) {
    fun hole(id: String) = holes.firstOrNull { it.id == id }
    fun feature(id: String) = features.firstOrNull { it.id == id }
}
class Placement(val part: String, val pos: FloatArray, val rot: FloatArray)

sealed class Fix {
    /** a screw or pin from the catalogue, through holes[0] (where its head sits) and on into the others; press and hold to drive it home */
    class Screw(val fastener: String, val holes: List<String>, val pos: FloatArray, val dir: FloatArray) : Fix()
    /** a tab on a part that folds about a hinge into a slot; press and hold to fold */
    class Tab(val part: String, val into: String?, val hinge: FloatArray, val axis: FloatArray, val angle: Float,
              /** set = a push instead of a fold: the part starts this far back (mm) and the player presses it home */
              val slide: FloatArray? = null, val joint: Joint? = null) : Fix()
}

class Step(val place: List<Placement>, val fixes: List<Fix>, val viewYaw: Float, val viewPitch: Float,
           /** joints that hold by themselves the moment the part is in (snap, slot-together, press-fit pegs) */
           val joints: List<Joint> = emptyList())
class Motion(val type: String, val parts: List<String>, val pivot: FloatArray, val axis: FloatArray, val speed: Float, val angle: Float, val period: Float)

class Blueprint(
    val id: String, val version: Int, val units: String, val name: Text, val family: String, val partCount: Int, val height: Float,
    val pieces: List<Piece>, val steps: List<Step>, val motions: List<Motion>, val hardware: Hardware,
) {
    val byId = pieces.associateBy { it.id }
    val placementOf: Map<String, Placement> = steps.flatMap { it.place }.associateBy { it.part }
    val stepOf: Map<String, Int> = steps.withIndex().flatMap { (i, s) -> s.place.map { it.part to i } }.toMap()
    val tabs: Map<String, Fix.Tab> = steps.flatMap { it.fixes }.filterIsInstance<Fix.Tab>().associateBy { it.part }

    /** the bill of hardware for the maker booklet: catalogue item -> count */
    fun hardwareList(): Map<String, Int> = steps.flatMap { it.fixes }.filterIsInstance<Fix.Screw>().groupingBy { it.fastener }.eachCount()

    /** every joint in the kit, self-holding or pressed home */
    fun joints(): List<Pair<Int, Joint>> = steps.withIndex().flatMap { (i, s) -> s.joints.map { i to it } + s.fixes.mapNotNull { (it as? Fix.Tab)?.joint?.let { j -> i to j } } }

    /** does this joint really hold? null = yes, else why not (real clearances: laser kerf ~0.1, print tolerance ~0.2) */
    fun fit(j: Joint): String? {
        fun feat(ref: String): Feature? { val (p, f) = ref.split(".").let { it[0] to it.getOrElse(1) { "" } }; return byId[p]?.feature(f) }
        val a = feat(j.a); val b = feat(j.b)
        return when (j.kind) {
            "slot" -> if (a == null || b == null) "missing feature" else {
                val gl = b.len - a.w; val gw = b.w - a.t
                when { a.kind != "tab" || b.kind != "slot" -> "slot joint needs a tab and a slot"; gl < 0.1f || gl > 0.6f -> "tab ${a.w} mm in slot ${b.len} mm: gap %.2f".format(gl); gw < 0.1f || gw > 0.5f -> "tab ${a.t} mm thick in slot ${b.w} mm: gap %.2f".format(gw); else -> null }
            }
            "peg" -> if (a == null || b == null) "missing feature" else {
                val g = b.d - a.d
                when { a.kind != "peg" || b.kind != "socket" -> "peg joint needs a peg and a socket"; g < -0.05f || g > 0.15f -> "peg ${a.d} mm in socket ${b.d} mm: %.2f is not a press fit".format(g); else -> null }
            }
            "cross" -> if (a == null || b == null) "missing feature" else {
                val ta = byId[j.a.substringBefore(".")]?.thickness ?: 0f; val tb = byId[j.b.substringBefore(".")]?.thickness ?: 0f
                val g1 = a.w - tb; val g2 = b.w - ta
                when { a.kind != "notch" || b.kind != "notch" -> "cross joint needs two notches"; g1 < 0.1f || g1 > 0.5f || g2 < 0.1f || g2 > 0.5f -> "notches ${a.w}/${b.w} mm vs sheets $tb/$ta mm"; else -> null }
            }
            "slide" -> {
                val tb = byId[j.b.substringBefore(".")]?.thickness ?: 0f
                if (a == null) "missing feature" else if (a.w - tb < 0.1f || a.w - tb > 0.5f) "notch ${a.w} mm over a $tb mm sheet" else null
            }
            else -> "unknown joint ${j.kind}"
        }
    }

    /** problems a kit writer should fix; empty = the kit is sound */
    fun check(): List<String> {
        val out = ArrayList<String>()
        if (version < 2) out += "kit file version $version, needs 2"
        if (units != "mm") out += "units must be mm"
        if (pieces.size != partCount) out += "box says $partCount parts, list has ${pieces.size}"
        val placed = steps.flatMap { it.place.map { p -> p.part } }
        for (p in pieces) {
            val n = placed.count { it == p.id }; if (n != 1) out += "part ${p.id} is placed $n times"
            if (p.material.isBlank()) out += "part ${p.id} has no material"
            if (p.shape.type in setOf("sheet", "gear") && p.thickness <= 0f) out += "sheet part ${p.id} has no thickness"
            if (p.finish.type.isBlank()) out += "part ${p.id} has no finish"
        }
        for (id in placed) if (id !in byId) out += "step places unknown part $id"
        // every hole takes a fastener, and every fastener goes through real holes that fit it
        val used = HashMap<String, Int>()
        val joined = HashSet<String>()
        steps.forEachIndexed { i, s ->
            if (s.place.isEmpty()) out += "step ${i + 1} has no parts"
            for (f in s.fixes) when (f) {
                is Fix.Screw -> {
                    val item = hardware.items[f.fastener]
                    if (item == null) out += "step ${i + 1}: ${f.fastener} is not in the hardware catalogue"
                    if (f.holes.size < 2 && item?.type != "pin") out += "step ${i + 1}: ${f.fastener} must join two holes"
                    for (h in f.holes) {
                        used[h] = (used[h] ?: 0) + 1
                        val (pid, hid) = h.split(".").let { it[0] to it.getOrElse(1) { "" } }
                        joined += pid
                        val hole = byId[pid]?.hole(hid)
                        if (hole == null) out += "step ${i + 1}: hole $h does not exist"
                        else if (item != null && hole.fits != item.fits) out += "step ${i + 1}: hole $h fits ${hole.fits}, but ${f.fastener} is ${item.fits}"
                        if ((stepOf[pid] ?: 99) > i) out += "step ${i + 1}: $h belongs to a part not placed yet"
                    }
                }
                is Fix.Tab -> {
                    if ((stepOf[f.part] ?: 99) > i) out += "step ${i + 1} folds ${f.part} before it is placed"
                    joined += f.part; f.into?.let { t -> joined += t.split(".")[0]; used[t] = (used[t] ?: 0) + 1 }
                }
            }
        }
        // self-holding joints: they must really fit, and every joining feature is used exactly once
        val featUsed = HashMap<String, Int>()
        for ((i, j) in joints()) {
            fit(j)?.let { out += "step ${i + 1}: ${j.kind} ${j.a} → ${j.b}: $it" }
            for (r in listOf(j.a, j.b)) {
                val pid = r.substringBefore("."); joined += pid
                if (pid !in byId) out += "step ${i + 1}: joint names unknown part $pid"
                else if ((stepOf[pid] ?: 99) > i) out += "step ${i + 1}: joint uses $pid before it is placed"
                if ("." in r) featUsed[r] = (featUsed[r] ?: 0) + 1
            }
        }
        for (p in pieces) for (ft in p.features) { val n = featUsed["${p.id}.${ft.id}"] ?: 0; if (n != 1) out += "feature ${p.id}.${ft.id} is used by $n joints" }
        val screws = steps.flatMap { it.fixes }.filterIsInstance<Fix.Screw>().count { hardware.items[it.fastener]?.type == "screw" }
        if (screws > 0) out += "$screws screws: real models hold by their joints; fasteners only where something turns (pins)"
        for (p in pieces) for (h in p.holes) { val n = used["${p.id}.${h.id}"] ?: 0; if (n != 1) out += "hole ${p.id}.${h.id} is used by $n fasteners" }
        for (p in pieces.drop(1)) if (p.id !in joined) out += "part ${p.id} is not joined to anything"
        for (m in motions) for (id in m.parts) if (id !in byId) out += "motion moves unknown part $id"
        if (motions.isEmpty()) out += "no on/off motion"
        return out
    }

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun parse(text: String, hardware: Hardware): Blueprint {
            val j = Json.parse(text) as Map<String, Any?>
            fun txt(o: Any?): Text { val m = o as Map<String, Any?>; return Text(m["en"] as String, (m["es"] ?: m["en"]) as String) }
            fun v3(o: Any?, def: FloatArray = floatArrayOf(0f, 0f, 0f)): FloatArray = (o as? List<Double>)?.let { floatArrayOf(it[0].toFloat(), it[1].toFloat(), it[2].toFloat()) } ?: def
            fun colour(o: Any?): FloatArray? = (o as? String)?.removePrefix("#")?.toLongOrNull(16)?.let { floatArrayOf(((it shr 16) and 255) / 255f, ((it shr 8) and 255) / 255f, (it and 255) / 255f) }
            val shapes = (j["shapes"] as Map<String, Any?>).mapValues { (k, v) -> val m = v as Map<String, Any?>; Shape(k, m["type"] as String, m) }
            val pieces = (j["pieces"] as List<Map<String, Any?>>).map {
                val sk = it["shape"] as String
                val fin = (it["finish"] as? Map<String, Any?>) ?: mapOf("type" to (it["finish"] as? String ?: ""))
                val finish = Finish((fin["type"] as? String) ?: "", (fin["dir"] as? List<Double>)?.let { d -> v3(d) }, fin["circular"] == true,
                    v3(fin["axis"], floatArrayOf(0f, 0f, 1f)), fin["pattern"] as? String, colour(fin["colour"]), colour(fin["second"]))
                val holes = ((it["holes"] as? List<Map<String, Any?>>) ?: emptyList()).map { h -> Hole(h["id"] as String, v3(h["at"]), v3(h["dir"], floatArrayOf(0f, 1f, 0f)), h["fits"] as String) }
                fun d(m: Map<String, Any?>, k: String) = ((m[k] as? Double) ?: 0.0).toFloat()
                val feats = ((it["features"] as? List<Map<String, Any?>>) ?: emptyList()).map { ft -> Feature(ft["id"] as String, ft["kind"] as String, v3(ft["at"]), d(ft, "w"), d(ft, "t"), d(ft, "len"), d(ft, "d")) }
                Piece(it["id"] as String, txt(it["name"]), shapes[sk] ?: error("unknown shape $sk"), (it["material"] as? String) ?: "",
                    ((it["thickness"] as? Double) ?: 0.0).toFloat(), finish, holes, feats)
            }
            val byId = pieces.associateBy { it.id }
            fun joint(o: Any?): Joint? = (o as? Map<String, Any?>)?.let { Joint(it["kind"] as String, it["a"] as String, it["b"] as String) }
            val rawSteps = j["steps"] as List<Map<String, Any?>>
            val placements = rawSteps.flatMap { s -> (s["place"] as List<Map<String, Any?>>).map { Placement(it["part"] as String, v3(it["pos"]), v3(it["rot"])) } }.associateBy { it.part }
            val steps = rawSteps.map { s ->
                val place = (s["place"] as List<Map<String, Any?>>).map { placements.getValue(it["part"] as String) }
                val fixes = ((s["fix"] as? List<Map<String, Any?>>) ?: emptyList()).map { f ->
                    if (f["fastener"] != null) {
                        val holes = f["holes"] as List<String>
                        // where the head sits: the first hole, carried into model space by its part's placement
                        val (pid, hid) = holes[0].split(".").let { it[0] to it.getOrElse(1) { "" } }
                        val hole = byId[pid]?.hole(hid); val pl = placements[pid]
                        val (pos, dir) = if (hole != null && pl != null) {
                            val m = Mat4.placed(pl)
                            val p = Mat4.point(m, hole.at[0], hole.at[1], hole.at[2])
                            val d = floatArrayOf(m[0] * hole.dir[0] + m[4] * hole.dir[1] + m[8] * hole.dir[2], m[1] * hole.dir[0] + m[5] * hole.dir[1] + m[9] * hole.dir[2], m[2] * hole.dir[0] + m[6] * hole.dir[1] + m[10] * hole.dir[2])
                            p to d
                        } else floatArrayOf(0f, 0f, 0f) to floatArrayOf(0f, 1f, 0f)
                        Fix.Screw(f["fastener"] as String, holes, pos, dir)
                    } else if (f["push"] != null) Fix.Tab(f["push"] as String, null, floatArrayOf(0f, 0f, 0f), floatArrayOf(0f, 1f, 0f), 0f, v3(f["slide"]), joint(f["joint"]))
                    else Fix.Tab(f["tab"] as String, f["into"] as? String, v3(f["hinge"]), v3(f["axis"], floatArrayOf(1f, 0f, 0f)), ((f["angle"] as? Double) ?: 90.0).toFloat(), null, joint(f["joint"]))
                }
                val joints = ((s["joints"] as? List<Any?>) ?: emptyList()).mapNotNull { joint(it) }
                val view = (s["view"] as? List<Double>) ?: listOf(30.0, 30.0)
                Step(place, fixes, view[0].toFloat(), view[1].toFloat(), joints)
            }
            val motions = ((j["motion"] as? List<Map<String, Any?>>) ?: emptyList()).map {
                Motion(it["type"] as String, it["parts"] as List<String>, v3(it["pivot"]), v3(it["axis"], floatArrayOf(0f, 1f, 0f)),
                    ((it["speed"] as? Double) ?: 90.0).toFloat(), ((it["angle"] as? Double) ?: 45.0).toFloat(), ((it["period"] as? Double) ?: 4.0).toFloat())
            }
            return Blueprint(j["id"] as String, ((j["version"] as? Double) ?: 1.0).toInt(), (j["units"] as? String) ?: "", txt(j["name"]),
                (j["family"] as? String) ?: "", (j["parts"] as Double).toInt(), ((j["height"] as? Double) ?: 150.0).toFloat(), pieces, steps, motions, hardware)
        }
    }
}

/**
 * The shared hardware catalogue (assets/hardware.json): every fastener any kit uses, with its standard,
 * so the maker booklet's hardware list counts itself. Hole diameters follow ISO 273 (close / normal / loose);
 * a separate offset for plastic prints is set after a test print.
 */
class Hardware(val items: Map<String, Item>, val clearance: Map<String, FloatArray>, val printOffset: Float) {
    class Item(val id: String, val type: String, val thread: String, val diameter: Float, val length: Float, val standard: String, val head: String,
               val headD: Float, val headK: Float, val slotN: Float, val slotT: Float) {
        /** what size of hole it needs: "M2" for an M2 screw, "pin1.5" for a 1.5 mm pin */
        val fits get() = if (type == "pin") "pin" + diameter.toString().removeSuffix(".0") else thread
    }
    /** a hole's real diameter, by ISO 273 fit ("close", "normal", "loose") */
    fun holeDiameter(fits: String, fit: String = "normal"): Float? {
        val c = clearance[fits] ?: return fits.removePrefix("pin").toFloatOrNull()?.let { it + 0.1f }
        return when (fit) { "close" -> c[0]; "loose" -> c[2]; else -> c[1] }
    }
    companion object {
        @Suppress("UNCHECKED_CAST")
        fun parse(text: String): Hardware {
            val j = Json.parse(text) as Map<String, Any?>
            fun f(m: Map<String, Any?>, k: String, d: Float = 0f) = ((m[k] as? Double) ?: d.toDouble()).toFloat()
            val items = (j["items"] as Map<String, Any?>).mapValues { (k, v) ->
                val m = v as Map<String, Any?>
                Item(k, m["type"] as String, (m["thread"] as? String) ?: "", f(m, "diameter"), f(m, "length"), (m["standard"] as? String) ?: "",
                    (m["head"] as? String) ?: "", f(m, "head_d"), f(m, "head_k"), f(m, "slot_n"), f(m, "slot_t"))
            }
            val clearance = ((j["clearance"] as? Map<String, Any?>) ?: emptyMap()).mapValues { (_, v) -> val m = v as Map<String, Any?>; floatArrayOf(f(m, "close"), f(m, "normal"), f(m, "loose")) }
            return Hardware(items, clearance, ((j["print_offset"] as? Double) ?: 0.0).toFloat())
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
        if (tab?.slide != null) { val k = 1f - fold; return if (k == 0f) m else mul(translate(-tab.slide[0] * k, -tab.slide[1] * k, -tab.slide[2] * k), m) }
        return if (tab == null || fold == 0f) m else mul(about(tab.hinge, tab.axis, tab.angle * fold), m)
    }
}
