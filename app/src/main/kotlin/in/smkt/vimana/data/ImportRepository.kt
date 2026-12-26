package `in`.smkt.vimana.data

import androidx.room.withTransaction
import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.CsvImport
import `in`.smkt.vimana.core.portfolio.ImportCheck
import `in`.smkt.vimana.core.portfolio.ImportPlan
import `in`.smkt.vimana.core.portfolio.OverlapChoice
import `in`.smkt.vimana.core.portfolio.RecordedBook
import `in`.smkt.vimana.core.portfolio.RecordedTrade
import `in`.smkt.vimana.data.db.AuditEntryEntity
import `in`.smkt.vimana.data.db.RealisedAdjustmentEntity
import `in`.smkt.vimana.data.db.TransactionEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.db.toCore
import `in`.smkt.vimana.data.db.toEntity
import `in`.smkt.vimana.data.settings.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/** A file read and compared with what is recorded; nothing is saved yet. [choices] are the owner's, by contract key. */
data class ImportPreview(val file: CsvImport.Result, val choices: Map<String, OverlapChoice>, val plan: ImportPlan)

data class ImportOutcome(val added: Int, val replaced: Int)

/** The latest import that still has trades in Vimana. [id] is the time it was made. */
data class ImportBatch(val id: Long, val trades: Int)

/** [lossChangedSince]: the lifetime loss figure was edited after the import, so undoing the import left it alone. */
data class UndoOutcome(val removed: Int, val restored: Int, val lossRestored: Boolean, val lossChangedSince: Boolean)

/**
 * CSV imports. A file is first compared with what is recorded ([preview]); saving it, taking out trades it replaces and moving
 * the carried-forward loss are one database transaction, all audited. [undo] reverses exactly that.
 *
 * No extra table is needed: an import's rows and its loss entry carry the time it was made, and what it replaced is voided
 * with a reason naming that time. Backups therefore keep an import undoable.
 */
class ImportRepository(private val db: VimanaDatabase, private val settings: SettingsRepository, private val clock: () -> Long = System::currentTimeMillis) {

    val latest: Flow<ImportBatch?> = combine(db.audit().observeIds(ENTITY, IMPORTED), db.transactions().observeActive()) { ids, trades ->
        val byTime = trades.filter { it.source == CSV }.groupingBy { it.createdAtMillis }.eachCount()
        ids.firstNotNullOfOrNull { id -> byTime[id]?.let { ImportBatch(id, it) } }
    }

    suspend fun preview(text: String): ImportPreview = preview(CsvImport.parse(text), emptyMap())

    suspend fun preview(file: CsvImport.Result, choices: Map<String, OverlapChoice>): ImportPreview =
        ImportPreview(file, choices, ImportCheck.plan(file, book(), settings.settings.first().costMethod, choices))

    /**
     * Saves exactly what [p] shows. [lossIncludesThem] answers whether the lifetime loss already covers these trades; it is needed
     * when the plan asks ([ImportPlan.loss]). Fails, saving nothing, if anything recorded changed since the preview.
     */
    suspend fun save(p: ImportPreview, lossIncludesThem: Boolean?): ImportOutcome {
        val loss = p.plan.loss
        require(loss == null || lossIncludesThem != null) { "Say first whether your lifetime loss already includes these trades" }
        require(p.plan.rows.isNotEmpty()) { "There is nothing new in this file" }
        return db.withTransaction {
            check(preview(p.file, p.choices).plan == p.plan) { "Your trades changed since the preview. Choose the file again" }
            val at = freshTime()
            db.transactions().voidAllWithAudit(p.plan.replacedIds, replacedBy(at), at)
            val added = db.transactions().importWithAudit(p.plan.rows.map { it.transaction.toEntity(CSV, it.ref, at) }, at)
            check(added == p.plan.rows.size) { "Some trades could not be added" }
            if (loss != null && lossIncludesThem == true) moveLoss(at, loss.startDate.toEpochDay(), loss.ifIncluded)
            audit(at, at, IMPORTED, "$added trades added, ${p.plan.replacedIds.size} replaced" +
                if (loss != null && lossIncludesThem == true) ", lifetime loss ${loss.current} moved to ${loss.ifIncluded}" else "")
            ImportOutcome(added, p.plan.replacedIds.size)
        }
    }

