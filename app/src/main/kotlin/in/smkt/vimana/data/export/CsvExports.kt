package `in`.smkt.vimana.data.export

import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.accounting.RealisedEvent
import `in`.smkt.vimana.core.export.Csv
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.RealisedRow
import `in`.smkt.vimana.core.signals.Outcome
import `in`.smkt.vimana.core.signals.ScoredSignal
import `in`.smkt.vimana.core.signals.SignalScorer
import java.math.BigDecimal
import `in`.smkt.vimana.core.signals.TrackerState
import java.util.Locale

/** CSV files the owner can save. Amounts are plain rupees with two decimals (no ₹ sign or grouping) so spreadsheets read them as numbers. */
object CsvExports {
    fun rupees(p: Paise?): String? = p?.let { BigDecimal(it.value).movePointLeft(2).toPlainString() }

    fun realised(rows: List<RealisedRow>): String = Csv.document(
        listOf("Date", "Kind", "Contract", "Quantity", "Side closed", "Gross", "Charges", "Net"),
        rows.sortedBy { it.date }.map { r ->
            listOf(r.date.toString(), r.kind.label, r.instrumentLabel, r.qty.toString(), if (r.wasLong) "Long" else "Short",
                rupees(r.gross), rupees(r.charges), rupees(r.net))
        },
    )

    /** Every realised event in date order with a running lifetime total; the carried-forward loss is marked. */
    fun recovery(events: List<RealisedEvent>): String {
        var total = 0L
        return Csv.document(
            listOf("Date", "Type", "Amount", "Running lifetime realised", "Note"),
            events.sortedBy { it.date }.map { e ->
                total += e.amount.value
                val type = when {
                    LossRecovery.isCarriedForward(e.note) -> "Carried-forward loss"
                    e.note != null -> "Manual entry"
                    else -> "Closed trade"
                }
                listOf(e.date.toString(), type, rupees(e.amount), rupees(Paise(total)), e.note)
            },
        )
    }

    fun tracker(items: List<ScoredSignal>): String = Csv.document(
        listOf("Issued", "Mode", "Rule", "Contract", "Side", "Entry low", "Entry high", "Stop", "T1", "T2", "Status", "Exit reason",
            "Gross", "Charges", "Slippage", "Net", "R"),
        items.sortedBy { it.signal.issuedAt }.map { x ->
            val s = x.signal
            val c = x.outcome as? Outcome.Closed
            listOf(s.issuedAt.atZone(SignalScorer.IST).toLocalDateTime().toString(), s.source.label, s.rules.id, s.instrument.label, s.side.name,
                rupees(s.entryLow), rupees(s.entryHigh), rupees(s.stop), rupees(s.target1), rupees(s.target2),
                TrackerState.of(x.outcome).name, c?.reason?.label,
                rupees(c?.gross), rupees(c?.costs?.fees), rupees(c?.costs?.slippage), rupees(c?.net),
                c?.r?.let { String.format(Locale.ROOT, "%.2f", it) })
        },
    )
}
