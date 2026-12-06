package `in`.smkt.haldesk

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.*
import org.json.JSONObject
import java.util.zip.GZIPInputStream
import com.google.gson.stream.JsonReader
import com.google.gson.JsonParser

internal data class BrokerPreview(val plan:BrokerSyncPlan,val createdAt:Long,val tokenDigest:String)

class Broker(context:Context,private val db:TradebookDb){
    private val prefs=settings(context)
    private val appContext=context.applicationContext
    private val http=OkHttpClient.Builder().followRedirects(false).build()
    private fun tokenDigest(token:String)=java.security.MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it)}
    private fun read(path:String, token:String?=prefs.getString("token",null)):JSONObject{
        require(path in listOf("user/profile","portfolio/short-term-positions"))
        require(!token.isNullOrBlank()){"Save an Upstox token first"}
        val req=Request.Builder().url("https://api.upstox.com/v2/"+path).header("Authorization","Bearer "+token).build()
        return http.newCall(req).execute().use{require(it.isSuccessful){"Upstox HTTP "+it.code};JSONObject(it.body!!.string())}
    }
    suspend fun test()=withContext(Dispatchers.IO){require(read("user/profile").getString("status")=="success")}
    internal suspend fun preview():BrokerPreview=withContext(Dispatchers.IO){
        val token=prefs.getString("token",null).orEmpty()
        val response=read("portfolio/short-term-positions",token)
        require(response.optString("status")=="success"){"Broker response was not successful"}
        val rows=response.getJSONArray("data")
        val positions=(0 until rows.length()).map{rows.getJSONObject(it)}.filter{it.optString("exchange")=="NFO" && it.optInt("quantity")!=0 && it.optString("instrument_token").startsWith("NSE_FO|")}
        val wanted=positions.associateBy{it.getString("instrument_token")}
        require(wanted.size==positions.size){"Multiple broker products share a contract; review them before syncing"}
        val updates=mutableListOf<FoPositionEntity>()
        val resolved=mutableSetOf<String>()
        if(wanted.isNotEmpty()){
            val req=Request.Builder().url("https://assets.upstox.com/market-quote/instruments/exchange/NSE.json.gz").build()
            http.newCall(req).execute().use{response->
                require(response.isSuccessful);JsonReader(GZIPInputStream(response.body!!.byteStream()).reader()).use {reader->
                    reader.beginArray()
                    while(reader.hasNext()){
                        val c=JsonParser.parseReader(reader).asJsonObject
                        val key=c["instrument_key"]?.asString?:continue
                        val p=wanted[key]?:continue
                        require(resolved.add(key)){"Duplicate listed contract metadata"}
                        if(c["underlying_symbol"]?.asString!="HAL" || c["segment"]?.asString!="NSE_FO")continue
                        val type=c["instrument_type"].asString;require(type in listOf("FUT","PE","CE"))
                        val rawQty=p.getDouble("quantity");val rawSize=c["lot_size"].asDouble
                        require(rawQty.isFinite()&&rawQty==Math.rint(rawQty)&&rawQty!=0.0&&kotlin.math.abs(rawQty)<=1000000000.0&&rawSize in 1.0..100000.0&&rawSize==Math.rint(rawSize)){"Invalid broker quantity"}
                        val qty=rawQty.toInt();val size=rawSize.toInt();require(qty%size==0)
                        val expiry=java.time.Instant.ofEpochMilli(c["expiry"].asLong).atZone(ist).toLocalDate()
                        val j=JSONObject().put("type",type).put("side",if(qty>0)"BUY" else "SELL").put("expiry",expiry.toString())
                            .put("lots",kotlin.math.abs(qty)/size).put("lotSize",size).put("entry",p.getDouble("average_price"))
                            .put("instrumentKey",key).put("source","UPSTOX").put("retrievedAt",System.currentTimeMillis())
                        if(type!="FUT")j.put("strike",c["strike_price"].asDouble)
                        if(!p.isNull("last_price"))j.put("brokerMark",p.getDouble("last_price"))
                        if(p.optInt("overnight_quantity",-1)==0)j.put("opened",java.time.LocalDate.now(ist).toString())
                        updates.add(FoPositionEntity(key,j.toString()))
                    }
                }
            }
        }
        require(resolved==wanted.keys){"Some broker contract metadata is unavailable; no changes applied"}
        require(token==prefs.getString("token",null).orEmpty()){"Connection changed; retrieve a fresh broker review"}
        val dao=db.book()
        db.withTransaction{
            val existing=dao.positions().first()
            val closed=updates.map{it.id}.filter{dao.cached("closed/"+it)!=null}.toSet()
            BrokerPreview(planBrokerSync(existing,updates,closed),android.os.SystemClock.elapsedRealtime(),tokenDigest(token))
        }
    }
    internal suspend fun apply(preview:BrokerPreview):Int=withContext(Dispatchers.IO){
        require(preview.tokenDigest==tokenDigest(prefs.getString("token",null).orEmpty())){"Connection changed; retrieve a fresh broker review"}
        val dao=db.book()
        db.withTransaction{
            val closed=preview.plan.incomingKeys.filter{dao.cached("closed/"+it)!=null}.toSet()
            validateBrokerApproval(preview.plan,dao.positions().first(),closed,android.os.SystemClock.elapsedRealtime()-preview.createdAt)
            require(preview.tokenDigest==tokenDigest(prefs.getString("token",null).orEmpty())){"Connection changed; retrieve a fresh broker review"}
            RoomAutoCopies.capture(appContext,db.openHelper.writableDatabase)
            for(row in preview.plan.writes)dao.save(row)
            preview.plan.writes.size
        }
    }
}
