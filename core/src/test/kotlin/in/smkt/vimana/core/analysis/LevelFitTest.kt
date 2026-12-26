package `in`.smkt.vimana.core.analysis

import kotlin.test.Test
import kotlin.test.assertEquals

class LevelFitTest {
    private fun fit(vararg levels: Double) = LevelFit.of(1000.0, 1100.0, levels.toList()) { it }

    @Test fun aLevelInsideTheRangeLeavesTheScaleAlone() {
        val f = fit(1050.0)
        assertEquals(listOf(1050.0), f.shown)
        assertEquals(1000.0 to 1100.0, f.min to f.max)
    }

    @Test fun aCloseLevelStretchesTheScaleAndAFarOneIsNamedInstead() {
        val f = fit(700.0, 960.0, 1149.0, 1300.0)
        assertEquals(listOf(1149.0, 960.0), f.shown)
        assertEquals(960.0 to 1149.0, f.min to f.max)
        assertEquals(listOf(1300.0), f.above)
        assertEquals(listOf(700.0), f.below)
    }

    @Test fun noLevelsOrAFlatChartChangeNothing() {
        assertEquals(1000.0 to 1100.0, fit().let { it.min to it.max })
        val flat = LevelFit.of(1000.0, 1000.0, listOf(1000.0, 1001.0)) { it }
        assertEquals(listOf(1000.0), flat.shown)
        assertEquals(listOf(1001.0), flat.above)
    }
}
