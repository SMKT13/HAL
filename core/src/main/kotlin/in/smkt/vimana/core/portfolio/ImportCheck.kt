package `in`.smkt.vimana.core.portfolio

import `in`.smkt.vimana.core.accounting.AccountingEngine
import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.core.accounting.Ledger
import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.accounting.RealisedAdjustment
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate

/** What to do with a contract that has trades both in Vimana and in the file. */
enum class OverlapChoice(val label: String) { KEEP_MINE("Keep mine"), USE_FILE("Use the file's"), ADD_BOTH("Add both") }

/** A trade already in Vimana. [ref] is its import reference; null for trades typed in. */
data class RecordedTrade(val transaction: Transaction, val ref: String?)

/** What is in Vimana before an import. [removedRefs]: references of imported trades the owner removed since. */
data class RecordedBook(
    val trades: List<RecordedTrade>,
    val adjustments: List<RealisedAdjustment> = emptyList(),
    val removedRefs: Set<String> = emptySet(),
)

/** One contract's trades on one side of the comparison: booked result after charges and what is still open. */
data class ContractTrades(val count: Int, val net: Paise, val openQty: Int)

data class Overlap(val key: String, val label: String, val mine: ContractTrades, val file: ContractTrades, val choice: OverlapChoice)

/**
 * How the carried-forward loss is affected. [current] is the loss as entered (positive = loss). [change] is the net result
 * the import adds before [startDate]: if [current] already covers those trades it has to move by the same amount, to [ifIncluded].
 */
data class LossImpact(val startDate: LocalDate, val current: Paise, val change: Paise) {
    /** Below zero when the trades lost more than [current]: the rest of the owner's history was then a profit. */
    val ifIncluded: Paise get() = current + change
}

/** What the import changes in the booked figures, worked out by the accounting engine before and after it. */
data class ImportEffect(
    val gross: Paise,
    val charges: Paise,
    val closedTrades: Int,
    val firstDate: LocalDate?,
    val lastDate: LocalDate?,
    /** Contracts in the file that are still open afterwards, with their quantity (negative = sold). */
    val stillOpen: List<Pair<String, Int>>,
    val lifetimeBefore: Paise,
) {
    val net: Paise get() = gross - charges
    val lifetimeAfter: Paise get() = lifetimeBefore + net
}

/** Exactly what an import would save. Nothing is saved until the owner confirms it. */
data class ImportPlan(
    val rows: List<CsvImport.Row>,
    /** Trades already in Vimana that the file's trades take the place of. */
    val replacedIds: List<Long>,
    val overlaps: List<Overlap>,
    val alreadyImported: Int,
    val removedEarlier: Int,
    /** Rows left out because the owner's own trades are kept. */
    val leftOut: Int,
    val errors: List<CsvImport.Error>,
    val effect: ImportEffect,
    /** Null when there is no carried-forward loss, or nothing in the import is dated before it. */
    val loss: LossImpact?,
    /** Other P&L entries typed in by hand (not the carried-forward loss); they may cover the same trades. */
    val otherEntries: Int,
)

/**
 * Compares a CSV file with what is already recorded, so the same trade or loss is not counted twice.
 * Pure: the same inputs always give the same plan, so the plan shown can be checked again when it is saved.
 */
