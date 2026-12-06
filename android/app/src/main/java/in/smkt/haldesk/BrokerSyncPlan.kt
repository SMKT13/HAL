package `in`.smkt.haldesk

import org.json.JSONObject
import java.time.LocalDate

/** A conservative, in-memory proposal. Never writes a book or interprets absence as a close. */
internal data class BrokerSyncPlan(
    val before:List<FoPositionEntity>, val incomingKeys:Set<String>,
    val closedKeys:Set<String>, val writes:List<FoPositionEntity>,
    val review:List<String>, val conflicts:List<String>, val localOnly:Int,
    val reviewedLedger:List<TradeLedgerEntity> = emptyList()
)

private fun contract(j:JSONObject):List<Any>{
    val type=j.getString("type")
    require(type in listOf("FUT","PE","CE")){"Unsupported contract"}
    val expiry=LocalDate.parse(j.getString("expiry")).toString()
    val strike=if(type=="FUT") 0.0 else j.getDouble("strike").also{require(it.isFinite()&&it>0)}
    return listOf(type,expiry,strike)
}
private fun economic(j:JSONObject):List<Any>{
    val side=j.optString("side","BUY")
    require(side in listOf("BUY","SELL"))
    val lots=j.getDouble("lots")
    val size=j.getDouble("lotSize")
    val entry=j.getDouble("entry")
    require(lots in 1.0..10000.0&&lots==Math.rint(lots)&&size in 1.0..100000.0&&size==Math.rint(size))
    require(entry.isFinite()&&entry>=0&&(j.getString("type")!="FUT"||entry>0))
    return contract(j)+listOf(side,lots,size,entry)
}
private fun describe(j:JSONObject):String =
    j.optString("side","BUY")+" HAL "+j.getString("type")+" "+j.getString("expiry")+
    (if(j.getString("type")=="FUT") "" else " strike "+j.getDouble("strike"))+
    " · "+j.getInt("lots")+" × "+j.getInt("lotSize")+" @ ₹"+j.getDouble("entry")

internal fun planBrokerSync(existing:List<FoPositionEntity>,incoming:List<FoPositionEntity>,closedKeys:Set<String>,
    ledger:List<TradeLedgerEntity> = emptyList()):BrokerSyncPlan{
    require(existing.map{it.id}.distinct().size==existing.size)
    require(incoming.map{it.id}.distinct().size==incoming.size){"Duplicate broker contracts"}
    require(incoming.map{contract(JSONObject(it.payload))}.distinct().size==incoming.size){"Duplicate economic broker contracts; reconcile before importing"}
    val writes=mutableListOf<FoPositionEntity>()
    val review=mutableListOf<String>()
    val conflicts=mutableListOf<String>()
    val matched=mutableSetOf<String>()
    for(row in incoming){
        val j=JSONObject(row.payload)
        require(row.id.matches(Regex("NSE_FO\\|[A-Za-z0-9]+"))&&j.optString("instrumentKey")==row.id)
        val economics=economic(j)
        val candidates=existing.filter{
            val p=JSONObject(it.payload)
            p.optString("instrumentKey")==row.id||it.id==row.id||contract(p)==contract(j)
        }
        val label=describe(j)
        if(row.id in closedKeys){conflicts+="Previously closed contract returned: "+label;continue}
        if(candidates.size>1){conflicts+="Multiple local matches: "+label;continue}
        val prev=candidates.singleOrNull()
        if(prev==null){
            j.put("id",row.id)
            val next=FoPositionEntity(row.id,j.toString())
            if(runCatching{requireNativePositionCorrectionSafe(null,next,ledger)}.isFailure){
                conflicts+="Recorded execution identity requires reconciliation: "+label;continue
            }
            writes+=next
            review+="Add new recorded position: "+label
            continue
        }
        if(!matched.add(prev.id)){conflicts+="Multiple broker contracts match one local position: "+label;continue}
        val p=JSONObject(prev.payload)
        val key=p.optString("instrumentKey","").takeUnless{it=="null"}.orEmpty()
        if(economic(p)!=economics || (key.isNotBlank()&&key!=row.id)){
            conflicts+="Reconcile locally — saved: "+describe(p)+"; broker: "+label
            continue
        }
        if(key.isBlank()){
            // Link the exact contract only. Preserve every saved economic field and note.
            p.put("instrumentKey",row.id)
            val next=FoPositionEntity(prev.id,p.toString())
            if(runCatching{requireNativePositionCorrectionSafe(prev,next,ledger)}.isFailure){
                conflicts+="Linked execution or rollover requires reconciliation before attaching contract: "+label;continue
            }
            writes+=next
            review+="Link exact matching saved position: "+label
        }else review+="Already matched; no change: "+label
    }
    val localOnly=existing.count{it.id !in matched}
    if(localOnly>0)review+="$localOnly saved position(s) without a unique match will be preserved. Reconcile separately."
    if(incoming.isEmpty())review+="No HAL positions returned. Existing records remain unchanged."
    return BrokerSyncPlan(existing.toList(),incoming.map{it.id}.toSet(),closedKeys.toSet(),writes.toList(),review.toList(),conflicts.toList(),localOnly,ledger.toList())
}

internal fun validateBrokerApproval(plan:BrokerSyncPlan,current:List<FoPositionEntity>,closed:Set<String>,ageMs:Long,
    ledger:List<TradeLedgerEntity> = emptyList()){
    require(ageMs in 0..120000){"Preview expired; retrieve a fresh broker review"}
    require(plan.conflicts.isEmpty()&&plan.writes.isNotEmpty()){"No safe changes to apply; reconcile differences first"}
    require(current==plan.before&&closed==plan.closedKeys&&ledger==plan.reviewedLedger){"Saved positions or ledger changed; retrieve a fresh broker review"}
    val byId=current.associateBy{it.id}
    for(row in plan.writes)requireNativePositionCorrectionSafe(byId[row.id],row,ledger)
}
