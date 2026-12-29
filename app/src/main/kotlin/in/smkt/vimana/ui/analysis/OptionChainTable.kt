package `in`.smkt.vimana.ui.analysis

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.core.market.OptionChain
import `in`.smkt.vimana.core.market.OptionChainRow
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.ui.common.PillTabs
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.util.Locale
import `in`.smkt.vimana.ui.portfolio.rememberOpenForm

/*
 * Option chain in the HAL Equity Desk layout (1.7.1): calls on the left, the strike in the middle, puts on the right,
 * open-interest bars, in-the-money shading and the ATM row marked. Tapping a strike offers to track a CE or PE leg.
 */

@Composable
internal fun ChainTable(chain: OptionChain, onPick: (Prefill) -> Unit) {
    var show by rememberSaveable { mutableStateOf(false) }
    CardAction(onClick = { show = !show }) { Text(if (show) "Hide option chain" else "Show option chain (tap a strike to track)") }
    if (!show) return
    var picked by rememberOpenForm(chain.rows) { it.strike.value.toString() }
    var full by rememberSaveable { mutableStateOf(false) }
    var allStrikes by rememberSaveable { mutableStateOf(false) }
    val atm = chain.rows.minByOrNull { kotlin.math.abs(it.strike.value - chain.underlyingPrice.value) }?.strike
    val atmIndex = chain.rows.indexOfFirst { it.strike == atm }.coerceAtLeast(0)
    val rows = if (allStrikes) chain.rows else
        chain.rows.subList((atmIndex - NEAR_STRIKES).coerceAtLeast(0), (atmIndex + NEAR_STRIKES + 1).coerceAtMost(chain.rows.size))

    // Desk controls: which columns, and the strikes around the money or all of them.
    PillTabs(listOf(false, true), full, { if (it) "All columns" else "OI & LTP" }, { full = it })
    PillTabs(listOf(false, true), allStrikes, { if (it) "All ${chain.rows.size} strikes" else "±$NEAR_STRIKES strikes" }, { allStrikes = it })
    val maxOi = rows.maxOfOrNull { maxOf(it.callOi ?: 0L, it.putOi ?: 0L) }?.takeIf { it > 0 }
    val ctx = ChainContext(chain.underlyingPrice, atm, maxOi)
    if (full) {
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            SideHeader(chain, Modifier.width((CELL * HEADERS.size).dp))
            ChainRow(HEADERS.map { ChainCell(it) }, header = true, fixed = true)
            rows.forEach { r ->
                ChainRow(fullCells(r), ctx, r, fixed = true, onClick = { picked = r })
            }
        }
    } else {
        Column(Modifier.fillMaxWidth()) {
            SideHeader(chain, Modifier.fillMaxWidth())
            ChainRow(COMPACT_HEADERS.map { ChainCell(it) }, header = true)
            rows.forEach { r ->
                ChainRow(compactCells(r), ctx, r, onClick = { picked = r })
            }
        }
    }
    Text("Chain as of ${TIME_FMT.format(chain.stamp.asOf.atZone(IST))} · ${chain.stamp.source}. Lot ${chain.lotSize}. " +
        "Shaded cells are in the money; bars show open interest.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    picked?.let { r ->
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text("Track ${IndianFormat.price(r.strike)} ${chain.expiry.format(EXPIRY)}") },
            text = { Text("Pick the leg. You enter your traded price on the next screen.") },
            confirmButton = {
                TextButton(onClick = {
                    picked = null
                    onPick(Prefill("Track ${IndianFormat.price(r.strike)} CE", draft("CE", chain.expiry, r.strike, chain.lotSize), r.callLtp))
                }) { Text("Call (CE)") }
            },
            dismissButton = {
                TextButton(onClick = {
                    picked = null
                    onPick(Prefill("Track ${IndianFormat.price(r.strike)} PE", draft("PE", chain.expiry, r.strike, chain.lotSize), r.putLtp))
                }) { Text("Put (PE)") }
            },
        )
    }
}

