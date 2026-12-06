package `in`.smkt.haldesk

import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.*

data class Greeks(val delta:Double,val thetaDay:Double,val vegaPoint:Double)
private fun density(x:Double)=exp(-x*x/2)/sqrt(2*Math.PI)
private fun normal(x:Double):Double{
    val t=1/(1+0.2316419*abs(x))
    val upper=density(x)*t*(0.319381530+t*(-0.356563782+t*(1.781477937+t*(-1.821255978+1.330274429*t))))
    return if(x>=0)1-upper else upper
}
fun quantity(j:JSONObject)=j.getLong("lots")*j.getLong("lotSize")*(if(j.optString("side")=="SELL")-1 else 1)
fun greeks(j:JSONObject,spot:Double,iv:Double?,day:LocalDate,now:Long=System.currentTimeMillis()):Greeks?{
    val qty=quantity(j);val type=j.getString("type")
    if(type !in listOf("FUT","CE","PE")||!spot.isFinite()||nativeExpiryTime(j.getString("expiry"))?.let{now<=it}!=true)return null
    val days=LocalDate.parse(j.getString("expiry")).toEpochDay()-day.toEpochDay()
    if(days<0 || spot<=0)return null
    if(type=="FUT")return Greeks(qty.toDouble(),0.0,0.0)
    if(days==0L || iv==null || !iv.isFinite() || iv<=0 || iv>500)return null
    val r=0.068;val t=days/365.0;val k=j.getDouble("strike");val vol=iv/100
    if(!k.isFinite()||k<=0)return null
    val d1=(ln(spot/k)+(r+vol*vol/2)*t)/(vol*sqrt(t));val d2=d1-vol*sqrt(t)
    val sign=if(type=="CE")1 else -1
    val theta=-spot*density(d1)*vol/(2*sqrt(t))-sign*r*k*exp(-r*t)*normal(sign*d2)
    return Greeks(qty*sign*normal(sign*d1),qty*theta/365,qty*spot*density(d1)*sqrt(t)/100)
}
fun payoff(legs:List<JSONObject>,s:Double):Double=legs.sumOf{j->
    val value=when(j.getString("type")){"FUT"->s;"CE"->max(0.0,s-j.getDouble("strike"));else->max(0.0,j.getDouble("strike")-s)}
    quantity(j)*(value-j.getDouble("entry"))
}

/** Separate expiry views reuse payoff(); never net different expiry dates or imply a live valuation. */
data class NativePayoffGroup(val expiry:String,val legs:List<JSONObject>,val active:Boolean)
fun nativePayoffGroups(legs:List<JSONObject>,now:Long):List<NativePayoffGroup>?=runCatching{
    require(legs.size<=100)
    for(j in legs){
        val type=j.getString("type")
        require(type in listOf("FUT","PE","CE") && j.optString("side","BUY") in listOf("BUY","SELL"))
        require(nativeExpiryTime(j.getString("expiry"))!=null)
        for((key,limit) in listOf("lots" to 10000.0,"lotSize" to 100000.0)){
            val n=(j.opt(key) as? Number)?.toDouble()?:error("Invalid quantity")
            require(n in 1.0..limit && n==Math.rint(n))
        }
        val entry=(j.opt("entry") as? Number)?.toDouble()?:error("Invalid entry")
        require(entry in 0.0..1e7 && (type!="FUT" || entry>0))
        if(type!="FUT"){
            val strike=(j.opt("strike") as? Number)?.toDouble()?:error("Invalid strike")
            require(strike>0 && strike<=1e7)
        }
    }
    legs.groupBy{it.getString("expiry")}.toSortedMap().map{(expiry,group)->
        NativePayoffGroup(expiry,group,now<=requireNotNull(nativeExpiryTime(expiry)))
    }
}.getOrNull()

/** Exact piecewise-linear extrema on a single non-negative settlement axis.
 * Null lower/upper bound denotes an unbounded loss/gain respectively.
 * Uses the same native payoff function as the chart; charges are excluded. */
data class NativeExpiryBounds(val minimum:Double?,val maximum:Double?,val tailSlope:Long)
data class NativeExpiryShock(val change:Int,val settlement:Double,val gross:Double)
fun nativeExpiryBounds(group:NativePayoffGroup):NativeExpiryBounds?=runCatching{
    require(group.active && group.legs.isNotEmpty() && group.legs.all{it.getString("expiry")==group.expiry})
    val knots=(listOf(0.0)+group.legs.filter{it.getString("type")!="FUT"}.map{it.getDouble("strike")}).distinct()
    val values=knots.map{payoff(group.legs,it)}
    require(values.all{it.isFinite()})
    val tail=group.legs.filter{it.getString("type") in listOf("FUT","CE")}.sumOf{quantity(it)}
    NativeExpiryBounds(if(tail<0)null else values.min(),if(tail>0)null else values.max(),tail)
}.getOrNull()
fun nativeExpiryStress(group:NativePayoffGroup,base:Double):List<NativeExpiryShock>?=runCatching{
    require(group.active && group.legs.isNotEmpty() && group.legs.all{it.getString("expiry")==group.expiry})
    require(base.isFinite() && base>0 && base<=1e7)
    listOf(-20,-10,-5,0,5,10,20).map{change->
        val settlement=base*(1+change/100.0)
        val gross=payoff(group.legs,settlement)
        require(gross.isFinite())
        NativeExpiryShock(change,settlement,gross)
    }
}.getOrNull()

