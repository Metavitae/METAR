package com.metavitae.metar.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class KitTest {
    private val ids = listOf("windmill", "ladybug", "lighthouse", "skylark", "eagle")
    private val hw = Hardware.parse(javaClass.classLoader.getResource("hardware.json")!!.readText())
    private fun kit(id: String) = Blueprint.parse(javaClass.classLoader.getResource("kits/$id.json")!!.readText(), hw)

    @Test fun kitsAreSound() {
        val counts = mapOf("windmill" to 12, "ladybug" to 10, "lighthouse" to 12, "skylark" to 27, "eagle" to 120)
        for (id in ids) {
            val bp = kit(id)
            assertEquals(id, bp.id)
            assertEquals("$id problems", emptyList<String>(), bp.check())
            assertEquals(counts[id], bp.pieces.size)
            assertTrue(bp.name.es.isNotBlank())
            assertEquals(2, bp.version)
            println("$id: ${bp.pieces.size} parts, ${bp.steps.size} steps, ${bp.steps.sumOf { it.fixes.size }} fixes · hardware ${bp.hardwareList()}")
        }
    }

    @Test fun everyShapeMakesTriangles() {
        for (id in ids) for (p in kit(id).pieces) {
            val m = Shapes.build(p.shape, p.thickness)
            assertTrue("${p.id} empty", m.size >= 18)
            assertEquals(0, m.size % 18)
            assertFalse("${p.id} has NaN", m.any { it.isNaN() })
        }
        assertTrue(Shapes.screw().first.size > 18)
        assertTrue(Shapes.pin(1.5f, 10f).size > 18)
        assertTrue(Shapes.nut(4f, 1.6f, 1f).size > 18)
        assertTrue(Shapes.gear(20f, 12, 3f, 2f).size > 18)
    }

    @Test fun nothingSinksBelowTheTable() {
        for (id in ids) {
            val bp = kit(id)
            for (p in bp.pieces) {
                val pl = bp.placementOf.getValue(p.id)
                val lo = Shapes.lowest(Shapes.build(p.shape, p.thickness), Mat4.placed(pl, bp.tabs[p.id], 1f))
                assertTrue("$id ${p.id} goes ${lo}mm under the table", lo > -0.5f)
            }
        }
    }

    @Test fun aWholeBuildRunsStepByStep() {
        for (id in ids) {
            val bp = kit(id); val run = KitRun(bp)
            var guard = 0
            while (!run.done && guard++ < 100) {
                assertTrue(run.openFixes().isEmpty() || run.allIn())
                for (part in run.loose()) assertTrue(run.place(run.spotsFor(part).first().part))
                while (run.openFixes().isNotEmpty()) for (f in run.openFixes()) assertTrue(run.fix(f))
                assertTrue(run.advance())
            }
            assertTrue(run.done)
            assertEquals(bp.pieces.size, run.placed.size)
        }
    }

    @Test fun twinPartsFitEachOthersSpots() {
        val run = KitRun(kit("windmill"))
        repeat(4) { for (p in run.loose()) run.place(run.spotsFor(p).first().part); while (run.openFixes().isNotEmpty()) for (f in run.openFixes()) run.fix(f); run.advance() }
        assertEquals(4, run.spotsFor("sail3").size)
        assertTrue(run.place("sail1"))
        assertEquals(3, run.spotsFor("sail3").size)
        assertFalse(run.place("sail1"))
        assertTrue(run.openFixes().isEmpty())   // no screwing until every sail is in
    }

    @Test fun aBuildCanBeResumed() {
        val bp = kit("lighthouse"); val a = KitRun(bp)
        for (p in a.loose()) a.place(p)
        val b = KitRun(bp); b.load(a.save())
        assertEquals(a.save(), b.save())
        assertEquals(listOf(0), b.openFixes())
    }

    @Test fun rotationsAreTheRightWayRound() {
        val p = Mat4.point(Mat4.rotate(90f, 1f, 0f, 0f), 0f, 1f, 0f)
        assertTrue(abs(p[2] - 1f) < 1e-5f)        // x 90°: up becomes toward the player
        val q = Mat4.point(Mat4.euler(floatArrayOf(0f, 90f, 0f)), 1f, 0f, 0f)
        assertTrue(abs(q[2] + 1f) < 1e-5f)        // y 90°: right becomes away
    }

    @Test fun jsonReadsEscapes() {
        @Suppress("UNCHECKED_CAST") val m = Json.parse("""{"a": "faro é", "b": [1, -2.5e1, true, null]}""") as Map<String, Any?>
        assertEquals("faro é", m["a"])
        assertEquals(listOf(1.0, -25.0, true, null), m["b"])
    }

    @Test fun sheetsAreCutBevelledAndBent() {
        // a plate with 4 windows: every window must stay open (no triangle covers a window's centre on the top face)
        val windows = listOf(-10f to -10f, 10f to -10f, -10f to 10f, 10f to 10f).map { (x, y) -> Sheet.rect(6f, 6f, 0.5f, x, y) }
        val m = Sheet.build(Sheet.rect(40f, 40f, 3f), windows, 2f, 0.4f, emptyList())
        for ((cx, cy) in listOf(-10f to -10f, 10f to 10f)) {
            var covered = false
            var i = 0
            while (i < m.size) {
                if (m[i + 2] > 0.99f && m[i + 8] > 0.99f && m[i + 14] > 0.99f) {
                    fun s(ax: Float, ay: Float, bx: Float, by: Float) = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
                    val d1 = s(m[i], m[i + 1], m[i + 6], m[i + 7]); val d2 = s(m[i + 6], m[i + 7], m[i + 12], m[i + 13]); val d3 = s(m[i + 12], m[i + 13], m[i], m[i + 1])
                    if ((d1 > 0 && d2 > 0 && d3 > 0) || (d1 < 0 && d2 < 0 && d3 < 0)) covered = true
                }
                i += 18
            }
            assertFalse("window at $cx,$cy is covered", covered)
        }
        // a strip bent down 25° at both ends reaches below its middle
        val bent = Sheet.build(Sheet.rect(96f, 4f, 2f), emptyList(), 1.2f, 0.3f, listOf(Sheet.Fold(floatArrayOf(32f, 2f), floatArrayOf(32f, -2f), -25f), Sheet.Fold(floatArrayOf(-32f, -2f), floatArrayOf(-32f, 2f), -25f)))
        var lowZ = 0f; var i = 0; while (i < bent.size) { lowZ = minOf(lowZ, bent[i + 2]); i += 6 }
        assertTrue("feet bend down: $lowZ", lowZ < -6f)
    }

    @Test fun holesHaveRealSizes() {
        assertEquals(2.4f, hw.holeDiameter("M2")!!, 1e-4f)
        assertEquals(2.2f, hw.holeDiameter("M2", "close")!!, 1e-4f)
        assertEquals(3.6f, hw.holeDiameter("M3", "loose")!!, 1e-4f)
        assertEquals(mapOf("pin1.5x16-ISO2341" to 1), kit("windmill").hardwareList())
    }

    @Test fun jointsReallyHold() {
        val bp = kit("windmill")
        assertEquals(null, bp.fit(Joint("slot", "finA.t1", "base.s1")))
        // a tab wider than its slot must be caught
        val tight = Blueprint.parse(javaClass.classLoader.getResource("kits/windmill.json")!!.readText().replace("\"len\": 6.3", "\"len\": 5.9"), hw)
        assertTrue(tight.check().any { "slot" in it })
        for (id in ids) println("$id joints: " + kit(id).joints().groupingBy { it.second.kind }.eachCount())
    }

    @Test fun partsGoTogetherInRealOrder() {
        val bp = kit("skylark"); val run = KitRun(bp)
        while (run.step?.place?.any { it.part == "engine" } != true) { for (p in run.loose()) run.place(run.spotsFor(p).first().part); while (run.openFixes().isNotEmpty()) for (f in run.openFixes()) run.fix(f); run.advance() }
        for (p in run.loose()) run.place(run.spotsFor(p).first().part)
        assertEquals(listOf(0), run.openFixes())      // the engine first; the cowling waits
        run.fix(0); assertEquals(listOf(1), run.openFixes())
    }
}
