package `in`.smkt.haldesk

import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.first

/** Actual completed fills only; planner never executes an order. */
internal data class NativeRollRequest(val id:String,val lots:Int,val key:String,val expiry:LocalDate,
    val strike:Double?,val exit:Double,val entry:Double,val exitFees:Double,val entryFees:Double)
internal data class NativeRollRow(val close:NativeClosePlan,val opened:FoPositionEntity,val openingFee:TradeLedgerEntity)
internal data class NativeRollPlan(val group:String,val date:LocalDate,val before:List<FoPositionEntity>,
    val rows:List<NativeRollRow>,val after:List<FoPositionEntity>){
    val gross:Long get()=rows.fold(0L){n,r->Math.addExact(n,r.close.record.gross)}
    val charges:Long get()=rows.fold(0L){n,r->Math.addExact(n,Math.addExact(r.close.record.fees,r.openingFee.fees))}
}
internal fun eligibleNativeRolloverTargets(p:FoPositionEntity,listed:Collection<NativeMarkIdentity>,today:LocalDate):List<NativeMarkIdentity>{
    val j=JSONObject(p.payload)
    val oldExpiry=LocalDate.parse(j.getString("expiry"))
    return listed.filter{c->
        val expiry=runCatching{LocalDate.parse(c.expiry)}.getOrNull()
        expiry!=null&&expiry>oldExpiry&&expiry>today&&c.type==j.getString("type")&&
            c.lotSize==j.getInt("lotSize")&&c.key!=j.optString("instrumentKey")&&
            (if(c.type=="FUT")c.strike==null else c.strike?.let{it.isFinite()&&it>0}==true)
    }.sortedWith(compareBy<NativeMarkIdentity>{it.expiry}.thenBy{it.strike?:0.0}.thenBy{it.key})
}
internal fun planNativeRollover(before:List<FoPositionEntity>,requests:List<NativeRollRequest>,
    listed:Map<String,NativeMarkIdentity>,date:LocalDate,today:LocalDate=LocalDate.now(ist),
    group:String="roll-"+UUID.randomUUID()):NativeRollPlan{
    require(group.matches(Regex("roll-[A-Za-z0-9-]{1,60}")))
    require(date<=today&&requests.isNotEmpty()&&requests.size<=100)
    require(before.map{it.id}.distinct().size==before.size&&requests.map{it.id}.distinct().size==requests.size)
    require(!before.any{it.id.startsWith(group+"-")}){"Duplicate rollover group"}
    val rows=requests.mapIndexed{i,r->
        val old=before.singleOrNull{it.id==r.id}?:error("Selected position is missing")
        val j=JSONObject(old.payload)
        val type=j.getString("type")
        val side=j.optString("side","BUY")
        val oldExpiry=LocalDate.parse(j.getString("expiry"))
        val target=listed[r.key]?:error("New contract is not independently verified")
        require(target.key==r.key&&target.type==type&&target.expiry==r.expiry.toString()&&target.strike==r.strike&&target.lotSize==j.getInt("lotSize")){"New contract identity or lot size differs; reconcile separately"}
        require(r.expiry>oldExpiry&&r.expiry>today&&r.key!=j.optString("instrumentKey")){"Choose a later listed expiry"}
        require(r.entry.isFinite()&&r.entry in 0.0..1e7&&(type!="FUT"||r.entry>0)){"Enter the actual new entry price"}
        require(r.entryFees.isFinite()&&r.entryFees in 0.0..1e10){"Enter actual opening charges"}
        val link=group+"-"+i
        val close=planNativeClose(old,r.lots,r.exit,r.exitFees,date,today,link+"-close")
        val closeRecord=close.record.copy(payload=JSONObject(close.record.payload).put("note","Linked rollover "+group).toString())
        // Deliberately don't copy old manual mark, stop/target, or broker observation.
        val openedId=link+"-open"
        val p=JSONObject().put("id",openedId).put("type",type).put("side",side)
            .put("expiry",target.expiry).put("lots",r.lots).put("lotSize",target.lotSize)
            .put("entry",r.entry).put("instrumentKey",target.key).put("openedDate",date.toString())
            .put("rolloverGroup",group).put("source","Recorded rollover")
        if(target.strike!=null)p.put("strike",target.strike)
        val feeId=link+"-fee"
        val fee=JSONObject().put("id",feeId).put("kind","fee").put("date",date.toString())
            .put("amount",r.entryFees).put("note","Linked rollover "+group+" opening charges")
        NativeRollRow(close.copy(record=closeRecord),FoPositionEntity(openedId,p.toString()),
            TradeLedgerEntity("journal/"+feeId,fee.toString(),0,paise(r.entryFees)))
    }
    val removed=requests.map{it.id}.toSet()
    val after=before.filterNot{it.id in removed}+rows.mapNotNull{it.close.remaining}+rows.map{it.opened}
    require(after.map{it.id}.distinct().size==after.size)
    return NativeRollPlan(group,date,before.toList(),rows,after)
}
internal fun rollCoverage(positions:List<FoPositionEntity>,today:LocalDate):NominalCoverage =
    nominalCoverage(positions.map{val j=JSONObject(it.payload);ExposureLeg(j.getString("type"),
        j.getString("expiry"),j.getInt("lots"),j.getInt("lotSize"),j.optString("side","BUY"))},today)

/** Caller MUST hold a single Room write transaction and capture recovery first. */
internal suspend fun applyNativeRollover(dao:BookDao,plan:NativeRollPlan){
    check(dao.positions().first()==plan.before){"Saved positions changed; review rollover again"}
    check(dao.ledger().first().none{it.id.startsWith(plan.group+"-")||it.id.startsWith("journal/"+plan.group+"-")}){"Rollover already recorded"}
    for(row in plan.rows){
        applyNativeClose(dao,row.close)
        dao.insertNewPosition(row.opened)
        dao.log(row.openingFee)
    }
    check(dao.positions().first().associateBy{it.id}==plan.after.associateBy{it.id}){"Rollover inventory does not reconcile"}
}
