package `in`.smkt.vimana.data

import `in`.smkt.vimana.core.charges.FeeRates
import `in`.smkt.vimana.core.charges.FeeSegment
import `in`.smkt.vimana.data.db.FeeScheduleEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import java.time.LocalDate

/**
 * Dated F&O charge rates kept in the database, so a result is always charged at the rates of its own
 * trade day. Seeds the built-in schedule once (and again after a restore from an older backup).
 */
class ChargesRepository(private val db: VimanaDatabase, private val clock: () -> Long = System::currentTimeMillis) {

    /** Adds any built-in rows that are missing. Rows already stored (including owner edits) are kept. */
    suspend fun ensureSeeded(): Int = db.feeSchedule().addWithAudit(FeeRates.DEFAULTS.map { it.toEntity() }, clock())

    suspend fun schedule(): List<FeeRates> {
        ensureSeeded()
        return db.feeSchedule().all().mapNotNull { it.toRates() }
    }

    /** Sets brokerage per order from [from] onward by adding a new dated row per segment (older days keep their rate). */
    suspend fun setBrokerage(perOrderPaise: Long, from: LocalDate): Int {
        val current = schedule()
        val rows = FeeSegment.entries.mapNotNull { seg ->
            FeeRates.inForce(current, seg, from)?.copy(effectiveFrom = from, brokeragePerOrderPaise = perOrderPaise,
                sourceNote = "Brokerage set to ${perOrderPaise}p per order by owner")
        }
        return db.feeSchedule().addWithAudit(rows.map { it.toEntity() }, clock())
    }

    private fun FeeRates.toEntity() = FeeScheduleEntity(
        segment = segment.name, effectiveFromEpochDay = effectiveFrom.toEpochDay(), brokeragePerOrderPaise = brokeragePerOrderPaise,
        sttSellPpb = sttSellPpb, exchangePpb = exchangePpb, sebiPpb = sebiPpb, stampBuyPpb = stampBuyPpb, ipftPpb = ipftPpb,
        gstPpb = gstPpb, sourceNote = sourceNote, createdAtMillis = 0,
    )

    private fun FeeScheduleEntity.toRates(): FeeRates? = runCatching {
        FeeRates(FeeSegment.valueOf(segment), LocalDate.ofEpochDay(effectiveFromEpochDay), brokeragePerOrderPaise, sttSellPpb,
            exchangePpb, sebiPpb, stampBuyPpb, ipftPpb, gstPpb, sourceNote)
    }.getOrNull()
}
