package `in`.smkt.haldesk

import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.first

/** Exact reviewed inventory and actual executed quantities; no simulated fill. */
internal data class NativeClosePlan(val before:FoPositionEntity,val remaining:FoPositionEntity?,
    val record:TradeLedgerEntity,val fullyClosedKey:String?)

internal fun planNativeClose(p:FoPositionEntity,lots:Int,exit:Double,fees:Double,date:LocalDate,
    today:LocalDate=LocalDate.now(ist),id:String=UUID.randomUUID().toString()):NativeClosePlan {
    val j=JSONObject(p.payload)
    val type=j.getString("type");val side=j.optString("side","BUY")
    require(type in listOf("FUT","PE","CE")&&side in listOf("BUY","SELL"))
    val expiry=LocalDate.parse(j.getString("expiry"))
    fun amount(k:String)=(j.opt(k) as? Number)?.toDouble()?:error("Invalid position amount")
    val oldLots=amount("lots");val size=amount("lotSize");val entry=amount("entry")
    require(oldLots in 1.0..10000.0&&oldLots==Math.rint(oldLots)&&size in 1.0..100000.0&&size==Math.rint(size))
    require(lots in 1..oldLots.toInt()){"Close lots exceed the saved position"}
    require(entry.isFinite()&&entry in 0.0..1e7&&(type!="FUT"||entry>0))
    if(type!="FUT")require(amount("strike") in 0.000001..1e7)
    require(exit.isFinite()&&exit in 0.0..1e7&&(type!="FUT"||exit>0)){"Enter the actual exit price"}
    require(fees.isFinite()&&fees in 0.0..1e10){"Enter confirmed actual charges"}
    require(date<=today&&date<=expiry){"Close date exceeds today or contract expiry; reconcile settlement separately"}
    val opened=recordedOpeningDate(j)
    val hasOpening=listOf("opened","openedDate").any{!j.isNull(it)&&j.optString(it).isNotBlank()}
    require(!hasOpening||opened!=null){"Conflicting opening date; reconcile the saved position"}
    require(opened==null||date>=opened){"Close date precedes opening date"}
    require(id.isNotBlank()&&id.length<=100&&!id.contains('/')&&id!="opening")
    val closed=JSONObject(p.payload).put("id",p.id).put("lots",lots)
    val gross=(exit-entry)*lots*size*(if(side=="SELL")-1 else 1)
    val record=JSONObject().put("id",id).put("leg",closed).put("exit",exit).put("kind","close").put("date",date.toString()).put("fees",fees)
    val remaining=if(lots==oldLots.toInt())null else FoPositionEntity(p.id,JSONObject(p.payload).put("lots",oldLots.toInt()-lots).toString())
    val key=if(remaining==null)j.optString("instrumentKey").takeIf{it.matches(Regex("NSE_FO\\|[A-Za-z0-9]+"))} else null
    return NativeClosePlan(p,remaining,TradeLedgerEntity(id,record.toString(),paise(gross),paise(fees)),key)
}

/** Older cumulative fees already cover these dates. Do not silently double-book.
 * The user must reconcile any such close through the historical statement workflow.
 */
internal fun requireNativeCloseAfterChargeCoverage(db:androidx.sqlite.db.SupportSQLiteDatabase,date:LocalDate){
    db.query("SELECT 1 FROM sqlite_master WHERE type='table' AND name='book'").use{if(!it.moveToFirst())return}
    db.query("SELECT payload,digest FROM book WHERE id=1").use{c->
        if(!c.moveToFirst())return
        val raw=c.getString(0)
        val hash=java.security.MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it)}
        check(hash==c.getString(1)){"Original accounting source requires review"}
        val charges=BookValidator.parse(raw).optJSONObject("history")?.optJSONObject("charges")?:return
        require(date>LocalDate.parse(charges.getString("asOf"))){"Date is covered by cumulative charges. Reconcile this close in historical accounting before recording."}
    }
}

internal suspend fun applyNativeClose(dao:BookDao,plan:NativeClosePlan){
    check(dao.removeVersion(plan.before.id,plan.before.payload)==1){"Position changed; review before closing"}
    plan.remaining?.let{dao.save(it)}
    plan.fullyClosedKey?.let{key->
        // A second inventory lot of the same contract can remain open.
        if(dao.positions().first().none{JSONObject(it.payload).optString("instrumentKey")==key})
            dao.cache(CachedSnapshotEntity("closed/"+key,"{}",System.currentTimeMillis()))
    }
    dao.log(plan.record)
}

/** Amount-only statement evidence is not an execution or an inventory close.
 * Keep the original native-only payload shape and require explicit review. */
internal fun planNativeAmountOnlyClose(gross:Double,fees:Double,date:LocalDate,today:LocalDate,
    ledger:List<TradeLedgerEntity>,confirmed:Boolean,id:String):TradeLedgerEntity{
    require(confirmed){"Confirm that this actual closed amount is not already recorded or imported"}
    require(date<=today){"Completed trade date cannot be in the future"}
    require(gross.isFinite() && kotlin.math.abs(gross)<=1e13 && fees.isFinite() && fees in 0.0..1e10){"Invalid gross amount or actual charges"}
    require(id.isNotBlank()&&id.length<=100&&!id.contains('/')&&id!="opening"&&ledger.none{it.id==id})
    val g=paise(gross);val fee=paise(fees)
    // A same-date, same-amount close is ambiguous without execution evidence.
    // Do not silently add another amount-only row, even if the existing
    // amount came from an exact close or imported historical record.
    require(ledger.none{row->
        val j=JSONObject(row.payload)
        (row.id.startsWith("history/")||j.optString("kind")=="close")&&
            j.optString("date")==date.toString()&&row.gross==g&&row.fees==fee
    }){"Matching recorded close found; reconcile against the statement instead of adding another amount"}
    return TradeLedgerEntity(id,JSONObject().put("date",date.toString()).put("kind","close").toString(),g,fee)
}
