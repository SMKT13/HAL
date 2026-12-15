package `in`.smkt.vimana

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.risk.Leg
import `in`.smkt.vimana.core.risk.PayoffCurve
import `in`.smkt.vimana.ui.portfolio.PayoffContent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2400dp")
class PayoffScreenTest {
    @get:Rule val rule = createComposeRule()

    private val today = LocalDate.of(2026, 12, 11)
    private val expiry = LocalDate.of(2026, 12, 29)
    private val fut = Instrument("HAL", InstrumentType.FUTURE, expiry, lotSize = 150)
    private val put = Instrument("HAL", InstrumentType.PUT, expiry, Paise.of("4400"), 150)
    private val curve = PayoffCurve.of(
        listOf(Leg(fut, 300, Paise.of("4927.35") * 300), Leg(put, 300, Paise.of("29.45") * 300)),
        Paise.of("4805.20"), mapOf(fut.key to Paise.of("4805.20"), put.key to Paise.of("10.00")), today, Paise.of("500"),
    )!!

    @Test fun showsBoundsBreakevenAndLossLeftWhenMovingToExpiry() {
        rule.setContent { MaterialTheme { PayoffContent(curve, Paise.of("500000"), "HAL futures") } }
        rule.onNodeWithText("Max loss").assertIsDisplayed()
        rule.onNodeWithText("Unlimited").assertIsDisplayed() // max profit of a long future with a put
        rule.onNodeWithText("4,956.80").assertIsDisplayed() // the single breakeven
        // Price slider to +5% (5045.46), days slider to expiry: exact payoff (5045.46 − 4956.80) × 300 = +26,598.
        // Loss left = 5,00,000 − (26,598 − 500 paid to open) = 4,73,902.
        rule.onNodeWithContentDescription("Price change").performSemanticsAction(SemanticsActions.SetProgress) { it(5f) }
        rule.onNodeWithContentDescription("Days from today").performSemanticsAction(SemanticsActions.SetProgress) { it(18f) }
        rule.onNodeWithText("Expiry (18)").assertIsDisplayed()
        rule.onNodeWithText("+₹26,598").assertIsDisplayed()
        rule.onNodeWithText("If you closed everything then, loss left would be ₹4,73,902 before closing charges (now ₹5,00,000).").assertIsDisplayed()
    }

    @Test fun withoutAnOptionPriceShowsTheExactExpiryValueAndNoDaysSlider() {
        val noPut = PayoffCurve.of(
            listOf(Leg(fut, 300, Paise.of("4927.35") * 300), Leg(put, 300, Paise.of("29.45") * 300)),
            Paise.of("4805.20"), mapOf(fut.key to Paise.of("4805.20")), today,
        )!!
        rule.setContent { MaterialTheme { PayoffContent(noPut, Paise.ZERO, "HAL futures") } }
        rule.onNodeWithText("Days from today").assertDoesNotExist()
        // At expiry, 4805.20: (4805.20 − 4927.35 − 29.45) × 300 = −45,480.
        rule.onNodeWithText("−₹45,480").assertIsDisplayed()
    }
}
