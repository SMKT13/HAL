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
