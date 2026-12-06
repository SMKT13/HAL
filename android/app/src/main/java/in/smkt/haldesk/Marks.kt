package `in`.smkt.haldesk

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject


// Old native books used opened; newer records use openedDate. Conflicting
// or invalid values are unknown rather than silently selecting one.
fun recordedOpeningDate(p:JSONObject):java.time.LocalDate? {
    val a=p.optString("openedDate","").takeUnless{it.isBlank()||it=="null"}
    val b=p.optString("opened","").takeUnless{it.isBlank()||it=="null"}
    if(a!=null&&b!=null&&a!=b)return null
    return runCatching{java.time.LocalDate.parse(a?:b?:return null)}.getOrNull()
}
fun nativeExpiryTime(date:String):Long?=runCatching{
    val d=java.time.LocalDate.parse(date)
    val close=if(d>=java.time.LocalDate.parse("2026-12-07"))"15:45" else if(d>=java.time.LocalDate.parse("2026-08-03"))"15:40" else "15:30"
    d.atTime(java.time.LocalTime.parse(close)).atZone(ist).toInstant().toEpochMilli()
}.getOrNull()
/** Economic contract identity compared against the independently fetched listed instrument. */
data class NativeMarkIdentity(val key:String,val type:String,val expiry:String,val lotSize:Int,val strike:Double?)
fun nativeMarkIdentity(p:JSONObject):NativeMarkIdentity?=runCatching{
    val key=p.getString("instrumentKey")
    require(key.matches(Regex("NSE_FO\\|[A-Za-z0-9]+")))
    val type=p.getString("type")
    require(type in listOf("FUT","CE","PE"))
    val expiry=p.getString("expiry")
    require(nativeExpiryTime(expiry)!=null)
    val size=p.opt("lotSize") as? Number ?: error("Invalid lot size")
    val lot=size.toDouble()
    require(lot in 1.0..100000.0 && lot==Math.rint(lot))
    val strike=if(type=="FUT")null else (p.opt("strike") as? Number)?.toDouble()?.also{require(it.isFinite()&&it>0)}?:error("Invalid strike")
    NativeMarkIdentity(key,type,expiry,lot.toInt(),strike)
}.getOrNull()
fun usableNativeMark(p:JSONObject,mark:ContractMark?,now:Long):Boolean {
    val identity=nativeMarkIdentity(p)?:return false
    val expiry=nativeExpiryTime(identity.expiry)?:return false
    return now<=expiry && mark!=null && mark.identity==identity &&
        mark.time>0 && mark.lastTradeTime>0 && mark.time<=now && mark.lastTradeTime<=now &&
        now-mark.time in 0..180000 && now-mark.lastTradeTime in 0..300000 &&
        mark.lastTradeTime<=mark.time+60000 && mark.price.isFinite() && mark.price>0
}
data class ContractMark(val price:Double,val previous:Double?,val time:Long,val identity:NativeMarkIdentity?=null,val lastTradeTime:Long=0,
    val bid:Double?=null,val ask:Double?=null,val bidQty:Long?=null,val askQty:Long?=null)

