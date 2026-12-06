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

/** Never truncate a fractional or malformed broker quantity into a zero position. */
internal fun brokerQuantity(p:JSONObject,name:String):Int {
    val value=p.opt(name) as? Number ?: error("Invalid broker quantity")
    val n=value.toDouble()
    require(n.isFinite()&&n==Math.rint(n)&&kotlin.math.abs(n)<=1000000000.0){"Invalid broker quantity"}
    return n.toInt()
}
internal fun nonzeroNfoPositions(rows:org.json.JSONArray):List<JSONObject> =
    (0 until rows.length()).map{rows.getJSONObject(it)}.filter{
        if(it.optString("exchange")!="NFO")false
        else {
            val qty=brokerQuantity(it,"quantity")
            if(qty==0)false else {
                require(it.optString("instrument_token").matches(Regex("NSE_FO\\|[A-Za-z0-9]+"))){"Unresolved derivative contract"}
                true
            }
        }
    }

class Broker(context:Context,private val db:TradebookDb){
    private val appContext=context.applicationContext
    private val credentials=SecretStore(appContext)
    private val http=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).callTimeout(45,java.util.concurrent.TimeUnit.SECONDS).build()
    private fun tokenDigest(token:String)=java.security.MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it)}
    private fun read(path:String, token:String?=credentials.get("broker")):JSONObject{
        require(path in listOf("user/profile","portfolio/short-term-positions"))
        require(!token.isNullOrBlank()){"Save an Upstox account access token in the native tradebook first"}
        val req=Request.Builder().url("https://api.upstox.com/v2/"+path).header("Authorization","Bearer "+token).build()
        return http.newCall(req).execute().use{require(it.isSuccessful){"Upstox HTTP "+it.code};JSONObject(it.body!!.string())}
    }
    suspend fun test()=withContext(Dispatchers.IO){require(read("user/profile").getString("status")=="success")}
    internal suspend fun preview():BrokerPreview=withContext(Dispatchers.IO){
        val started=android.os.SystemClock.elapsedRealtime()
        val token=credentials.get("broker")
        val response=read("portfolio/short-term-positions",token)
        require(response.optString("status")=="success"){"Broker response was not successful"}
        val rows=response.getJSONArray("data")
        val positions=nonzeroNfoPositions(rows)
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
                        val value=JsonParser.parseReader(reader)
                        if(!value.isJsonObject)continue
                        val c=value.asJsonObject
                        val key=c["instrument_key"]?.takeIf{it.isJsonPrimitive&&it.asJsonPrimitive.isString}?.asString?:continue
                        val p=wanted[key]?:continue
                        require(resolved.add(key)){"Duplicate listed contract metadata"}
                        val underlying=c["underlying_symbol"]?.takeIf{it.isJsonPrimitive&&it.asJsonPrimitive.isString}?.asString
                        require(!underlying.isNullOrBlank()&&c["segment"]?.asString=="NSE_FO"){"Unresolved derivative identity"}
                        if(underlying!="HAL")continue
                        val identity=requireNotNull(listedNativeIdentity(c)){"Invalid HAL contract metadata"}
                        val qty=brokerQuantity(p,"quantity");val size=identity.lotSize;require(qty!=0&&qty%size==0)
                        val entry=(p.opt("average_price") as? Number)?.toDouble()?:error("Invalid broker entry")
                        val j=JSONObject().put("type",identity.type).put("side",if(qty>0)"BUY" else "SELL").put("expiry",identity.expiry)
                            .put("lots",kotlin.math.abs(qty)/size).put("lotSize",size).put("entry",entry)
                            .put("instrumentKey",key).put("source","UPSTOX").put("retrievedAt",System.currentTimeMillis())
                        if(identity.type!="FUT")j.put("strike",identity.strike)
                        // Broker last_price has no independently validated trade clock.
                        // Do not persist it as a usable financial mark.
                        if(!p.isNull("overnight_quantity")&&brokerQuantity(p,"overnight_quantity")==0)j.put("opened",java.time.LocalDate.now(ist).toString())
                        updates.add(FoPositionEntity(key,j.toString()))
                    }
                    reader.endArray()
                    require(reader.peek()==com.google.gson.stream.JsonToken.END_DOCUMENT){"Unexpected instrument master contents"}
                }
            }
        }
        require(resolved==wanted.keys){"Some broker contract metadata is unavailable; no changes applied"}
        require(token==credentials.get("broker")){"Connection changed; retrieve a fresh broker review"}
        val dao=db.book()
        db.withTransaction{
            val existing=dao.positions().first()
            val closed=updates.map{it.id}.filter{dao.cached("closed/"+it)!=null}.toSet()
            require(android.os.SystemClock.elapsedRealtime()-started in 0..120000){"Broker preview expired; retrieve again"}
            BrokerPreview(planBrokerSync(existing,updates,closed,dao.ledger().first()),started,tokenDigest(token))
        }
    }
    internal suspend fun apply(preview:BrokerPreview):Int=withContext(Dispatchers.IO){
        require(preview.tokenDigest==tokenDigest(credentials.get("broker"))){"Connection changed; retrieve a fresh broker review"}
        val dao=db.book()
        db.withTransaction{
            val closed=preview.plan.incomingKeys.filter{dao.cached("closed/"+it)!=null}.toSet()
            validateBrokerApproval(preview.plan,dao.positions().first(),closed,android.os.SystemClock.elapsedRealtime()-preview.createdAt,dao.ledger().first())
            require(preview.tokenDigest==tokenDigest(credentials.get("broker"))){"Connection changed; retrieve a fresh broker review"}
            RoomAutoCopies.capture(appContext,db.openHelper.writableDatabase)
            for(row in preview.plan.writes)dao.save(row)
            preview.plan.writes.size
        }
    }
}
