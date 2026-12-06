package `in`.smkt.haldesk

import org.json.JSONObject
import java.time.LocalDate
import java.time.Instant
import java.math.BigDecimal
import java.math.RoundingMode

/** Explicit session review, never an execution, inferred settlement or ledger write.
 * Separate entry bases must remain distinct IDs, including native short/call legs.
 */
internal data class SessionContract(val id:String,val type:String,val side:String,val expiry:LocalDate,
    val strike:Double?,val lotSize:Int,val entry:Double,val key:String?,val opened:LocalDate?) {
    val sign get()=if(side=="SELL")-1 else 1
}
internal data class SessionInventoryRow(val contract:SessionContract,val openLots:Int=0,val closedLots:Int=0,
    val closedGross:BigDecimal=BigDecimal.ZERO){
    val totalLots get()=Math.addExact(openLots,closedLots)
}
internal data class NativeSessionInventory(val day:LocalDate,val positions:List<FoPositionEntity>,
    val ledger:List<TradeLedgerEntity>,val rows:List<SessionInventoryRow>,val recordedFees:Long)
internal data class NativeSessionInput(val id:String,val openingLots:Int,val priorMark:Double?)
internal data class NativeSessionReview(val inventory:NativeSessionInventory,val priorDate:LocalDate,
    val charges:Long,val rows:List<NativeSessionInput>)
internal data class NativeSessionPnl(val gross:Long?,val charges:Long?,val net:Long?,val reason:String)

private fun dayAt(now:Long)=Instant.ofEpochMilli(now).atZone(ist).toLocalDate()
private fun decimal(n:Double)=BigDecimal.valueOf(n)
private fun cents(n:BigDecimal)=n.movePointRight(2).setScale(0,RoundingMode.HALF_UP).longValueExact()
private fun number(j:JSONObject,k:String):Double {
    val n=(j.opt(k) as? Number)?.toDouble()?:error("Missing numeric "+k)
    require(n.isFinite()){"Invalid "+k};return n
}
private fun price(j:JSONObject,k:String,type:String):Double=number(j,k).also{
    require(it in 0.0..1e7&&(type!="FUT"||it>0)){"Invalid contract price"}
}
private fun count(j:JSONObject,k:String,max:Int):Int=number(j,k).also{
    require(it in 1.0..max.toDouble()&&it==Math.rint(it)){"Invalid contract quantity"}
}.toInt()
private fun money(n:Double)=decimal(n).also{require(n.isFinite()&&n in 0.0..1e12)}.let(::cents)
private fun pnl(c:SessionContract,mark:Double,lots:Int)=decimal(mark).subtract(decimal(c.entry))
    .multiply(BigDecimal.valueOf(lots.toLong()*c.lotSize*c.sign))