object ImportCheck {
    fun plan(file: CsvImport.Result, book: RecordedBook, method: CostMethod, choices: Map<String, OverlapChoice> = emptyMap()): ImportPlan {
        val stored = book.trades.mapNotNull { it.ref }.toSet()
        val fileRefs = file.rows.map { it.ref }.toSet()
        // A reference used twice in one file is stored once, like the database does.
        val unseen = file.rows.distinctBy { it.ref }.filter { it.ref !in stored }
        val (removed, fresh) = unseen.partition { it.ref in book.removedRefs }

        val mine = book.trades.filter { it.ref == null || it.ref !in fileRefs }.groupBy { it.transaction.instrument.key }
        val inFile = file.rows.groupBy { it.transaction.instrument.key }
        val overlaps = fresh.map { it.transaction.instrument.key }.distinct().filter { it in mine }.map { k ->
            val own = mine.getValue(k).map { it.transaction }
            val theirs = inFile.getValue(k).map { it.transaction }
            Overlap(k, own.first().instrument.label, contract(own, method), contract(theirs, method), choices[k] ?: suggest(own, theirs))
        }
        val choice = overlaps.associate { it.key to it.choice }
        val rows = fresh.filter { choice[it.transaction.instrument.key] != OverlapChoice.KEEP_MINE }
        val replaced = overlaps.filter { it.choice == OverlapChoice.USE_FILE }.flatMap { o -> mine.getValue(o.key).map { it.transaction.id } }

        val engine = AccountingEngine(method)
        val before = engine.process(book.trades.map { it.transaction }, book.adjustments)
        val after = engine.process(merged(book, rows, replaced.toSet()), book.adjustments)
        return ImportPlan(
            rows = rows, replacedIds = replaced, overlaps = overlaps,
            alreadyImported = file.rows.size - unseen.size, removedEarlier = removed.size, leftOut = fresh.size - rows.size,
            errors = file.errors, effect = effect(rows, before, after), loss = lossImpact(book.adjustments, before, after),
            otherEntries = book.adjustments.count { !LossRecovery.isCarriedForward(it.note) },
        )
    }

    /** The recorded trades without [replaced], then the file's rows in file order, as the database will number them. */
    private fun merged(book: RecordedBook, rows: List<CsvImport.Row>, replaced: Set<Long>): List<Transaction> {
        val next = (book.trades.maxOfOrNull { it.transaction.id } ?: 0L) + 1
        return book.trades.map { it.transaction }.filter { it.id !in replaced } +
            rows.mapIndexed { i, r -> r.transaction.copy(id = next + i, sequence = next + i) }
    }

    private fun contract(trades: List<Transaction>, method: CostMethod): ContractTrades {
        val l = AccountingEngine(method).process(trades.mapIndexed { i, t -> t.copy(id = i.toLong(), sequence = i.toLong()) })
        return ContractTrades(trades.size, l.tradeRealisedNet, trades.sumOf { it.signedQty })
    }

    /**
     * Likely the same trades when one is on the same day and side, or when the file holds the contract's whole story from
     * flat to flat. Otherwise the file looks like a later instalment (such as today's exit from a position held), so both count.
     */
    private fun suggest(own: List<Transaction>, theirs: List<Transaction>): OverlapChoice {
        val days = own.map { it.date to it.side }.toSet()
        val same = theirs.any { (it.date to it.side) in days } || theirs.sumOf { it.signedQty } == 0
        return if (same) OverlapChoice.KEEP_MINE else OverlapChoice.ADD_BOTH
    }

    private fun effect(rows: List<CsvImport.Row>, before: Ledger, after: Ledger): ImportEffect {
        val keys = rows.map { it.transaction.instrument.key }.toSet()
        return ImportEffect(
            gross = Paise(after.matches.sumOf { it.grossPnl.value } - before.matches.sumOf { it.grossPnl.value }),
            charges = Paise(after.matches.sumOf { it.charges.value } - before.matches.sumOf { it.charges.value }),
            closedTrades = after.matches.distinctBy { it.closeTxnId }.size - before.matches.distinctBy { it.closeTxnId }.size,
            firstDate = rows.minOfOrNull { it.transaction.date }, lastDate = rows.maxOfOrNull { it.transaction.date },
            stillOpen = after.openPositions.filter { it.instrument.key in keys }.map { it.instrument.label to it.netQty },
            lifetimeBefore = before.lifetimeRealised,
        )
    }

    private fun lossImpact(adjustments: List<RealisedAdjustment>, before: Ledger, after: Ledger): LossImpact? {
        val carried = adjustments.filter { LossRecovery.isCarriedForward(it.note) }
        val start = carried.minOfOrNull { it.date } ?: return null
        fun net(l: Ledger) = l.matches.filter { it.date.isBefore(start) }.sumOf { it.netPnl.value }
        val change = Paise(net(after) - net(before))
        return if (change.value == 0L) null else LossImpact(start, Paise(-carried.sumOf { it.amount.value }), change)
    }
}
