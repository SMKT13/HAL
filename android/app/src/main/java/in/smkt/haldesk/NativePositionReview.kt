package `in`.smkt.haldesk

import org.json.JSONObject
import java.time.LocalDate

/** Pure reviewed manual record/correction, not an executed order or a close. */
internal fun planNativePosition(before:FoPositionEntity?,id:String,fields:List<String>,today:LocalDate):FoPositionEntity{
    require(fields.size==10 && id.isNotBlank() && id.length<=100 && !id.contains('/') && id!="opening")
    require(before==null||before.id==id){"Position identity changed; reopen editor"}
    val old=before?.let{JSONObject(it.payload)}?:JSONObject()
    val side=fields[0].trim().uppercase(java.util.Locale.ROOT)
    val type=fields[1].trim().uppercase(java.util.Locale.ROOT)
    require(side in listOf("BUY","SELL") && type in listOf("FUT","CE","PE")){"Choose BUY/SELL and FUT/CE/PE"}
    val expiry=LocalDate.parse(fields[2].trim())
    val lots=fields[4].trim().toInt();val size=fields[5].trim().toInt()
    require(lots in 1..10000 && size in 1..100000){"Enter valid whole lots and units per lot"}
    val entry=fields[6].trim().toDouble()
    require(entry.isFinite() && entry in 0.0..1e7 && (type!="FUT"||entry>0)){"Invalid actual entry price"}
    require(entry*lots.toLong()*size<=1e13){"Entry notional exceeds supported accounting range"}
    val strike=if(type=="FUT")null else fields[3].trim().toDouble().also{require(it.isFinite()&&it in 0.000001..1e7){"Invalid option strike"}}
    val opened=fields[9].trim().takeIf{it.isNotEmpty()}?.let{LocalDate.parse(it)}
    require(opened==null||opened<=today&&opened<=expiry){"Opening date is after today or expiry"}
    val hadOpening=listOf("opened","openedDate").any{!old.isNull(it)&&old.optString(it).isNotBlank()}
    require(!hadOpening||recordedOpeningDate(old)!=null||opened!=null){"Saved opening date conflicts; explicitly reconcile it before saving"}
    val identityChanged=before==null||old.optString("side","BUY")!=side||old.optString("type")!=type||
        old.optString("expiry")!=expiry.toString()||old.optInt("lotSize")!=size||(strike!=null&&old.optDouble("strike")!=strike)
    if(identityChanged){
        for(key in listOf("instrumentKey","manual","brokerMark","source","retrievedAt"))old.remove(key)
    }
    old.put("id",id).put("side",side).put("type",type).put("expiry",expiry.toString()).put("lots",lots).put("lotSize",size).put("entry",entry)
    if(strike==null)old.remove("strike") else old.put("strike",strike)
    if(opened==null){old.remove("opened");old.remove("openedDate")}else{old.put("opened",opened.toString()).put("openedDate",opened.toString())}
    for((index,key) in listOf(7 to "stop",8 to "target")){
        val raw=fields[index].trim()
        if(raw.isEmpty())old.remove(key) else{
            val value=raw.toDouble();require(value.isFinite()&&value>0&&value<=1e7){"Invalid "+key}
            old.put(key,value)
        }
    }
    return FoPositionEntity(id,old.toString())
}

/** Only unexpired, uniquely keyed master rows can be selected. */
internal fun eligibleNativePositionTargets(listed:Collection<NativeMarkIdentity>,now:Long):List<NativeMarkIdentity>{
    return listed.groupBy{it.key}.values.filter{it.size==1}.map{it.single()}
        .filter{nativeExpiryTime(it.expiry)?.let{expiry->now<=expiry}==true}
        .sortedWith(compareBy<NativeMarkIdentity>{it.expiry}.thenBy{it.type}.thenBy{it.strike?:0.0}.thenBy{it.key})
}
internal fun bindNativePositionListing(row:FoPositionEntity,target:NativeMarkIdentity,now:Long):FoPositionEntity{
    val j=JSONObject(row.payload)
    require(nativeExpiryTime(target.expiry)?.let{now<=it}==true){"Selected listing has expired"}
    if(j.optString("instrumentKey")!=target.key){
        for(key in listOf("manual","brokerMark","source","retrievedAt"))j.remove(key)
    }
    j.put("instrumentKey",target.key)
    require(nativeMarkIdentity(j)==target){"Selected listing no longer matches entered contract"}
    return row.copy(payload=j.toString())
}

/** A partial close and a linked rollover are immutable accounting evidence.
 * Editing risk controls is harmless; changing linked economics is not.
 * Caller checks this against the current ledger inside the write transaction. */
internal fun requireNativePositionCorrectionSafe(before:FoPositionEntity?,after:FoPositionEntity,ledger:List<TradeLedgerEntity>){
    require(before==null||before.id==after.id)
    val old=before?.let{JSONObject(it.payload)}
    val next=JSONObject(after.payload)
    fun linked(j:JSONObject):Boolean =
        j.optJSONObject("leg")?.optString("id")==after.id
    val referenced=ledger.any{linked(JSONObject(it.payload))}
    val rollover=old?.optString("rolloverGroup","")?.takeUnless{it.isBlank()||it=="null"}
    if(before==null){
        require(!referenced){"Position ID already belongs to a recorded execution"}
        return
    }
    if(!referenced&&rollover==null)return
    val saved=requireNotNull(old)
    fun optional(j:JSONObject,key:String):String?=j.optString(key,"").takeUnless{it.isBlank()||it=="null"}
    fun date(j:JSONObject):LocalDate?{
        val d=recordedOpeningDate(j)
        require(d!=null||listOf("opened","openedDate").none{optional(j,it)!=null}){"Linked opening date requires reconciliation"}
        return d
    }
    fun number(j:JSONObject,key:String):Double=(j.opt(key) as? Number)?.toDouble()?.also{require(it.isFinite())}
        ?:error("Linked position has invalid saved economics")
    val type=saved.getString("type")
    val same=saved.optString("side","BUY")==next.optString("side","BUY")&&type==next.getString("type")&&
        saved.getString("expiry")==next.getString("expiry")&&
        listOf("lots","lotSize","entry").all{number(saved,it)==number(next,it)}&&
        (type=="FUT"||number(saved,"strike")==number(next,"strike"))&&
        optional(saved,"instrumentKey")==optional(next,"instrumentKey")&&
        date(saved)==date(next)&&optional(saved,"rolloverGroup")==optional(next,"rolloverGroup")
    require(same){"Position is linked to completed history or rollover. Only risk-control corrections are allowed; reconcile economics separately."}
}