/** Calls in emerald on the left, the strike column, puts in red on the right, each side with its total open interest. */
@Composable
private fun SideHeader(chain: OptionChain, modifier: Modifier) {
    val v = LocalVimanaColors.current
    val calls = chain.rows.mapNotNull { it.callOi }.takeIf { it.isNotEmpty() }?.sum()
    val puts = chain.rows.mapNotNull { it.putOi }.takeIf { it.isNotEmpty() }?.sum()
    val style = MaterialTheme.typography.labelSmall
    Row(modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("CALLS" + (calls?.let { " · OI ${IndianFormat.compact(it)}" } ?: ""), style = style, color = v.gain,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
        Text("PUTS" + (puts?.let { " · OI ${IndianFormat.compact(it)}" } ?: ""), style = style, color = v.loss,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
    }
}

private enum class Side { CALL, STRIKE, PUT }

/** One cell: its text, which side it belongs to, and an open-interest bar for the OI columns. */
private data class ChainCell(val text: String, val side: Side = Side.STRIKE, val oi: Long? = null)

private data class ChainContext(val underlying: Paise, val atm: Paise?, val maxOi: Long?)

private fun compactCells(r: OptionChainRow) = listOf(
    ChainCell(r.callOi?.let(IndianFormat::compact) ?: "–", Side.CALL, r.callOi),
    ChainCell(r.callLtp?.let(IndianFormat::price) ?: "–", Side.CALL),
    ChainCell(strikeText(r.strike)),
    ChainCell(r.putLtp?.let(IndianFormat::price) ?: "–", Side.PUT),
    ChainCell(r.putOi?.let(IndianFormat::compact) ?: "–", Side.PUT, r.putOi),
)

private fun fullCells(r: OptionChainRow) = listOf(
    ChainCell(r.callOi?.let(IndianFormat::compact) ?: "–", Side.CALL, r.callOi),
    ChainCell(r.callOiChange?.let { signedCompact(it) } ?: "–", Side.CALL),
    ChainCell(r.callIv?.let(::iv) ?: "–", Side.CALL),
    ChainCell(r.callLtp?.let(IndianFormat::price) ?: "–", Side.CALL),
    ChainCell(strikeText(r.strike)),
    ChainCell(r.putLtp?.let(IndianFormat::price) ?: "–", Side.PUT),
    ChainCell(r.putIv?.let(::iv) ?: "–", Side.PUT),
    ChainCell(r.putOiChange?.let { signedCompact(it) } ?: "–", Side.PUT),
    ChainCell(r.putOi?.let(IndianFormat::compact) ?: "–", Side.PUT, r.putOi),
)

@Composable
private fun ChainRow(
    cells: List<ChainCell>, ctx: ChainContext? = null, row: OptionChainRow? = null,
    header: Boolean = false, fixed: Boolean = false, onClick: (() -> Unit)? = null,
) {
    val v = LocalVimanaColors.current
    val atm = row != null && row.strike == ctx?.atm
    val description = row?.let { "Strike ${IndianFormat.price(it.strike)}${if (atm) ", at the money" else ""}" }
    val m = Modifier
        .then(if (fixed) Modifier else Modifier.fillMaxWidth())
        .then(if (atm) Modifier.background(v.info.copy(alpha = ATM_ALPHA)) else Modifier)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = "Track a leg at this strike", onClick = onClick) else Modifier)
        .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
    Column {
        if (!header) HorizontalDivider(color = v.cardBorder)
        Row(m.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            cells.forEach { c ->
                val width = if (fixed) Modifier.width(CELL.dp) else Modifier.weight(if (c.side == Side.STRIKE) STRIKE_WEIGHT else 1f)
                CellBox(c, cellTint(c, row, ctx), oiShare(c, ctx), header, atm, width)
            }
        }
    }
}

/** Strike column on slate; in-the-money cells tinted (a call below the underlying, a put above it). */
@Composable
private fun cellTint(c: ChainCell, row: OptionChainRow?, ctx: ChainContext?): Color {
    val v = LocalVimanaColors.current
    val itm = row != null && ctx != null &&
        if (c.side == Side.CALL) row.strike.value < ctx.underlying.value else row.strike.value > ctx.underlying.value
    return when {
        c.side == Side.STRIKE -> MaterialTheme.colorScheme.surfaceVariant
        !itm -> Color.Transparent
        c.side == Side.CALL -> v.gainSoft.copy(alpha = ITM_ALPHA)
        else -> v.lossSoft.copy(alpha = ITM_ALPHA)
    }
}

/** This cell's open interest as a share of the largest shown, for its bar; 0 when it has none. */
private fun oiShare(c: ChainCell, ctx: ChainContext?): Float {
    val oi = c.oi
    val max = ctx?.maxOi
    return if (oi == null || max == null) 0f else (oi.toFloat() / max).coerceIn(0f, 1f)
}

@Composable
private fun CellBox(c: ChainCell, tint: Color, bar: Float, header: Boolean, atm: Boolean, modifier: Modifier = Modifier) {
    val v = LocalVimanaColors.current
    val barColor = (if (c.side == Side.CALL) v.gain else v.loss).copy(alpha = BAR_ALPHA)
    val strike = c.side == Side.STRIKE
    val cell = modifier
        .fillMaxHeight()
        .background(tint)
        .drawBehind {
            if (bar > 0f) {
                val w = size.width * bar
                // Calls grow from the strike side leftwards, puts from the strike side rightwards.
                val x = if (c.side == Side.CALL) size.width - w else 0f
                drawRect(barColor, topLeft = Offset(x, size.height * BAR_INSET), size = Size(w, size.height * (1 - 2 * BAR_INSET)))
            }
        }
        .padding(horizontal = 2.dp, vertical = 6.dp)
    // Shrinks to fit rather than cutting a price ("1,234.50") in a narrow column.
    val fit = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = if (header) 11.sp else 12.sp)
    val number = MaterialTheme.typography.labelMedium.merge(NumberStyle)
    Box(cell, contentAlignment = Alignment.Center) {
        if (strike && atm) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(c.text, style = number, fontWeight = FontWeight.SemiBold, maxLines = 1, autoSize = fit)
                Text("ATM", style = MaterialTheme.typography.labelSmall, color = v.info, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Text(
                c.text, textAlign = TextAlign.Center, maxLines = 1, autoSize = fit,
                style = if (header) MaterialTheme.typography.labelSmall else number,
                fontWeight = if (strike && !header) FontWeight.SemiBold else null,
                color = if (header) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** Strikes are whole rupees almost always: "4,650" rather than "4,650.00", so the column fits a 320dp phone. */
private fun strikeText(p: Paise) = IndianFormat.price(p).removeSuffix(".00")
private fun iv(x: Double) = String.format(Locale.ROOT, "%.1f", x * PCT)
private fun signedCompact(x: Long) = (if (x > 0) "+" else "") + IndianFormat.compact(x)
private val HEADERS = listOf("Call OI", "Chg", "IV", "LTP", "Strike", "LTP", "IV", "Chg", "Put OI")
private val COMPACT_HEADERS = listOf("OI", "LTP", "Strike", "LTP", "OI")
private const val NEAR_STRIKES = 6
private const val STRIKE_WEIGHT = 1.1f
private const val ATM_ALPHA = 0.12f
private const val ITM_ALPHA = 0.55f
private const val BAR_ALPHA = 0.28f
private const val BAR_INSET = 0.18f
private val TIME_FMT = java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH)
private const val CELL = 64
private const val PCT = 100.0
