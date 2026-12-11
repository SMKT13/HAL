package `in`.smkt.vimana.core.strategy

import `in`.smkt.vimana.core.money.Paise
import java.time.Instant
import kotlin.test.*

class ExitAlertsTest {
    private fun plan(dir: Direction, sl: String, t1: String, t2: String) =
        TradePlan(1, StrategyVersion.ORIGINAL_V1, "Breakout", dir, Paise.of(if (dir == Direction.LONG) "5000" else "5000"), Paise.of(sl), Paise.of(t1), Paise.of(t2), Instant.EPOCH)
    private val long = plan(Direction.LONG, "4900", "5150", "5300")
    private val short = plan(Direction.SHORT, "5100", "4850", "4700")
    private fun k(p: TradePlan, px: String, t1: Boolean) = ExitAlerts.check(p, Paise.of(px), t1)?.kind

    @Test fun longRules() {
        assertNull(k(long, "5050", false))
        assertEquals(ExitAlerts.Kind.STOP_LOSS, k(long, "4900", false))
        assertEquals(ExitAlerts.Kind.STOP_LOSS, k(long, "4850", false))
        assertEquals(ExitAlerts.Kind.T1_REACHED, k(long, "5150", false))
        assertNull(k(long, "5200", true), "between T1 and T2 after T1: hold")
        assertEquals(ExitAlerts.Kind.T1_FALLBACK, k(long, "5149", true))
        assertEquals(ExitAlerts.Kind.T1_FALLBACK, k(long, "4850", true), "after T1 the exit is at T1, not the stop")
        assertEquals(ExitAlerts.Kind.TARGET_2, k(long, "5300", false))
    }

    @Test fun shortRulesMirror() {
        assertNull(k(short, "4950", false))
        assertEquals(ExitAlerts.Kind.STOP_LOSS, k(short, "5100", false))
        assertEquals(ExitAlerts.Kind.T1_REACHED, k(short, "4850", false))
        assertEquals(ExitAlerts.Kind.T1_FALLBACK, k(short, "4851", true))
        assertEquals(ExitAlerts.Kind.TARGET_2, k(short, "4690", true))
    }

    @Test fun incompletePlanGivesNoAlert() {
        val p = long.copy(target2 = null)
        assertNull(ExitAlerts.check(p, Paise.of("4000"), false))
    }
}
