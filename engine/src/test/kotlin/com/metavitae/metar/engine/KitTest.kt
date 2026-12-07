package com.metavitae.metar.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class KitTest {
    private val ids = listOf("windmill", "ladybug", "lighthouse")
    private fun kit(id: String) = Blueprint.parse(javaClass.classLoader.getResource("kits/$id.json")!!.readText())

    @Test fun kitsAreSound() {
        val counts = mapOf("windmill" to 8, "ladybug" to 10, "lighthouse" to 12)
        for (id in ids) {
            val bp = kit(id)
            assertEquals(id, bp.id)
            assertEquals("$id problems", emptyList<String>(), bp.check())
            assertEquals(counts[id], bp.pieces.size)
            assertTrue(bp.name.es.isNotBlank())
            println("$id: ${bp.pieces.size} parts, ${bp.steps.size} steps, ${bp.steps.sumOf { it.fixes.size }} fixes")
        }
    }

    @Test fun everyShapeMakesTriangles() {
        for (id in ids) for (p in kit(id).pieces) {
            val m = Shapes.build(p.shape)
            assertTrue("${p.id} empty", m.size >= 18)
            assertEquals(0, m.size % 18)
            assertFalse("${p.id} has NaN", m.any { it.isNaN() })
        }
        assertTrue(Shapes.screw().size > 18)
        assertTrue(Shapes.gear(20f, 12, 3f, 2f).size > 18)
    }

    @Test fun nothingSinksBelowTheTable() {
        for (id in ids) {
            val bp = kit(id)
            for (p in bp.pieces) {
                val pl = bp.placementOf.getValue(p.id)
                val lo = Shapes.lowest(Shapes.build(p.shape), Mat4.placed(pl, bp.tabs[p.id], 1f))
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
                for (f in run.openFixes()) assertTrue(run.fix(f))
                assertTrue(run.advance())
            }
            assertTrue(run.done)
            assertEquals(bp.pieces.size, run.placed.size)
        }
    }

    @Test fun twinPartsFitEachOthersSpots() {
        val run = KitRun(kit("windmill"))
        repeat(3) { for (p in run.loose()) run.place(run.spotsFor(p).first().part); for (f in run.openFixes()) run.fix(f); run.advance() }
        assertEquals(4, run.spotsFor("sail3").size)
        assertTrue(run.place("sail1"))
        assertEquals(3, run.spotsFor("sail3").size)
        assertFalse(run.place("sail1"))
        assertTrue(run.openFixes().isEmpty())   // no screwing until every sail is in
    }

    @Test fun aBuildCanBeResumed() {
        val bp = kit("ladybug"); val a = KitRun(bp)
        for (p in a.loose()) a.place(p); a.fix(0)
        val b = KitRun(bp); b.load(a.save())
        assertEquals(a.save(), b.save())
        assertEquals(listOf(1), b.openFixes())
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
}