/** Only numeric positive depth fields from the exact provider quote. */
private fun depthPrice(q:JSONObject,key:String):Double?=(q.opt(key) as? Number)?.toDouble()?.takeIf{it.isFinite()&&it>0&&it<=1e7}
private fun depthQuantity(q:JSONObject,key:String):Long?=(q.opt(key) as? Number)?.toDouble()?.takeIf{
    it.isFinite()&&it in 1.0..1e12&&it==Math.rint(it)
}?.toLong()
class Marks(c:Context){
    private val credentials=SecretStore(c.applicationContext)
    private val http=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).callTimeout(45,java.util.concurrent.TimeUnit.SECONDS).build()
    private val listed=NativeListedContracts(http)
    suspend fun load(rows:List<FoPositionEntity>):Map<String,ContractMark> = withContext(Dispatchers.IO){
        val token=credentials.get("direct")
        if(token.isBlank())return@withContext emptyMap()
        val byKey=rows.mapNotNull{row->nativeMarkIdentity(JSONObject(row.payload))?.let{it.key to row}}.groupBy({it.first},{it.second})
        if(byKey.isEmpty())return@withContext emptyMap()
        val identities=listed.load(byKey.keys)
        val verified=byKey.filter{(key,legs)->
            val master=identities[key]
            master!=null&&legs.all{nativeMarkIdentity(JSONObject(it.payload))==master}
        }
        if(verified.isEmpty())return@withContext emptyMap()
        val url="https://api.upstox.com/v2/market-quote/quotes".toHttpUrl().newBuilder().addQueryParameter("instrument_key",verified.keys.joinToString(",")).build()
        val req=Request.Builder().url(url).header("Authorization","Bearer "+token).build()
        http.newCall(req).execute().use{r->
            require(r.isSuccessful);val response=JSONObject(r.body!!.string())
            require(response.optString("status")=="success")
            val data=response.getJSONObject("data")
            if(token!=credentials.get("direct"))return@withContext emptyMap()
            buildMap{
                val now=System.currentTimeMillis()
                for((key,legs) in verified){
                    val quote=MarketClient.quote(data,key,now) ?: continue
                    if(quote.optString("quality")!="recent") continue
                    val provider=MarketClient.epoch(quote.opt("quote_as_of"))
                    val trade=MarketClient.epoch(quote.opt("last_trade_at"))
                    if(provider>now || trade>now) continue
                    val raw=data.keys().asSequence().mapNotNull { data.optJSONObject(it) }
                        .filter { it.optString("instrument_token")==key }.singleOrNull()?:continue
                    val previous=raw.optJSONObject("ohlc")?.optDouble("close")?.takeIf{it.isFinite()&&it>0}
                    // Conflicting saved descriptions of the same key cannot share a quote.
                    val identity=identities[key]?:continue
                    for(leg in legs){
                        val p=JSONObject(leg.payload)
                        val m=ContractMark(quote.getDouble("last_price"),previous,provider,identity,trade,
                            depthPrice(quote,"bid"),depthPrice(quote,"ask"),depthQuantity(quote,"bid_quantity"),depthQuantity(quote,"ask_quantity"))
                        if(usableNativeMark(p,m,now))put(leg.id,m)
                    }
                }
            }
        }
    }
}
/** Indicative LTP-based gross open P&L, not executable net proceeds.
 * A missing or inconsistent position/mark invalidates the whole valuation. */
fun totalMtm(legs:List<FoPositionEntity>,marks:Map<String,ContractMark>,now:Long=System.currentTimeMillis()):Double?=
    nativeOpenValuation(legs,marks,now,false)

/** Hypothetical top-of-book close, never an execution guarantee. The entire
 * quantity on each side of a contract must fit its reported top-level size. */
fun nativeSidedCloseEstimate(legs:List<FoPositionEntity>,marks:Map<String,ContractMark>,now:Long):Double?=
    nativeOpenValuation(legs,marks,now,true)