private fun contract(id:String,j:JSONObject,day:LocalDate):SessionContract{
    val type=j.getString("type");val side=j.optString("side","BUY")
    require(id.isNotBlank()&&type in listOf("FUT","PE","CE")&&side in listOf("BUY","SELL"))
    val expiry=LocalDate.parse(j.getString("expiry"))
    val opened=recordedOpeningDate(j)
    val hasOpening=listOf("opened","openedDate").any{!j.isNull(it)&&j.optString(it).isNotBlank()}
    require(!hasOpening||opened!=null){"Invalid or conflicting opening date"}
    require(opened==null||(opened<=day&&opened<=expiry)){"Invalid opening date"}
    val key=j.optString("instrumentKey","").takeUnless{it.isBlank()||it=="null"}
    if(key!=null)require(key.matches(Regex("NSE_FO\\|[A-Za-z0-9]+"))){"Invalid instrument identity"}
    return SessionContract(id,type,side,expiry,if(type=="FUT")null else number(j,"strike").also{require(it in 0.000001..1e7)},
        count(j,"lotSize",100000),price(j,"entry",type),key,opened)
}
internal fun nativeSessionInventory(positions:List<FoPositionEntity>,ledger:List<TradeLedgerEntity>,day:LocalDate):NativeSessionInventory{
    require(positions.map{it.id}.distinct().size==positions.size&&ledger.map{it.id}.distinct().size==ledger.size){"Duplicate saved identities"}
    val groups=linkedMapOf<String,SessionInventoryRow>()
    fun add(c:SessionContract,lots:Int,exit:Double?){
        val row=groups[c.id]?:SessionInventoryRow(c)
        require(row.contract==c){"Contract or entry basis changed for "+c.id+"; reconcile separately"}
        groups[c.id]=if(exit==null)row.copy(openLots=Math.addExact(row.openLots,lots))
        else row.copy(closedLots=Math.addExact(row.closedLots,lots),closedGross=row.closedGross.add(pnl(c,exit,lots)))
    }
    for(p in positions){
        val j=JSONObject(p.payload)
        val c=contract(p.id,j,day)
        require(c.expiry>=day){"Expired position requires settlement reconciliation"}
        add(c,count(j,"lots",10000),null)
    }
    var fees=0L
    for(r in ledger){
        require(r.fees>=0){"Invalid saved charges"}
        if(r.id=="opening")continue
        val j=JSONObject(r.payload)
        val date=j.optString("date","").takeUnless{it.isBlank()||it=="null"}?.let(LocalDate::parse)
        if(r.id.startsWith("history/")){
            require(date==null||date<day){"Imported historical closes dated today or later need separate reconciliation"}
            continue
        }
        val kind=j.optString("kind")
        // Older unknown-dated records cannot be silently assumed outside today.
        require(date!=null){"Saved ledger contains an undated transaction; reconcile before session review"}
        if(kind=="close"||kind=="fee")require(date<=day){"Future transaction or fee"}
        if(date!=day)continue
        when(kind){
            "close"->{
                val leg=j.optJSONObject("leg")?:error("Today's amount-only close lacks executions; reconcile separately")
                val c=contract(leg.getString("id"),leg,day)
                require(c.expiry>=day){"Close dated after expiry"}
                val lots=count(leg,"lots",10000);val exit=price(j,"exit",c.type)
                val expected=paise((exit-c.entry)*lots*c.lotSize*c.sign)
                val actualFees=number(j,"fees")
                require(r.gross==expected&&r.fees==paise(actualFees)&&actualFees>=0){"Today's reconciled close or charges differ from saved execution; review separately"}
                fees=Math.addExact(fees,r.fees);add(c,lots,exit)
            }
            "fee"->{
                require(r.gross==0L&&r.fees==paise(number(j,"amount"))&&r.fees>=0){"Today's fee requires reconciliation"}
                fees=Math.addExact(fees,r.fees)
            }
            "settlement","funding"->require(r.gross==0L&&r.fees==0L){"Cash movement contains trading P&L"}
            else->error("Unrecognized current-session ledger row")
        }
    }
    return NativeSessionInventory(day,positions.toList(),ledger.toList(),groups.values.sortedBy{it.contract.id},fees)
}
internal fun prepareNativeSession(inventory:NativeSessionInventory,prior:LocalDate,charges:Double,
    rows:List<NativeSessionInput>,confirmed:Boolean):NativeSessionReview{
    require(confirmed){"Confirm all actual executions, opening inventory and charges against broker records"}
    require(prior<inventory.day){"Enter the actual preceding trading date"}
    val chargePaise=money(charges)
    require(chargePaise>=inventory.recordedFees){"Session charges cannot be below recorded charges"}
    require(rows.size==inventory.rows.size&&rows.map{it.id}.distinct().size==rows.size){"Review every inventory row"}
    val checked=inventory.rows.map{g->
        val c=g.contract;val x=rows.singleOrNull{it.id==c.id}?:error("Missing inventory review")
        require(x.openingLots in 0..g.totalLots){"Invalid opening lots"}
        if(c.opened!=null){
            require(x.openingLots==if(c.opened==inventory.day)0 else g.totalLots){"Opening lots contradict recorded entry date"}
            require(c.opened==inventory.day||c.opened<=prior){"Opening date conflicts with preceding trading session"}
        }
        if(x.openingLots>0){
            val p=x.priorMark?:error("Enter actual prior-session settlement/close")
            require(p.isFinite()&&p in 0.0..1e7&&(c.type!="FUT"||p>0)&&c.expiry>prior){"Invalid prior-session reference"}
        }
        x.copy(priorMark=if(x.openingLots==0)null else x.priorMark)
    }
    return NativeSessionReview(inventory,prior,chargePaise,checked)
}
internal fun nativeSessionPnl(positions:List<FoPositionEntity>,ledger:List<TradeLedgerEntity>,
    marks:Map<String,ContractMark>,review:NativeSessionReview?,now:Long):NativeSessionPnl{
    fun fail(reason:String)=NativeSessionPnl(null,null,null,reason)
    if(review==null)return fail("Reconcile opening inventory, prior settlement and all charges")
    return try{
        val inv=nativeSessionInventory(positions,ledger,dayAt(now))
        require(inv==review.inventory){"Session or saved records changed; review again"}
        val checked=prepareNativeSession(inv,review.priorDate,review.charges/100.0,review.rows,true)
        var gross=BigDecimal.ZERO
        for(g in inv.rows){
            val c=g.contract;val x=checked.rows.single{it.id==c.id}
            var end=BigDecimal.ZERO
            if(g.openLots>0){
                val j=JSONObject(positions.single{it.id==c.id}.payload)
                require(j.isNull("manual")){"Clear manual marks before session valuation"}
                val mark=marks[c.id]
                require(usableNativeMark(j,mark,now)&&mark!=null&&dayAt(mark.time)==inv.day&&dayAt(mark.lastTradeTime)==inv.day){"A verified current-session trade mark is required for every open leg"}
                end=pnl(c,mark!!.price,g.openLots)
            }
            val start=if(x.openingLots==0)BigDecimal.ZERO else pnl(c,x.priorMark!!,x.openingLots)
            gross=gross.add(end).add(g.closedGross).subtract(start)
        }
        val g=cents(gross)
        NativeSessionPnl(g,checked.charges,Math.subtractExact(g,checked.charges),"Reconciled saved session · confirmed inputs, not a broker statement")
    }catch(e:Exception){fail(e.message?:"Session reconciliation unavailable")}
}

