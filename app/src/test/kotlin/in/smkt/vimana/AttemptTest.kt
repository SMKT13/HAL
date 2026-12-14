package `in`.smkt.vimana

import `in`.smkt.vimana.data.attempt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Follow-up refresh steps report failures instead of hiding them, and never swallow cancellation. */
class AttemptTest {
    @Test fun successReturnsNull() = runTest { assertNull(attempt("Signals") { }) }

    @Test fun failureIsReportedWithItsName() = runTest {
        assertEquals("Signals: option chain missing", attempt("Signals") { error("option chain missing") })
    }

    @Test fun failureWithoutMessageUsesTheErrorType() = runTest {
        assertEquals("Alerts: NullPointerException", attempt("Alerts") { throw NullPointerException() })
    }

    @Test(expected = CancellationException::class)
    fun cancellationIsRethrown() = runTest { attempt("Alerts") { throw CancellationException("stop") } }
}
