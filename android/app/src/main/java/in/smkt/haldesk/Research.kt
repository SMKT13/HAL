package `in`.smkt.haldesk

import android.content.Context
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.*
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.time.LocalDate
import kotlin.math.abs

data class Strike(val strike:Double,val callOi:Long?,val callPrice:Double?,val putPrice:Double?,val putOi:Long?,val iv:Double?,val callIv:Double?=null,
    val callIdentity:NativeMarkIdentity?=null,val putIdentity:NativeMarkIdentity?=null,
    val callIvAt:Long=0,val putIvAt:Long=0)
data class Chain(val expiry:String,val rows:List<Strike>,val retrievedAt:Long=0){
    val complete get()=rows.isNotEmpty() && rows.map{it.strike}.distinct().size==rows.size &&
        rows.all{it.strike.isFinite()&&it.strike>0&&it.callOi!=null&&it.callOi in 0..1000000000000L&&it.putOi!=null&&it.putOi in 0..1000000000000L}
    val pcr get()=if(complete && rows.sumOf{it.callOi!!.toDouble()}>0)rows.sumOf{it.putOi!!.toDouble()}/rows.sumOf{it.callOi!!.toDouble()} else null
    fun pain()=if(complete)rows.minByOrNull{p-> rows.sumOf{r->(p.strike-r.strike).coerceAtLeast(0.0)*r.callOi!!+(r.strike-p.strike).coerceAtLeast(0.0)*r.putOi!!}}?.strike else null
    fun recent(now:Long)=retrievedAt>0&&now-retrievedAt in 0..120000&&(nativeExpiryTime(expiry)?.let{now<=it}==true)
}
internal fun nativeChainIv(chain:Chain?,position:JSONObject,now:Long):Double?{
    val identity=nativeMarkIdentity(position)?:return null
    if(identity.type=="FUT"||chain==null||chain.expiry!=identity.expiry||!chain.recent(now))return null
    val row=chain.rows.singleOrNull{it.strike==identity.strike}?:return null
    val isPut=identity.type=="PE"
    val listed=if(isPut)row.putIdentity else row.callIdentity
    val at=if(isPut)row.putIvAt else row.callIvAt
    val iv=if(isPut)row.iv else row.callIv
    // Retrieval time is not a provider observation timestamp.
    return iv?.takeIf{listed==identity&&at>0&&now-at in 0..120000&&at<=chain.retrievedAt&&it.isFinite()&&it>0&&it<=500}
}
internal fun nativeChainOi(raw:JSONObject?,key:String):Long?{
    val n=(raw?.opt(key) as? Number)?.toDouble()?:return null
    return n.takeIf{it.isFinite()&&it in 0.0..1000000000000.0&&it==Math.rint(it)}?.toLong()
}
data class Article(val title:String,val url:String,val date:String)
data class ResearchData(val chain:Chain?,val facts:Map<String,Double>,val articles:List<Article>,val note:String="")
class Research(c:Context){
    private val prefs=settings(c)
    private val credentials=SecretStore(c.applicationContext)
    private val sources=PublicSources(prefs)
    private val dao=TradebookDb.get(c).book()
    private val http=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).callTimeout(45,java.util.concurrent.TimeUnit.SECONDS).build()
    private val listed=NativeListedContracts(http)
    private fun request(url:String,token:String?=null):String{
        val r=Request.Builder().url(url).header("User-Agent","Mozilla/5.0")
        if(token!=null)r.header("Authorization","Bearer "+token)
        return http.newCall(r.build()).execute().use{require(it.isSuccessful);it.body!!.string()}
    }
    private fun chain(token:String):Chain{
        val root="https://api.upstox.com/v2/option/"
        val key="instrument_key=NSE_EQ%7CINE066F01020"
        val contractsDoc=JSONObject(request(root+"contract?"+key,token));require(contractsDoc.optString("status")=="success")
        val contracts=contractsDoc.getJSONArray("data")
        val now=System.currentTimeMillis()
        val expiry=(0 until contracts.length()).map{contracts.getJSONObject(it)}
            .filter{it.optString("underlying_key")==halKey||it.optString("underlying_symbol")=="HAL"}
            .map{it.getString("expiry")}.filter{nativeExpiryTime(it)?.let{end->end>=now}==true}.min()
        val doc=JSONObject(request(root+"chain?"+key+"&expiry_date="+expiry,token));require(doc.optString("status")=="success")
        val retrieved=System.currentTimeMillis()
        val a=doc.getJSONArray("data");require(a.length() in 1..5000)
        val rawRows=(0 until a.length()).map{a.getJSONObject(it)}
        require(rawRows.all{it.optString("underlying_key")==halKey&&it.optString("expiry")==expiry}){"Option chain identity mismatch"}
        val keys=rawRows.flatMap{r->listOfNotNull(r.optJSONObject("call_options"),r.optJSONObject("put_options")).map{it.getString("instrument_key")}}
        require(keys.distinct().size==keys.size){"Duplicate option contracts"}
        val identities=listed.load(keys.toSet())
        val rows=rawRows.map{r->
            val strike=r.getDouble("strike_price");require(strike.isFinite()&&strike>0)
            val c=r.optJSONObject("call_options");val p=r.optJSONObject("put_options")
            fun identity(o:JSONObject?,type:String)=o?.optString("instrument_key")?.let{identities[it]}?.takeIf{it.type==type&&it.expiry==expiry&&it.strike==strike}
            val ci=identity(c,"CE");val pi=identity(p,"PE")
            val cm=c?.optJSONObject("market_data")?.takeIf{ci!=null};val pm=p?.optJSONObject("market_data")?.takeIf{pi!=null}
            val cg=c?.optJSONObject("option_greeks")?.takeIf{ci!=null};val pg=p?.optJSONObject("option_greeks")?.takeIf{pi!=null}
            fun price(j:JSONObject?)=(j?.opt("ltp") as? Number)?.toDouble()?.takeIf{it.isFinite()&&it>=0}
            fun iv(j:JSONObject?)=(j?.opt("iv") as? Number)?.toDouble()?.takeIf{it.isFinite()&&it>0&&it<=500}
            Strike(strike,nativeChainOi(cm,"oi"),price(cm),price(pm),nativeChainOi(pm,"oi"),iv(pg),iv(cg),ci,pi,MarketClient.epoch(cg?.opt("timestamp")),MarketClient.epoch(pg?.opt("timestamp")))
        }
        require(rows.map{it.strike}.distinct().size==rows.size){"Duplicate option strikes"}
        return Chain(expiry,rows.sortedBy{it.strike},retrieved)
    }
    private fun facts():Map<String,Double>{
        val r=JSONObject(request("https://query1.finance.yahoo.com/v10/finance/quoteSummary/HAL.NS?modules=summaryDetail,defaultKeyStatistics,financialData")).getJSONObject("quoteSummary").getJSONArray("result").getJSONObject(0)
        val names=mapOf("marketCap" to "Market cap (₹ Cr)","trailingPE" to "P/E TTM","priceToBook" to "P/B","returnOnEquity" to "ROE (%)","trailingEps" to "EPS TTM","dividendYield" to "Dividend yield (%)","revenueGrowth" to "Revenue growth (%)","profitMargins" to "Profit margin (%)","debtToEquity" to "Debt/equity (%)","fiftyTwoWeekHigh" to "52W high","fiftyTwoWeekLow" to "52W low","targetMeanPrice" to "Analyst target")
        return buildMap{for(group in r.keys()){val fields=r.optJSONObject(group)?:continue
            for((k,n) in names){val x=fields.optJSONObject(k)?.optDouble("raw")?:continue
                if(x.isFinite())put(n,when(k){"marketCap"->x/1e7;"returnOnEquity","dividendYield","revenueGrowth","profitMargins"->100*x;else->x})}
        }}
    }
    private fun news():List<Article>{
        val rss=request("https://news.google.com/rss/search?q=Hindustan+Aeronautics+HAL+NSE+stock&hl=en-IN&gl=IN&ceid=IN:en")
        val p=Xml.newPullParser();p.setInput(rss.reader());val rows=mutableListOf<Article>()
        var inside=false;var title="";var url="";var date=""
        while(p.eventType!=XmlPullParser.END_DOCUMENT && rows.size<12){
            if(p.eventType==XmlPullParser.START_TAG)when(p.name){
                "item"->{inside=true;title="";url="";date=""}
                "title"->if(inside)title=p.nextText()
                "link"->if(inside)url=p.nextText()
                "pubDate"->if(inside)date=p.nextText()
            }else if(p.eventType==XmlPullParser.END_TAG && p.name=="item"){inside=false;if(title.isNotBlank()&&url.startsWith("https://"))rows.add(Article(title,url,date))}
            p.next()
        };return rows
    }
    private fun publicChain(json:JSONObject):Chain{
        val rec=json.optJSONObject("records")?:json
        val a=rec.getJSONArray("data")
        val groups=(0 until a.length()).map{a.getJSONObject(it)}.groupBy{it.getString("expiryDate")}
        val fmt=java.time.format.DateTimeFormatter.ofPattern("dd-MMM-yyyy",java.util.Locale.ENGLISH)
        val now=System.currentTimeMillis()
        val expiry=groups.keys.map{key->key to runCatching{LocalDate.parse(key,fmt)}.getOrElse{LocalDate.parse(key)}}.filter{nativeExpiryTime(it.second.toString())?.let{end->end>=now}==true}.minBy{it.second}
        val rows=groups.getValue(expiry.first).map{r->
            val c=r.optJSONObject("CE");val p=r.optJSONObject("PE")
            fun oi(o:JSONObject?)=nativeChainOi(o,"openInterest")
            fun value(o:JSONObject?,k:String)=o?.optDouble(k)?.takeIf{it.isFinite()&&it>=0}
            Strike(r.getDouble("strikePrice"),oi(c),value(c,"lastPrice"),value(p,"lastPrice"),oi(p),value(p,"impliedVolatility")?.takeIf{it>0},value(c,"impliedVolatility")?.takeIf{it>0})
        }
        require(rows.size in 1..5000&&rows.all{it.strike.isFinite()&&it.strike>0}&&rows.map{it.strike}.distinct().size==rows.size)
        // Public rows are indicative, without independently verified lot/IV clocks.
        return Chain(expiry.second.toString(),rows.sortedBy{it.strike},now)
    }
    suspend fun load()=withContext(Dispatchers.IO){
        val t=credentials.get("direct")
        var label="Upstox"
        var chain=if(t.isBlank())null else runCatching{chain(t)}.getOrNull()
        if(chain==null && !prefs.getString("mcp","").isNullOrBlank()){
            label="NSE MCP";chain=runCatching{
                val r=sources.rpc("tools/call",JSONObject().put("name",prefs.getString("chainTool","get_option_chain")).put("arguments",JSONObject().put("symbol","HAL")))
                publicChain(r.optJSONObject("structuredContent")?:JSONObject(r.getJSONArray("content").getJSONObject(0).getString("text")))
            }.getOrNull()
        }
        if(chain==null && prefs.getBoolean("nse",true)){
            label="NSE Public";chain=runCatching{publicChain(sources.nse("/api/option-chain-equities?symbol=HAL"))}.getOrNull()
        }
        require(t==credentials.get("direct")){"Market connection changed; refresh again"}
        val gson=com.google.gson.Gson()
        val live=ResearchData(chain,if(prefs.getBoolean("yahoo",true))runCatching{facts()}.getOrDefault(emptyMap()) else emptyMap(),
            if(prefs.getBoolean("news",true))runCatching{news()}.getOrDefault(emptyList()) else emptyList(),
            if(chain!=null)label+" · retrieved "+java.time.ZonedDateTime.now(ist).toLocalDateTime() else "Option chain unavailable")
        if(live.chain!=null || live.facts.isNotEmpty() || live.articles.isNotEmpty()){
            dao.cache(CachedSnapshotEntity("research",gson.toJson(live),System.currentTimeMillis()));live
        }else dao.cached("research")?.let{val cached=gson.fromJson(it.payload,ResearchData::class.java)
            cached.copy(note="Cached · "+cached.note)}?:live
    }
}