    /** Takes out the trades of import [id], with any corrections made to them, and puts back what it had replaced. */
    suspend fun undo(id: Long): UndoOutcome = db.withTransaction {
        val now = clock()
        val all = db.transactions().all()
        val rows = all.filter { it.source == CSV && it.createdAtMillis == id && it.externalRef != null }.map { it.id }.toSet()
        // A corrected trade keeps its original's place in the day (orderKey), which is how the correction is found.
        val live = all.filter { !it.voided && (it.id in rows || it.orderKey in rows) }.map { it.id }
        check(live.isNotEmpty()) { "This import was already undone" }
        db.transactions().voidAllWithAudit(live, "Import undone", now)
        db.transactions().releaseImportRefs(id, "undone:$now:")
        val back = db.transactions().idsVoidedFor(replacedBy(id))
        back.forEach { db.transactions().markActive(it); audit(now, it, "RESTORE", "Import undone", "transaction") }

        val oldLoss = db.adjustments().idsVoidedFor(replacedBy(id))
        val newLoss = db.adjustments().activeOnce().firstOrNull { it.createdAtMillis == id && LossRecovery.isCarriedForward(it.note) }
        if (newLoss != null) {
            db.adjustments().voidWithAudit(newLoss.id, "Import undone", now)
            oldLoss.forEach { db.adjustments().markActive(it); audit(now, it, "RESTORE", "Import undone", "adjustment") }
        }
        audit(now, id, "UNDO_IMPORT", "${live.size} trades removed, ${back.size} restored")
        UndoOutcome(live.size, back.size, lossRestored = newLoss != null, lossChangedSince = newLoss == null && oldLoss.isNotEmpty())
    }

    private suspend fun moveLoss(at: Long, epochDay: Long, loss: Paise) {
        db.adjustments().activeOnce().filter { LossRecovery.isCarriedForward(it.note) }.forEach {
            check(db.adjustments().voidWithAudit(it.id, replacedBy(at), at)) { "Your lifetime loss changed; try again" }
        }
        val note = "${LossRecovery.CARRIED_FORWARD}: without the trades imported since"
        val id = db.adjustments().insert(RealisedAdjustmentEntity(epochDay = epochDay, amountPaise = -loss.value, note = note, createdAtMillis = at))
        audit(at, id, "CREATE", "${-loss}: $note", "adjustment")
    }

    private suspend fun book(): RecordedBook {
        // Sample data is never part of the owner's figures.
        val (gone, active) = db.transactions().all().filter { it.source != SAMPLE }.partition { it.voided }
        fun ref(t: TransactionEntity) = t.externalRef.takeIf { t.source == CSV }
        return RecordedBook(active.map { RecordedTrade(it.toCore(), ref(it)) }, db.adjustments().activeOnce().map { it.toCore() },
            gone.mapNotNull(::ref).toSet())
    }

    /** A time no earlier import has, so each one can be told apart. */
    private suspend fun freshTime(): Long {
        val last = db.audit().observeIds(ENTITY, IMPORTED).first().firstOrNull() ?: 0L
        return maxOf(clock(), last + 1)
    }

    private suspend fun audit(at: Long, id: Long, action: String, detail: String, entity: String = ENTITY) =
        db.transactions().audit(AuditEntryEntity(atMillis = at, entity = entity, entityId = id, action = action, detail = detail))

    private fun replacedBy(id: Long) = "Replaced by import $id"

    private companion object {
        const val CSV = "CSV"
        const val ENTITY = "import"
        const val IMPORTED = "IMPORT_FILE"
    }
}