/** Explicit terminal settlement scenario: distinct underlying and futures
 * values by expiry. This is entry-based gross economic P&L, never a mark,
 * combined payoff bound, cash-flow projection or recorded settlement. */
data class NativeDatedSettlementRow(val expiry:String,val futuresGross:Double?,val optionsGross:Double?)
data class NativeDatedSettlement(val rows:List<NativeDatedSettlementRow>,val gross:Double)
fun nativeDatedSettlement(legs:List<JSONObject>,now:Long,futureAtExpiry:Map<String,Double>,spotAtExpiry:Map<String,Double>):NativeDatedSettlement?=runCatching{
    val groups=requireNotNull(nativePayoffGroups(legs,now))
    require(groups.isNotEmpty() && groups.all{it.active})
    val futureDates=groups.filter{g->g.legs.any{it.getString("type")=="FUT"}}.map{it.expiry}.toSet()
    val spotDates=groups.filter{g->g.legs.any{it.getString("type")!="FUT"}}.map{it.expiry}.toSet()
    require(futureAtExpiry.keys==futureDates && spotAtExpiry.keys==spotDates)
    require(futureAtExpiry.values.all{it.isFinite() && it>0 && it<=1e7})
    require(spotAtExpiry.values.all{it.isFinite() && it>=0 && it<=1e7})
    val rows=groups.map{g->
        val futures=g.legs.filter{it.getString("type")=="FUT"}
        val options=g.legs.filter{it.getString("type")!="FUT"}
        val fg=if(futures.isEmpty())null else payoff(futures,futureAtExpiry.getValue(g.expiry))
        val og=if(options.isEmpty())null else payoff(options,spotAtExpiry.getValue(g.expiry))
        require((fg==null || fg.isFinite()) && (og==null || og.isFinite()))
        NativeDatedSettlementRow(g.expiry,fg,og)
    }
    val gross=rows.sumOf{(it.futuresGross?:0.0)+(it.optionsGross?:0.0)}
    require(gross.isFinite())
    NativeDatedSettlement(rows,gross)
}.getOrNull()

/** Conditional pre-expiry European model. Uses the same normal CDF as native
 * Greeks; ACT/365 and theoretical carry, no observed basis or live marks. */
data class NativeModelRow(val expiry:String,val type:String,val side:String,val modelPrice:Double,val gross:Double)
data class NativeModelScenario(val horizon:Long,val rows:List<NativeModelRow>,val gross:Double)
fun nativeModelScenario(legs:List<JSONObject>,now:Long,horizon:Long,spot:Double,ivPct:Double?,ratePct:Double,dividendPct:Double):NativeModelScenario?=runCatching{
    val groups=requireNotNull(nativePayoffGroups(legs,now))
    require(groups.isNotEmpty() && groups.all{it.active})
    require(horizon>=now && groups.all{horizon<=requireNotNull(nativeExpiryTime(it.expiry))})
    require(spot.isFinite() && spot in 0.0..1e7 && ratePct in -10.0..100.0 && dividendPct in 0.0..100.0)
    val rate=ratePct/100;val dividend=dividendPct/100
    val rows=groups.flatMap{g->
        val years=(requireNotNull(nativeExpiryTime(g.expiry))-horizon)/31536000000.0
        g.legs.map{j->
            val type=j.getString("type")
            val model=if(type=="FUT")spot*exp((rate-dividend)*years) else {
                val strike=j.getDouble("strike")
                if(years==0.0) {
                    if(type=="CE")max(spot-strike,0.0) else max(strike-spot,0.0)
                }else{
                    require(ivPct!=null && ivPct.isFinite() && ivPct>0 && ivPct<=500)
                    val vol=ivPct/100
                    val discountedSpot=spot*exp(-dividend*years)
                    val discountedStrike=strike*exp(-rate*years)
                    if(spot==0.0){if(type=="CE")0.0 else discountedStrike}
                    else{
                        val width=vol*sqrt(years)
                        val d1=(ln(spot/strike)+(rate-dividend+vol*vol/2)*years)/width
                        val d2=d1-width
                        if(type=="CE")(discountedSpot*normal(d1)-discountedStrike*normal(d2)).coerceIn(max(0.0,discountedSpot-discountedStrike),discountedSpot)
                        else(discountedStrike*normal(-d2)-discountedSpot*normal(-d1)).coerceIn(max(0.0,discountedStrike-discountedSpot),discountedStrike)
                    }
                }
            }
            val gross=quantity(j)*(model-j.getDouble("entry"))
            require(model.isFinite() && model>=0 && gross.isFinite())
            NativeModelRow(g.expiry,type,j.optString("side","BUY"),model,gross)
        }
    }
    val gross=rows.sumOf{it.gross}
    require(gross.isFinite())
    NativeModelScenario(horizon,rows,gross)
}.getOrNull()