/** Device-local session evidence. Persist only the confirmed inputs, not market
 * marks or a second copy of the financial book. The versioned digest is an
 * equality binding to the exact Room rows, not independent broker attestation. */
internal object NativeSessionStore {
    const val KEY="native_session_review_v1"
    private const val MAX_BYTES=250000
    private const val MAX_ROWS=1000
    fun fingerprint(inv:NativeSessionInventory):String {
        val digest=java.security.MessageDigest.getInstance("SHA-256")
        // Explicit length framing avoids delimiter collisions and locale conversion.
        fun text(v:String){
            val bytes=v.toByteArray(Charsets.UTF_8)
            digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array())
            digest.update(bytes)
        }
        fun long(v:Long){digest.update(java.nio.ByteBuffer.allocate(8).putLong(v).array())}
        text("HAL-NATIVE-SESSION-1");text(inv.day.toString())
        long(inv.positions.size.toLong())
        for(p in inv.positions){text(p.id);text(p.payload)}
        long(inv.ledger.size.toLong())
        for(r in inv.ledger){text(r.id);text(r.payload);long(r.gross);long(r.fees)}
        return digest.digest().joinToString(""){"%02x".format(it)}
    }
    fun encode(review:NativeSessionReview):String{
        val inv=review.inventory
        require(inv.rows.size<=MAX_ROWS)
        val checked=prepareNativeSession(inv,review.priorDate,review.charges/100.0,review.rows,true)
        require(checked.charges==review.charges)
        val rows=org.json.JSONArray()
        for(r in checked.rows)rows.put(JSONObject().put("id",r.id).put("openingLots",r.openingLots)
            .put("priorMark",r.priorMark?:JSONObject.NULL))
        val raw=JSONObject().put("version",1).put("day",inv.day.toString())
            .put("fingerprint",fingerprint(inv)).put("priorDate",checked.priorDate.toString())
            .put("chargePaise",checked.charges).put("rows",rows).toString()
        require(raw.toByteArray(Charsets.UTF_8).size<=MAX_BYTES){"Session review too large"}
        return raw
    }
    fun decode(raw:String?,positions:List<FoPositionEntity>,ledger:List<TradeLedgerEntity>,now:Long):NativeSessionReview?=runCatching{
        if(raw.isNullOrBlank())return null
        require(raw.toByteArray(Charsets.UTF_8).size<=MAX_BYTES)
        val j=JSONObject(raw)
        require(j.length()==6&&j.opt("version")==1)
        val day=dayAt(now)
        require(j.getString("day")==day.toString())
        val inv=nativeSessionInventory(positions,ledger,day)
        require(j.getString("fingerprint")==fingerprint(inv))
        val charges=java.math.BigDecimal((j.opt("chargePaise") as? Number?:error("Invalid saved charges")).toString()).longValueExact()
        require(charges in 0..100000000000000L)
        val arr=j.getJSONArray("rows");require(arr.length()<=MAX_ROWS)
        val rows=(0 until arr.length()).map{i->
            val r=arr.getJSONObject(i);require(r.length()==3)
            val id=r.get("id") as? String?:error("Invalid review identity")
            val lots=java.math.BigDecimal((r.opt("openingLots") as? Number?:error("Invalid saved lots")).toString()).intValueExact()
            val mark=if(r.isNull("priorMark"))null else (r.get("priorMark") as? Number?:error("Invalid saved mark")).toDouble()
            NativeSessionInput(id,lots,mark)
        }
        val checked=prepareNativeSession(inv,LocalDate.parse(j.getString("priorDate")),charges/100.0,rows,true)
        require(checked.charges==charges)
        checked
    }.getOrNull()
}

/** A daily cap is evaluated only from complete, reconciled session evidence.
 * Compare exact paise against the configured rupee threshold. Null is unknown,
 * not a recovery. No trade execution or settlement inference. */
internal fun nativeDailyCapBreached(session:NativeSessionPnl,cap:Double?):Boolean? {
    if(cap==null||!cap.isFinite()||cap<=0||cap>1e13)return null
    val net=session.net?:return null
    return BigDecimal.valueOf(net,2)<=BigDecimal.valueOf(cap).negate()
}

/** At most one background notification per IST trading date. An older
 * device clock cannot rearm an already reported date. */
internal fun shouldNotifyNativeDailyCap(session:NativeSessionPnl,cap:Double?,day:LocalDate,lastReported:String?):Boolean{
    if(nativeDailyCapBreached(session,cap)!=true)return false
    if(lastReported.isNullOrEmpty())return true
    val previous=runCatching{LocalDate.parse(lastReported)}.getOrNull()?:return false
    return day>previous
}