private fun nativeOpenValuation(legs:List<FoPositionEntity>,marks:Map<String,ContractMark>,now:Long,sided:Boolean):Double?=runCatching{
    require(legs.map{it.id}.toSet().size==legs.size)
    val positions=legs.map{row->
        val j=JSONObject(row.payload)
        require(row.id.isNotBlank() && j.optString("id",row.id)==row.id)
        j
    }
    require(requireNotNull(nativePayoffGroups(positions,now)).all{it.active})
    // Multiple rows of one verified contract are legitimate. Conflicting
    // identities or observations for a single key are not.
    val observed=mutableMapOf<String,ContractMark>()
    val consumed=mutableMapOf<Pair<String,Boolean>,Long>()
    var total=java.math.BigDecimal.ZERO
    for((index,j) in positions.withIndex()){
        val mark=marks[legs[index].id]
        require(usableNativeMark(j,mark,now) && mark!=null && mark.price<=1e7)
        val key=requireNotNull(mark.identity).key
        val prior=observed.putIfAbsent(key,mark)
        require(prior==null||prior==mark)
        val qty=quantity(j)
        val price=if(!sided)mark.price else{
            require(now-mark.time in 0..30000){"Depth observation is stale"}
            val bid=requireNotNull(mark.bid);val ask=requireNotNull(mark.ask)
            require(bid.isFinite()&&ask.isFinite()&&bid>0&&ask>=bid&&ask<=1e7)
            val sell=qty>0
            val reported=requireNotNull(if(sell)mark.bidQty else mark.askQty)
            require(reported in 1L..1000000000000L)
            val side=key to sell
            val required=Math.addExact(consumed[side]?:0L,kotlin.math.abs(qty))
            require(required<=reported){"Reported top-of-book quantity is insufficient"}
            consumed[side]=required
            if(sell)bid else ask
        }
        val amount=java.math.BigDecimal.valueOf(price).subtract(java.math.BigDecimal.valueOf(j.getDouble("entry")))
            .multiply(java.math.BigDecimal.valueOf(qty))
        require(amount.abs()<=java.math.BigDecimal.valueOf(1e13))
        total=total.add(amount)
    }
    require(total.abs()<=java.math.BigDecimal.valueOf(1e13))
    total.toDouble()
}.getOrNull()
fun riskSignals(prefs:android.content.SharedPreferences,legs:List<FoPositionEntity>,ledger:List<TradeLedgerEntity>,marks:Map<String,ContractMark>,
    tradeCap:Double=prefs.getString("tradeCap","0")?.toDoubleOrNull()?.takeIf{it.isFinite()&&it>=0}?:0.0,
    dailyCap:Double=prefs.getString("dailyCap","0")?.toDoubleOrNull()?.takeIf{it.isFinite()&&it>=0}?:0.0):Map<String,String>{
    val messages=mutableMapOf<String,String>();val today=java.time.LocalDate.now(ist).toString()
    val now=System.currentTimeMillis()
    // Native legacy ledger lacks a broker-confirmed prior settlement for
    // closed overnight legs and fee completeness. Do not issue a daily-loss
    // alert from lifetime gross. The authoritative session review is WebView.
    var day=0.0
    var dayComplete=false
    for(leg in legs){val p=JSONObject(leg.payload);val mark=marks[leg.id]?.takeIf{usableNativeMark(p,it,now)}
        val qty=quantity(p);val buy=qty>0
        val expiry=java.time.LocalDate.parse(p.getString("expiry")).toEpochDay()-java.time.LocalDate.parse(today).toEpochDay()
        if(expiry in 0..3)messages["expiry/"+leg.id]="HAL "+p.getString("type")+" expires "+p.getString("expiry")
        val entry=p.getDouble("entry");val stop=p.optDouble("stop");val target=p.optDouble("target")
        val limit=tradeCap
        if(limit>0 && stop.isFinite() && (entry-stop)*qty>limit)messages["risk/"+leg.id]="Configured stop exceeds the per-trade cap"
        if(mark==null){dayComplete=false;continue}
        if(stop.isFinite() && (if(buy)mark.price<=stop else mark.price>=stop))messages["stop/"+leg.id]="HAL stop-loss crossed"
        if(target.isFinite() && (if(buy)mark.price>=target else mark.price<=target))messages["target/"+leg.id]="HAL target reached"
        if(limit>0 && (entry-mark.price)*qty>=limit)messages["risk/"+leg.id]="Per-trade loss cap reached"
        val reference=if(recordedOpeningDate(p)?.toString()==today)entry else null
        if(reference==null)dayComplete=false else day+=(mark.price-reference)*qty
    }
    val cap=dailyCap
    if(dayComplete && cap>0 && day <= -cap)messages["day/"+today]="Daily loss cap reached"
    return messages
}
