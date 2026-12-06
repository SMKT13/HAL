package `in`.smkt.haldesk

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import java.time.Instant
import java.util.zip.GZIPInputStream
import okhttp3.OkHttpClient
import okhttp3.Request

/** Independent instrument-master verification, not a claim derived from saved portfolio metadata. */
internal fun listedNativeIdentity(c:JsonObject):NativeMarkIdentity?=runCatching{
    require(c["underlying_symbol"]?.asString=="HAL" && c["segment"]?.asString=="NSE_FO")
    val key=c["instrument_key"].asString
    require(key.matches(Regex("NSE_FO\\|[A-Za-z0-9]+")))
    val type=c["instrument_type"].asString
    require(type in listOf("FUT","PE","CE"))
    val rawExpiry=c["expiry"].asJsonPrimitive
    require(rawExpiry.isNumber)
    val expiry=Instant.ofEpochMilli(rawExpiry.asBigDecimal.longValueExact()).atZone(ist).toLocalDate().toString()
    val rawLot=c["lot_size"].asJsonPrimitive
    require(rawLot.isNumber)
    val lot=rawLot.asBigDecimal.intValueExact()
    require(lot in 1..100000)
    val strike=if(type=="FUT")null else c["strike_price"].asJsonPrimitive.let{
        require(it.isNumber);it.asDouble.also{v->require(v.isFinite()&&v>0)}
    }
    NativeMarkIdentity(key,type,expiry,lot,strike)
}.getOrNull()

/** Stream the full master; a repeated key (even an identical row) is ambiguous. */
internal fun readNativeListedContracts(reader:JsonReader,keys:Set<String>?):Map<String,NativeMarkIdentity>{
    val seen=mutableSetOf<String>()
    val matched=mutableMapOf<String,NativeMarkIdentity>()
    reader.beginArray()
    var count=0
    while(reader.hasNext()){
        require(++count<=300000){"Instrument master exceeds review limit"}
        val value=JsonParser.parseReader(reader)
        if(!value.isJsonObject)continue
        val c=value.asJsonObject
        val key=c["instrument_key"]?.takeIf{it.isJsonPrimitive&&it.asJsonPrimitive.isString}?.asString?:continue
        if(keys!=null&&key !in keys)continue
        if(!seen.add(key)){matched.remove(key);continue}
        listedNativeIdentity(c)?.let{matched[key]=it}
    }
    reader.endArray()
    require(reader.peek()==com.google.gson.stream.JsonToken.END_DOCUMENT){"Unexpected instrument master contents"}
    return matched.toMap()
}

internal class NativeListedContracts(private val http:OkHttpClient){
    private var observedAt=-1L
    private var requested=emptySet<String>()
    private var contracts=emptyMap<String,NativeMarkIdentity>()
    @Synchronized fun load(keys:Set<String>):Map<String,NativeMarkIdentity>{
        if(keys.isEmpty())return emptyMap()
        val now=android.os.SystemClock.elapsedRealtime()
        if(observedAt>=0 && now-observedAt in 0..299999 && requested.containsAll(keys))
            return contracts.filterKeys{it in keys}
        // A failed refresh cannot fall back to expired or partially downloaded data.
        observedAt=-1L;requested=emptySet();contracts=emptyMap()
        val next=download(keys)
        contracts=next;requested=keys.toSet();observedAt=android.os.SystemClock.elapsedRealtime()
        return next
    }
    // Discovery is read-only; the selected keys are checked separately at review.
    fun loadHal():Map<String,NativeMarkIdentity> = download(null)
    fun verifyPosition(key:String):NativeMarkIdentity? = download(setOf(key))[key]
    private fun download(keys:Set<String>?):Map<String,NativeMarkIdentity>{
        val req=Request.Builder().url("https://assets.upstox.com/market-quote/instruments/exchange/NSE.json.gz").build()
        return http.newCall(req).execute().use{response->
            require(response.isSuccessful){"Instrument master unavailable"}
            val body=requireNotNull(response.body)
            JsonReader(GZIPInputStream(body.byteStream()).reader(Charsets.UTF_8)).use{reader->readNativeListedContracts(reader,keys)}
        }
    }
}
