package com.metavitae.metar.engine

/**
 * One build of one kit, step by step. Pure rules: the app draws, this decides.
 * A step: put its parts in (each glides into a free spot of the same shape), then fix its screws / fold its tabs.
 * Only the current step's parts are ever offered.
 */
class KitRun(val bp: Blueprint) {
    var stepIndex = 0; private set
    /** spots (placement part ids) already filled */
    val placed = LinkedHashSet<String>()
    /** fixes done in the current step (index into step.fixes) */
    val fixed = HashSet<Int>()
    /** earlier steps' fixes are all done */
    val done get() = stepIndex >= bp.steps.size
    val step: Step? get() = bp.steps.getOrNull(stepIndex)

    /** the current step's parts still lying on the table */
    fun loose(): List<String> = step?.place?.map { it.part }?.filter { it !in placed } ?: emptyList()
    fun allIn() = loose().isEmpty()

    /** open spots in this step that the part could go into (same shape and metal) */
    fun spotsFor(part: String): List<Placement> {
        val p = bp.byId[part] ?: return emptyList()
        return step?.place?.filter { it.part !in placed && bp.byId[it.part]?.let { q -> q.shape.key == p.shape.key && q.material == p.material } == true } ?: emptyList()
    }
    fun place(spot: String): Boolean {
        val s = step ?: return false
        if (spot in placed || s.place.none { it.part == spot }) return false
        placed += spot; return true
    }
    /** fixes can be done once all the step's parts are in */
    fun openFixes(): List<Int> {
        val st = step ?: return emptyList()
        if (!allIn()) return emptyList()
        // real order: a fix waits while an earlier open fix of this step holds one of this step's own parts
        // (the engine goes into the firewall before the cowling goes over it; the propeller is pinned before its spinner)
        val mine = st.place.map { it.part }.toSet()
        fun parts(f: Fix): Set<String> = when (f) {
            is Fix.Screw -> f.holes.map { it.substringBefore(".") }.toSet()
            is Fix.Tab -> setOf(f.part) + (f.joint?.let { setOf(it.a.substringBefore("."), it.b.substringBefore(".")) } ?: emptySet())
        }.intersect(mine)
        val open = st.fixes.indices.filter { it !in fixed }
        return open.filter { i -> open.none { j -> j < i && parts(st.fixes[j]).intersect(parts(st.fixes[i])).isNotEmpty() } }
    }
    fun fix(i: Int): Boolean { if (i !in openFixes()) return false; fixed += i; return true }
    fun stepComplete() = step != null && allIn() && step!!.fixes.indices.all { it in fixed }
    /** move on when the step is complete; true if it moved */
    fun advance(): Boolean { if (!stepComplete()) return false; stepIndex++; fixed.clear(); return true }

    /** state as one line, so a build can be resumed after the app is closed */
    fun save(): String = "$stepIndex|" + placed.joinToString(",") + "|" + fixed.joinToString(",")
    fun load(s: String) {
        val p = s.split("|"); if (p.size != 3) return
        stepIndex = p[0].toIntOrNull()?.coerceIn(0, bp.steps.size) ?: 0
        placed.clear(); p[1].split(",").filter { it.isNotBlank() && it in bp.byId }.forEach { placed += it }
        fixed.clear(); p[2].split(",").mapNotNull { it.toIntOrNull() }.forEach { fixed += it }
    }
}
