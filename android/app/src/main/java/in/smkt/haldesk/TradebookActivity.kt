package `in`.smkt.haldesk

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.*
import java.util.UUID

private val bg=Color(0xff0a0e14)
private val surface=Color(0xff121821)
private val accent=Color(0xff38bdf8)
private val green=Color(0xff00d084)
private val red=Color(0xffff4d5e)
private fun currency(x:Double)="₹%,.2f".format(java.util.Locale.forLanguageTag("en-IN"),x)
data class DeskState(val positions:List<FoPositionEntity> = emptyList(),val bookReady:Boolean=false,val ledger:List<TradeLedgerEntity> = emptyList(),
    val quote:Quote?=null,val message:String="",val busy:Boolean=false,val research:ResearchData?=null,val marks:Map<String,ContractMark> = emptyMap(), val syncBusy:Boolean=false,val goalRow:CachedSnapshotEntity?=null)
class MainViewModel(app:Application):AndroidViewModel(app){
    private val db=TradebookDb.get(app)
    private val appContext=app.applicationContext
    private fun snapshot(){RoomAutoCopies.capture(appContext,db.openHelper.writableDatabase)}
    fun saveAlert(row:PriceAlertEntity)=act{db.withTransaction{snapshot();dao.save(row)}}
    fun removeAlert(row:PriceAlertEntity)=act{db.withTransaction{snapshot();dao.remove(row)}}
    internal fun recordAmountOnlyClose(gross:Double,fees:Double,date:LocalDate,before:List<TradeLedgerEntity>,confirmed:Boolean,id:String)=act{
        db.withTransaction{
            require(dao.ledger().first()==before){"Saved ledger changed; reopen the review"}
            val row=planNativeAmountOnlyClose(gross,fees,date,LocalDate.now(ist),before,confirmed,id)
            requireNativeCloseAfterChargeCoverage(db.openHelper.writableDatabase,date)
            snapshot()
            dao.log(row)
        }
        ui.update{it.copy(message="Saved reviewed amount-only history; open positions unchanged")}
    }
    val dao=db.book()
    val prefs=settings(app)
    private val storedSession=MutableStateFlow(runCatching{prefs.getString(NativeSessionStore.KEY,null)}.getOrNull())
    internal val sessionEvidence=storedSession.asStateFlow()
    internal fun saveSession(review:NativeSessionReview,expected:String?)=act{
        db.withTransaction{
            require(prefs.getString(NativeSessionStore.KEY,null)==expected){"Session review changed; reopen review"}
            val positions=dao.positions().first();val ledger=dao.ledger().first()
            val now=System.currentTimeMillis()
            val raw=NativeSessionStore.encode(review)
            require(NativeSessionStore.decode(raw,positions,ledger,now)!=null){"Saved records or trading date changed; review again"}
            check(prefs.edit().putString(NativeSessionStore.KEY,raw).commit()){"Could not save encrypted session review"}
            storedSession.value=raw
        }
        ui.update{it.copy(message="Confirmed daily session review saved securely")}
    }
    internal fun clearSession(expected:String?)=act{
        db.withTransaction{
            require(prefs.getString(NativeSessionStore.KEY,null)==expected){"Session review changed; reload before clearing"}
            check(prefs.edit().remove(NativeSessionStore.KEY).commit()){"Could not clear session review"}
            storedSession.value=null
        }
        ui.update{it.copy(message="Session review cleared; trading history unchanged")}
    }
    private val markFeed=Marks(app)
    private val broker=Broker(app,db)
    private val pendingSync=MutableStateFlow<BrokerPreview?>(null)
    private val pendingRoll=MutableStateFlow<NativeRollPlan?>(null)
    internal val rolloverReview=pendingRoll.asStateFlow()
    private val rollMaster=NativeListedContracts(okhttp3.OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(45,java.util.concurrent.TimeUnit.SECONDS).build())
    internal suspend fun rolloverChoices(before:List<FoPositionEntity>):Map<String,List<NativeMarkIdentity>>{
        val listed=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){rollMaster.loadHal()}
        require(dao.positions().first()==before){"Saved positions changed; reopen rollover"}
        val today=LocalDate.now(ist)
        return before.associate{it.id to eligibleNativeRolloverTargets(it,listed.values,today)}
    }
    internal fun reviewRollover(before:List<FoPositionEntity>,requests:List<NativeRollRequest>,date:LocalDate)=act{
        pendingRoll.value=null
        ui.update{it.copy(message="Verifying listed rollover contracts…")}
        val listed=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){rollMaster.load(requests.map{it.key}.toSet())}
        require(dao.positions().first()==before){"Saved positions changed; reopen rollover"}
        pendingRoll.value=planNativeRollover(before,requests,listed,date)
        ui.update{it.copy(message="Review actual completed rollover before recording")}
    }
    fun cancelRollover(){pendingRoll.value=null}
    fun approveRollover(){
        val plan=pendingRoll.value?:return
        pendingRoll.value=null
        act{
            db.withTransaction{
                requireNativeCloseAfterChargeCoverage(db.openHelper.writableDatabase,plan.date)
                snapshot()
                applyNativeRollover(dao,plan)
            }
            ui.update{it.copy(message="Recorded linked rollover "+plan.group,marks=emptyMap())}
        }
    }
    internal val syncReview=pendingSync.asStateFlow()
    fun sync(){
        if(ui.value.syncBusy)return
        pendingSync.value=null
        ui.update{it.copy(syncBusy=true,message="Retrieving read-only broker preview…")}
        act{try{pendingSync.value=broker.preview();ui.update{it.copy(message="Review broker differences before saving")}}
            finally{ui.update{it.copy(syncBusy=false)}}}
    }
    fun cancelSync(){if(!ui.value.syncBusy){pendingSync.value=null;ui.update{it.copy(message="Broker preview cancelled; no changes applied")}}}
    fun approveSync(){
        if(ui.value.syncBusy)return
        val preview=pendingSync.value?:return
        pendingSync.value=null
        ui.update{it.copy(syncBusy=true)}
        act{try{val n=broker.apply(preview);ui.update{it.copy(message="Applied "+n+" explicitly approved broker records",marks=emptyMap())}}
            finally{ui.update{it.copy(syncBusy=false)}}}
    }
    private val credentials=SecretStore(appContext)
    fun hasBrokerCredential()=credentials.has("broker")
    fun hasMarketCredential()=credentials.has("direct")
    fun saveBrokerCredential(value:String)=act{
        require(value.isNotBlank()&&value.length<=16384&&value.none{it.isWhitespace()||it.isISOControl()}){"Enter a valid account access token"}
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){credentials.set("broker",value)}
        pendingSync.value=null
        ui.update{it.copy(message="Account access token saved securely")}
    }
    fun clearBrokerCredential()=act{
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){credentials.remove("broker")}
        pendingSync.value=null
        ui.update{it.copy(message="Account access token removed")}
    }
    fun test()=act{broker.test();ui.update{it.copy(message="Upstox profile connected")}}
    private val research=Research(app)
    internal suspend fun positionChoices():List<NativeMarkIdentity>{
        val listed=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){rollMaster.loadHal()}
        return eligibleNativePositionTargets(listed.values,System.currentTimeMillis())
    }
    internal suspend fun saveReviewedPosition(row:FoPositionEntity,before:FoPositionEntity?,selected:NativeMarkIdentity?){
        val verified=if(selected==null)row else{
            val actual=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){rollMaster.verifyPosition(selected.key)}
            require(actual==selected){"Listed contract changed or is unavailable; reload the list"}
            bindNativePositionListing(row,selected,System.currentTimeMillis())
        }
        db.withTransaction{
            require(before==null||before.id==verified.id){"Position identity changed"}
            if(selected!=null)require(nativeExpiryTime(selected.expiry)?.let{System.currentTimeMillis()<=it}==true){"Selected listing expired; reopen editor"}
            requireNativePositionCorrectionSafe(before,verified,dao.ledger().first())
            snapshot()
            if(before!=null)check(dao.removeVersion(before.id,before.payload)==1){"Position changed; reopen the editor"}
            dao.insertNewPosition(verified)
        }
        ui.update{it.copy(message="Saved reviewed position",marks=emptyMap())}
    }
    private val mcp=PublicSources(prefs)
    fun testMcp()=act{kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){mcp.rpc("tools/list",JSONObject()).getJSONArray("tools")};ui.update{it.copy(message="MCP tools connected")}}
    private val repo=HalRepository(app,dao)
    internal fun saveGoals(goal:NativeRecoveryGoals,reviewed:CachedSnapshotEntity?,ledger:List<TradeLedgerEntity>)=act{
        db.withTransaction{
            check(dao.cached("recovery-goals")==reviewed&&dao.ledger().first()==ledger){"Recovery records changed; reopen goals"}
            check(ledger.map{it.id}.toSet().containsAll(goal.openingRows)){"Opening ledger anchor changed"}
            snapshot()
            dao.cache(CachedSnapshotEntity("recovery-goals",goal.encode(),System.currentTimeMillis()))
        }
        ui.update{it.copy(message="Recovery goals and opening ledger saved together")}
    }
    private val ui=MutableStateFlow(DeskState())
    val state=combine(ui,dao.positions(),dao.ledger(),dao.recoveryGoals()){s,p,l,g->s.copy(positions=p,ledger=l,goalRow=g,bookReady=true)}
        .catch{emit(ui.value.copy(message="Book unavailable: "+it.message))}
        .stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),DeskState())
    fun act(block:suspend ()->Unit){viewModelScope.launch{try{block()}catch(e:Exception){ui.update{it.copy(message=e.message?:"Operation failed")}}}}
    fun refresh(){if(ui.value.busy)return;ui.update{it.copy(busy=true,message="")};act{val r=research.load();ui.update{it.copy(research=r)}};act{try{val q=repo.refresh();val marks=runCatching{markFeed.load(dao.positions().first())}.getOrDefault(emptyMap());ui.update{it.copy(quote=q,marks=marks)}}finally{ui.update{it.copy(busy=false)}}}}
    fun close(p:FoPositionEntity,lots:Int,exit:Double,fees:Double,date:LocalDate)=act{
        val plan=planNativeClose(p,lots,exit,fees,date)
        db.withTransaction{
            requireNativeCloseAfterChargeCoverage(db.openHelper.writableDatabase,date)
            snapshot()
            applyNativeClose(dao,plan)
        }
        ui.update{it.copy(message="Recorded "+lots+" completed lot(s) and actual charges",marks=emptyMap())}
    }
}
class TradebookActivity:ComponentActivity(){
    private val vm by viewModels<MainViewModel>()
    override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        setContent{MaterialTheme(colorScheme=darkColorScheme(primary=accent,background=bg,surface=surface)){
            Terminal(vm,intent.getIntExtra("tab",0).coerceIn(0,4))
        }}
    }
}
@Composable private fun Panel(title:String,body:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxWidth().border(1.dp,Color(0xff233044),RoundedCornerShape(12.dp))
        .background(surface,RoundedCornerShape(12.dp)).padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Text(title,style=MaterialTheme.typography.titleMedium);body()
    }
}
@Composable private fun Metric(text:String,color:Color=Color.White){Text(text,color=color,fontFamily=FontFamily.Monospace)}
@Composable private fun Form(title:String,names:List<String>,initial:List<String>,dismiss:()->Unit,review:((List<String>)->String)?=null,confirmLabel:String="Save",save:(List<String>)->Unit){
    val fields=remember{mutableStateListOf(*initial.toTypedArray())}
    var error by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=dismiss,title={Text(title)},text={Column(Modifier.verticalScroll(rememberScrollState())){
        names.forEachIndexed{i,n->OutlinedTextField(fields[i],{fields[i]=it},visualTransformation=if(n=="Authorization header")PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,label={Text(n)},singleLine=true)}
        if(review!=null){
            val preview=runCatching{review(fields.toList())}
            Text(preview.getOrElse{"Review unavailable: "+(it.message?:"Check entered values")},color=if(preview.isSuccess)Color.White else red)
        }
        if(error.isNotBlank())Text(error,color=red)
    }},confirmButton={TextButton(enabled=review==null||runCatching{review(fields.toList())}.isSuccess,onClick={try{save(fields.toList());dismiss()}catch(e:Exception){error=e.message?:"Check values"}}){Text(confirmLabel)}},
        dismissButton={TextButton(onClick=dismiss){Text("Cancel")}})
}
@Composable private fun Terminal(vm:MainViewModel,initialTab:Int){
    val s by vm.state.collectAsState()
    val brokerReview by vm.syncReview.collectAsState()
    val rolloverReview by vm.rolloverReview.collectAsState()
    var rolloverInventory by remember{mutableStateOf<List<FoPositionEntity>>(emptyList())}
    var tab by androidx.compose.runtime.saveable.rememberSaveable{mutableIntStateOf(initialTab)}
    var dialog by remember{mutableStateOf("")}
    var chosen by remember{mutableStateOf<FoPositionEntity?>(null)}
    var reviewedAmountLedger by remember{mutableStateOf<List<TradeLedgerEntity>>(emptyList())}
    val savedSession by vm.sessionEvidence.collectAsState()
    var reviewedSessionRecord by remember{mutableStateOf<String?>(null)}
    var reviewedInventory by remember{mutableStateOf<NativeSessionInventory?>(null)}
    var sessionError by remember{mutableStateOf("")}
    val goals=NativeRecoveryGoals.read(s.goalRow,vm.prefs,s.ledger)
    val target=goals?.startingLoss?:0.0
    var reveal by remember{mutableStateOf(false)}
    var token by remember{mutableStateOf("")}
    var now by remember{mutableLongStateOf(System.currentTimeMillis())}
    LaunchedEffect(Unit){while(true){kotlinx.coroutines.delay(10000);now=System.currentTimeMillis()}}
    LaunchedEffect(s.marks){now=System.currentTimeMillis()}
    var range by remember{mutableIntStateOf(63)}
    val ctx=androidx.compose.ui.platform.LocalContext.current
    val permission=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()){}
    val alerts by vm.dao.alerts().collectAsState(initial=emptyList())
    val freshMarks=s.positions.mapNotNull{p->
        val m=s.marks[p.id]
        if(m!=null&&usableNativeMark(JSONObject(p.payload),m,now))p.id to m else null
    }.toMap()
    val q=s.quote
    val freshSpot=q?.takeIf { !it.cached && now-it.time in 0..180000 }
    val anchor=goals?.openingRows.orEmpty()
    val recoveryRows=if(goals==null)emptyList() else s.ledger.filter{it.id !in anchor}.sortedBy{JSONObject(it.payload).optString("date")}
    val recovered=recoveryRows.sumOf{java.math.BigDecimal.valueOf(it.gross,2)-java.math.BigDecimal.valueOf(it.fees,2)}.toDouble()
    val net=s.ledger.sumOf{java.math.BigDecimal.valueOf(it.gross,2)-java.math.BigDecimal.valueOf(it.fees,2)}.toDouble()
    val openPnl=remember(s.positions,freshMarks,now){totalMtm(s.positions,freshMarks,now)}
    val sidedClose=remember(s.positions,freshMarks,now){nativeSidedCloseEstimate(s.positions,freshMarks,now)}
    val sessionReview=remember(s.positions,s.ledger,savedSession,now){
        NativeSessionStore.decode(savedSession,s.positions,s.ledger,now)
    }
    val session=remember(s.positions,s.ledger,freshMarks,sessionReview,now){
        nativeSessionPnl(s.positions,s.ledger,freshMarks,sessionReview,now)
    }
    LaunchedEffect(Unit){vm.refresh()}
    Scaffold(bottomBar={DeskNav(tab){tab=it}}){pad->key(tab){Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal=16.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        TextButton(onClick={(ctx as? android.app.Activity)?.finish()}){Text("‹  HAL Atlas")}
        PageTitle(tab)
        if(s.message.isNotBlank())Text(s.message,color=Color(0xfff5a623))
        if(!s.bookReady){if(s.message.isBlank())Text("Opening the saved Atlas book…");return@Column}
        when(tab){
            0->{InstrumentHero(q,now,s.busy,vm::refresh,::currency)
            Panel("Your position"){
                StatTiles(listOf("Indicative open P&L" to (openPnl?.let(::currency)?:"Review required"),"Booked net" to currency(net),
                    "Open legs" to s.positions.size.toString(),"Recovery remaining" to (if(goals==null)"Review required" else if(target>0)currency((target-recovered).coerceAtLeast(0.0)) else "Goal unset")))
                if(target>0)LinearProgressIndicator(progress={(recovered/target).toFloat().coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
            }
            if(q!=null)Details("Session statistics"){StatTiles(listOf("Open" to q.open,"High" to q.high,"Low" to q.low,"VWAP" to q.vwap).map{it.first to (it.second?.let(::currency)?:"—")}+("Volume" to (q.volume?.toString()?:"—")))}
            val stats=indicators(q?.candles.orEmpty())
            if(q!=null && freshSpot!=null){val votes=mutableListOf<Pair<String,Int>>()
                for(k in listOf("EMA 20","EMA 50"))stats[k]?.let{votes.add(k to q.price.compareTo(it))}
                q.vwap?.let{votes.add("VWAP" to q.price.compareTo(it))};stats["RSI 14"]?.let{votes.add("RSI 14" to (if(it>55)1 else if(it<45)-1 else 0))}
                stats["MACD histogram"]?.let{votes.add("MACD histogram" to it.compareTo(0.0))}
                s.research?.takeUnless{it.note.startsWith("Cached")}?.chain?.pcr?.let{votes.add("OI PCR" to (if(it>1.1)1 else if(it<0.9)-1 else 0))}
                if(votes.isNotEmpty())Panel("Daily market bias"){
                    val score=votes.sumOf{it.second}*100/votes.size
                    Metric((when{score>=70->"Strong bullish";score>=25->"Bullish";score<=-70->"Strong bearish";score<=-25->"Bearish";else->"Neutral"})+"  "+score)
                    votes.forEach{Text(it.first+" · "+when(it.second){1->"bullish";-1->"bearish";else->"neutral"})}
                }
            }
            s.research?.articles?.takeIf{it.isNotEmpty()}?.let{articles->Details("News and catalysts"){articles.forEach{a->
                TextButton(onClick={ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(a.url)))}){Text(a.title)}
                Text(a.date,style=MaterialTheme.typography.labelSmall)
            }}}
            q?.candles?.lastOrNull()?.let{c->Details("Intraday levels · "+c.day){val p=(c.high+c.low+c.close)/3
                listOf("P" to p,"R1" to 2*p-c.low,"S1" to 2*p-c.high,"R2" to p+c.high-c.low,"S2" to p-c.high+c.low,
                    "R3" to c.high+2*(p-c.low),"S3" to c.low-2*(c.high-p),"Camarilla R3" to c.close+1.1*(c.high-c.low)/4,"Camarilla R4" to c.close+1.1*(c.high-c.low)/2,"Camarilla S3" to c.close-1.1*(c.high-c.low)/4,"Camarilla S4" to c.close-1.1*(c.high-c.low)/2).forEach{Metric(it.first+"   "+currency(it.second))}
            }}}
            1->{var fundamentals by remember{mutableStateOf(false)}
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(!fundamentals,{fundamentals=false},{Text("Technicals & OI")});FilterChip(fundamentals,{fundamentals=true},{Text("Fundamentals")})}
                if(fundamentals){Panel("HAL fundamentals"){
                    val facts=s.research?.facts.orEmpty();if(facts.isEmpty())Text("Fundamentals unavailable")
                    facts.forEach{(k,v)->Metric(k+"  %,.2f".format(v))}
                    for(k in listOf("Order book and fresh awards","Engine deliveries and delivery schedule","Revenue conversion","Operating margin","Receivable collections")){
                        var reviewed by remember{mutableStateOf(vm.prefs.getBoolean("reviewed/"+k,false))}
                        Row{Checkbox(reviewed,{reviewed=it;vm.prefs.edit().putBoolean("reviewed/"+k,it).apply()});Text(k)}
                    }
                }}else{Panel("Daily closing prices"){Row{listOf("1M" to 21,"3M" to 63,"6M" to 126,"1Y" to 252).forEach{FilterChip(range==it.second,{range=it.second},{Text(it.first)})}}
                PriceChart(q?.candles.orEmpty(),range);Text("Close · cyan     EMA 20 · amber     EMA 50 · green")}
                Details("Technical indicators"){val rows=indicators(q?.candles.orEmpty());if(rows.isEmpty())Text("Daily candles unavailable")
                    rows.forEach{(k,v)->Metric(k+"   %.2f".format(v))}}
            }
            s.research?.chain?.let{chain->Panel("Option chain · "+chain.expiry){
                    Text(s.research?.note.orEmpty());Text("Call OI / LTP     Strike     Put LTP / OI")
                    chain.rows.sortedBy{kotlin.math.abs(it.strike-(q?.price?:0.0))}.take(11).sortedBy{it.strike}.forEach{r->
                        Metric(listOf(r.callOi,r.callPrice,r.strike,r.putPrice,r.putOi).joinToString("   "){it?.toString()?:"—"})
                    }
                    if(chain.recent(now)&&!s.research!!.note.startsWith("Cached")&&chain.complete){
                        Metric("Call OI wall  "+chain.rows.maxBy{it.callOi!!}.strike);Metric("Put OI wall  "+chain.rows.maxBy{it.putOi!!}.strike)
                        chain.pcr?.let{Metric("PCR   %.2f".format(it))};chain.pain()?.let{Metric("Max pain   "+currency(it))}
                        Text("Indicative chain totals · provider observation clocks may be unavailable")
                    }else Text("Chain aggregates unavailable: stale or incomplete observations.")
                }}
            }
            2->{Panel("Portfolio overview"){StatTiles(listOf("Indicative open P&L" to (openPnl?.let(::currency)?:"Review required"),"Open legs" to s.positions.size.toString(),
                "Today's P&L" to (session.net?.let{currency(it/100.0)}?:"Review required"),
                "Recorded net + open" to (openPnl?.let{currency(net+it)}?:"Review required")))
                Text("Open P&L uses fresh exact-contract last-traded prices, not executable prices. Recorded net includes saved ledger amounts and recorded charges only; combined value is not broker-certified lifetime P&L.")
                Metric("Indicative bid/ask close gross "+(sidedClose?.let(::currency)?:"Unavailable"))
                Text("Longs at bid, shorts at ask; requires provider-generated quote within 30 seconds and sufficient reported top-level quantity (treated as units). Excludes charges and slippage; actual depth units and execution remain unverified.")
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){Button(onClick={chosen=null;dialog="leg"}){Text("Add leg")};OutlinedButton(onClick={vm.sync()},enabled=!s.syncBusy){Text(if(s.syncBusy)"Retrieving…" else "Review Upstox sync")}}}
                if(s.positions.isNotEmpty())TextButton(onClick={rolloverInventory=s.positions.toList();dialog="rollover"}){Text("Record completed rollover")}
                Panel("Trading-session review"){
                    Text(session.reason)
                    session.gross?.let{Metric("Session gross "+currency(it/100.0))}
                    session.charges?.let{Metric("Actual session charges "+currency(it/100.0))}
                    if(sessionError.isNotBlank())Text(sessionError,color=red)
                    Text(if(sessionReview!=null)"Confirmed inputs saved for this trading date. Fresh contract marks are still required." else if(savedSession!=null)"Saved review is no longer valid for these records or this date. Review again." else "Confirm against actual broker records. Inputs are saved encrypted on this device, not posted to the ledger.")
                    if(savedSession!=null)TextButton(onClick={vm.clearSession(savedSession)}){Text("Clear saved session review")}
                    TextButton(onClick={
                        try{
                            reviewedInventory=nativeSessionInventory(s.positions,s.ledger,LocalDate.now(ist))
                            reviewedSessionRecord=savedSession
                            sessionError="";dialog="session"
                        }catch(e:Exception){sessionError=e.message?:"Session records require review"}
                    }){Text("Reconcile session")}
                }
                val legs=s.positions.map{JSONObject(it.payload)}
                if(q!=null && freshSpot!=null && legs.isNotEmpty()){
                    val gs=legs.map{j->val iv=nativeChainIv(s.research?.takeUnless{it.note.startsWith("Cached")}?.chain,j,now)
                        greeks(j,q.price,iv,LocalDate.now(ist),now)}
                    if(gs.all{it!=null})Details("Portfolio Greeks · 6.8% rate"){
                        val values=gs.filterNotNull();Metric("Delta %.2f".format(values.sumOf{it.delta}));Metric("Theta/day %.2f".format(values.sumOf{it.thetaDay}));Metric("Vega / IV point %.2f".format(values.sumOf{it.vegaPoint}))}
                    else Text("Portfolio Greeks unavailable until every contract has verified inputs.")
                }
                val payoffGroups=nativePayoffGroups(legs,now)
                if(payoffGroups==null)Text("Expiry payoff unavailable: saved contract inputs require review.",color=red)
                else if(payoffGroups.isNotEmpty()){
                    Panel("Conditional expiry payoff"){
                        Text("Entry-based gross economic P&L, not a live mark or margin forecast. Each expiry is separate; do not sum payoff bounds across dates.")
                        payoffGroups.forEach{group->
                            Details("Expiry "+group.expiry+" · "+group.legs.size+" contract(s)"){
                                if(!group.active)Text("Expired · reconcile actual settlement before modelling.")
                                else{
                                    Metric("Breakeven  "+breakevens(group.legs).joinToString{currency(it)}.ifBlank{"—"})
                                    val bounds=nativeExpiryBounds(group)
                                    if(bounds==null)Text("Conditional payoff bounds unavailable.")
                                    else{
                                        Metric("Maximum gross loss  "+(bounds.minimum?.let{currency(maxOf(0.0,-it))}?:"Unbounded"),color=red)
                                        Metric("Maximum gross P&L  "+(bounds.maximum?.let{currency(it)}?:"Unbounded gain"))
                                        Text("Bounds assume one non-negative settlement value for this expiry. Charges, margin, execution and physical delivery are excluded.")
                                    }
                                    var baseInput by remember(group.expiry,group.legs.map{it.toString()}){mutableStateOf("")}
                                    OutlinedTextField(baseInput,{if(it.length<=16)baseInput=it},label={Text("Hypothetical settlement base (₹)")},singleLine=true,modifier=Modifier.fillMaxWidth())
                                    val stress=baseInput.trim().toDoubleOrNull()?.let{nativeExpiryStress(group,it)}
                                    if(stress!=null){
                                        Text("Settlement stress · gross P&L")
                                        stress.forEach{row->Metric("${row.change}% · ${currency(row.settlement)} · ${currency(row.gross)}")}
                                    }else if(baseInput.isNotBlank())Text("Enter a positive finite settlement base up to ₹10,000,000.",color=red)
                                    if(freshSpot!=null && freshSpot.price.isFinite() && freshSpot.price>0 && freshSpot.price<=1e7){
                                        Text("Hypothetical common settlement ±15% around fresh spot; futures and underlying settlement may differ.")
                                        PayoffChart(group.legs,freshSpot.price)
                                        Metric("Gross if settled at reference spot  "+currency(payoff(group.legs,freshSpot.price)))
                                    }else Text("Spot reference unavailable or stale; spot-centred chart withheld.")
                                }
                            }
                        }
                    }
                }
                if(payoffGroups!=null && payoffGroups.isNotEmpty()){
                    Panel("Explicit dated settlement scenario"){
                        Text("Enter separate hypothetical futures and underlying settlement values for every applicable expiry. Gross economic P&L excludes charges, margin, cash flows and physical delivery.")
                        if(payoffGroups.any{!it.active})Text("Combined scenario withheld until expired contracts are reconciled.",color=red)
                        else{
                            val futureInputs=remember(legs.map{it.toString()}){mutableStateMapOf<String,String>()}
                            val spotInputs=remember(legs.map{it.toString()}){mutableStateMapOf<String,String>()}
                            payoffGroups.forEach{group->
                                if(group.legs.any{it.getString("type")=="FUT"}){
                                    OutlinedTextField(futureInputs[group.expiry].orEmpty(),{if(it.length<=16)futureInputs[group.expiry]=it},
                                        label={Text("Futures settlement · "+group.expiry)},singleLine=true,modifier=Modifier.fillMaxWidth())
                                }
                                if(group.legs.any{it.getString("type")!="FUT"}){
                                    OutlinedTextField(spotInputs[group.expiry].orEmpty(),{if(it.length<=16)spotInputs[group.expiry]=it},
                                        label={Text("Underlying settlement · "+group.expiry)},singleLine=true,modifier=Modifier.fillMaxWidth())
                                }
                            }
                            val result=nativeDatedSettlement(legs,now,
                                futureInputs.mapValues{it.value.trim().toDoubleOrNull()?:Double.NaN},
                                spotInputs.mapValues{it.value.trim().toDoubleOrNull()?:Double.NaN})
                            if(result==null)Text("Combined P&L withheld until every input is valid. Futures must be positive; underlying may be zero. Maximum input ₹10,000,000.")
                            else{
                                result.rows.forEach{row->
                                    Text(row.expiry)
                                    row.futuresGross?.let{Metric("Futures gross "+currency(it))}
                                    row.optionsGross?.let{Metric("Options gross "+currency(it))}
                                }
                                Metric("Hypothetical combined gross P&L "+currency(result.gross))
                            }
                        }
                    }
                }
                if(payoffGroups!=null && payoffGroups.isNotEmpty()){
                    Details("Pre-expiry scenario · model only"){
                        if(payoffGroups.any{!it.active})Text("Reconcile expired positions before modelling.",color=red)
                        else{
                            val signature=legs.map{it.toString()}
                            var horizonChoice by remember(signature){mutableIntStateOf(0)}
                            var scenarioSpot by remember(signature){mutableStateOf("")}
                            var scenarioIv by remember(signature){mutableStateOf("")}
                            var scenarioRate by remember(signature){mutableStateOf("6")}
                            var scenarioDividend by remember(signature){mutableStateOf("0")}
                            val firstExpiry=requireNotNull(nativeExpiryTime(payoffGroups.first().expiry))
                            val horizon=when(horizonChoice){1->now+7*86400000L;2->firstExpiry;else->now}
                            Text("European Black–Scholes options and theoretical cost-of-carry futures, ACT/365. One user-assumed IV for all options; no live pricing, volatility surface, execution costs, margin or settlement cash flows.")
                            Row{
                                TextButton(onClick={horizonChoice=0}){Text("Today")}
                                TextButton(onClick={horizonChoice=1}){Text("7 days")}
                                TextButton(onClick={horizonChoice=2}){Text("First expiry")}
                            }
                            Text("Selected horizon: "+when(horizonChoice){1->"7 calendar days";2->"First expiry · "+payoffGroups.first().expiry;else->"Today · calculation time"})
                            OutlinedTextField(scenarioSpot,{if(it.length<=16)scenarioSpot=it},label={Text("Assumed HAL spot (₹)")},singleLine=true,modifier=Modifier.fillMaxWidth())
                            if(payoffGroups.any{g->g.legs.any{it.getString("type")!="FUT"} && horizon<requireNotNull(nativeExpiryTime(g.expiry))}){
                                OutlinedTextField(scenarioIv,{if(it.length<=16)scenarioIv=it},label={Text("Assumed annual IV (%)")},singleLine=true,modifier=Modifier.fillMaxWidth())
                            }
                            OutlinedTextField(scenarioRate,{if(it.length<=16)scenarioRate=it},label={Text("Annual interest (%)")},singleLine=true,modifier=Modifier.fillMaxWidth())
                            OutlinedTextField(scenarioDividend,{if(it.length<=16)scenarioDividend=it},label={Text("Annual dividend yield (%)")},singleLine=true,modifier=Modifier.fillMaxWidth())
                            val result=nativeModelScenario(legs,now,horizon,
                                scenarioSpot.trim().toDoubleOrNull()?:Double.NaN,scenarioIv.trim().toDoubleOrNull(),
                                scenarioRate.trim().toDoubleOrNull()?:Double.NaN,scenarioDividend.trim().toDoubleOrNull()?:Double.NaN)
                            if(horizon>firstExpiry)Text("Horizon exceeds first expiry. Use a shorter horizon or the separate dated settlement scenario.",color=red)
                            else if(result==null)Text("Model withheld until assumptions are valid. Spot 0–10,000,000; IV >0–500% when required; interest −10–100%; dividend 0–100%.")
                            else{
                                result.rows.forEach{row->
                                    Text(row.expiry+" · "+row.side+" "+row.type+" · model "+currency(row.modelPrice))
                                    Metric("Gross from entry "+currency(row.gross))
                                }
                                Metric("Hypothetical combined gross P&L "+currency(result.gross))
                            }
                        }
                    }
                }
                s.positions.forEach{p->val j=JSONObject(p.payload);Panel(j.optString("side","BUY")+" HAL "+j.getString("type")+" · "+j.getString("expiry")){
                    Metric((j.optString("source","Manual"))+" · BE "+currency(when(j.getString("type")){"FUT"->j.getDouble("entry");"CE"->j.getDouble("strike")+j.getDouble("entry");else->j.getDouble("strike")-j.getDouble("entry")}));Metric("Qty "+j.getInt("lots")*j.getInt("lotSize")+"   Avg "+currency(j.getDouble("entry")))
                    val days=LocalDate.parse(j.getString("expiry")).toEpochDay()-LocalDate.now(ist).toEpochDay()
                    Text(when{days<0->"Expired · reconcile settlement";days<=5->"Rollover window · "+days+" days";else->days.toString()+" days to expiry"})
                    if(q!=null && freshSpot!=null){val iv=nativeChainIv(s.research?.takeUnless{it.note.startsWith("Cached")}?.chain,j,now)
                        greeks(j,q.price,iv,LocalDate.now(ist),now)?.let{Metric("Δ %.2f  Θ/day %.2f  Vega %.2f".format(it.delta,it.thetaDay,it.vegaPoint))}
                    }
                    freshMarks[p.id]?.let{Metric("LTP  "+currency(it.price))};for(k in listOf("stop","target"))if(!j.isNull(k))Metric(k+"  "+currency(j.getDouble(k)))
                    if(!j.isNull("strike"))Metric("Strike "+currency(j.getDouble("strike")))
                    Row{TextButton(onClick={chosen=p;dialog="leg"}){Text("Edit")};TextButton(onClick={chosen=p;dialog="close"}){Text("Close lots & log")}}
                }}
            }
            3->{riskSignals(vm.prefs,s.positions,s.ledger,freshMarks,goals?.tradeCap?:0.0,goals?.dailyCap?:0.0).values.forEach{Text(it,color=red)}
                if(nativeDailyCapBreached(session,goals?.dailyCap)==true)Text("Reconciled session daily loss cap reached",color=red)
                Panel("Recovery goal"){
                val months=goals?.months?:12
                Text(if(goals==null)"Recovery goal requires review" else if(target>0)currency((target-recovered).coerceAtLeast(0.0)) else "Set a starting loss",style=MaterialTheme.typography.headlineMedium)
                if(target>0){Text("Remaining to breakeven");LinearProgressIndicator(progress={(recovered/target).toFloat().coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())}
                if(goals!=null)StatTiles(listOf("Starting loss" to currency(target),"Recovered" to currency(recovered),"Monthly pace" to currency((target-recovered).coerceAtLeast(0.0)/months),"Booked net" to currency(net)))
                val trades=recoveryRows.filter{it.id.startsWith("history/") || JSONObject(it.payload).optString("kind")=="close"}
                if(trades.isNotEmpty()){
                    Metric("Win rate  %.1f%%".format(100.0*trades.count{it.gross>it.fees}/trades.size))
                    val loss=trades.sumOf{(it.fees-it.gross).coerceAtLeast(0L)}
                    Metric("Profit factor  "+if(loss==0L)"—" else "%.2f".format(trades.sumOf{(it.gross-it.fees).coerceAtLeast(0L)}.toDouble()/loss))
                }
                Metric("Daily cap  "+(goals?.dailyCap?.let(::currency)?:"Review required"));Metric("Per-trade cap  "+(goals?.tradeCap?.let(::currency)?:"Review required"))
                TextButton(onClick={dialog="goal"}){Text("Goals") }}
                if(goals!=null)Panel("Recovery trajectory"){RecoveryChart(recoveryRows.runningFold(-target){v,r->v+(java.math.BigDecimal.valueOf(r.gross,2)-java.math.BigDecimal.valueOf(r.fees,2)).toDouble()})}
                if(target>0)Panel("Milestones"){for(n in listOf(10,25,50,75,100))Text(n.toString()+"%   "+if(recovered>=target*n/100)"Reached" else "Pending")}
                var page by remember{mutableIntStateOf(0)}
                Panel("Realized ledger"){val last=(s.ledger.size-1).coerceAtLeast(0)/30;val current=page.coerceAtMost(last);s.ledger.asReversed().drop(current*30).take(30).forEach{r->val j=JSONObject(r.payload);Metric(j.optString("date","Opening balance")+"   "+currency((r.gross-r.fees)/100.0))}
                    if(last>0)Row{TextButton(onClick={page=current-1},enabled=current>0){Text("Previous")};TextButton(onClick={page=current+1},enabled=current<last){Text("Next")}}
                    TextButton(onClick={reviewedAmountLedger=s.ledger.toList();dialog="log"}){Text("Record amount-only history")}}
            }
            4->{Details("Upstox account access token"){
                Text("Market data: "+if(vm.hasMarketCredential())"configured in main Settings" else "configure in main Settings")
                Text("Account position sync: "+if(vm.hasBrokerCredential())"configured" else "not configured")
                Text("Separate read-only roles; clearing the account token does not clear the market token.")
                if(vm.prefs.contains("token")&&!vm.hasBrokerCredential())Text("An older native credential is preserved but inactive. Enter the current account access token explicitly.")
                OutlinedTextField(token,{token=it},singleLine=true,visualTransformation=PasswordVisualTransformation(),label={Text("New account access token")})
                Text(s.message)
                TextButton(onClick={vm.test()},enabled=vm.hasBrokerCredential()){Text("Test saved account token")}
                Row{TextButton(onClick={vm.saveBrokerCredential(token.trim());token=""},enabled=token.isNotBlank()){Text("Save account token")}
                    TextButton(onClick={token="";vm.clearBrokerCredential()},enabled=vm.hasBrokerCredential()){Text("Clear account token")}}}
                Details("NSE MCP server"){
                    Text(vm.prefs.getString("mcp","").orEmpty().ifBlank{"Unconfigured"})
                    TextButton(onClick={dialog="mcp"}){Text("Connection settings")}
                    TextButton(onClick={vm.testMcp()}){Text("Test MCP tools")}}
                Panel("Local alerts"){
                    var on by remember{mutableStateOf(vm.prefs.getBoolean("monitor",false))}
                    Text("15-minute background monitor");Switch(on,{on=it;vm.prefs.edit().putBoolean("monitor",it).apply();Monitor.schedule(ctx,it)})
                    Text("Daily-loss alerts require a saved current-session review, configured daily cap and fresh exact-contract marks. At most one notification per IST date; Android may delay background checks.")
                    if(android.os.Build.VERSION.SDK_INT>=33)TextButton(onClick={permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)}){Text("Allow notifications")}
                    for(a in alerts){Row{Text(a.kind+" "+currency(a.threshold));Switch(a.enabled,{vm.saveAlert(a.copy(enabled=it))});TextButton(onClick={vm.removeAlert(a)}){Text("Delete")}}}
                    TextButton(onClick={dialog="alert"}){Text("New alert")}
                }
                Details("Free data"){var yahoo by remember{mutableStateOf(vm.prefs.getBoolean("yahoo",true))};for((key,label) in listOf("nse" to "NSE Public","news" to "Google News RSS")){var active by remember{mutableStateOf(vm.prefs.getBoolean(key,true))};Text(label);Switch(active,{active=it;vm.prefs.edit().putBoolean(key,it).apply()})};Text("Yahoo Finance");Switch(yahoo,{yahoo=it;vm.prefs.edit().putBoolean("yahoo",it).apply()})}}
        }
    }}}
    rolloverReview?.let{plan->
        val before=rollCoverage(plan.before,LocalDate.now(ist))
        val after=rollCoverage(plan.after,LocalDate.now(ist))
        AlertDialog(onDismissRequest={vm.cancelRollover()},title={Text("Review completed rollover")},
            text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("Record only completed executions. No broker order will be sent.")
                for(r in plan.rows){
                    val old=JSONObject(r.close.record.payload);val p=JSONObject(r.opened.payload)
                    Text(old.getJSONObject("leg").getString("expiry")+" → "+p.getString("expiry")+" · "+p.getString("type")+" · "+p.getInt("lots")+" lots")
                    Text("Exit "+currency(old.getDouble("exit"))+" · new entry "+currency(p.getDouble("entry")))
                }
                Metric("Realised gross "+currency(plan.gross/100.0))
                Metric("Actual charges "+currency(plan.charges/100.0))
                Metric("Booked change "+currency((plan.gross-plan.charges)/100.0))
                Text("Nominal uncovered units: "+(before.uncovered?.toString()?:"unknown")+" → "+(after.uncovered?.toString()?:"unknown"))
                after.notes.forEach{Text(it,color=red)}
                Text("Only selected positions change. Expiry, strike and margin risk still require review.")
            }},confirmButton={TextButton(onClick={vm.approveRollover()}){Text("Record actual fills")}},
            dismissButton={TextButton(onClick={vm.cancelRollover()}){Text("Cancel")}})
    }
    brokerReview?.let{preview->
        val plan=preview.plan
        AlertDialog(onDismissRequest={vm.cancelSync()},title={Text("Review read-only Upstox import")},
            text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("No broker orders are sent. Saved positions are never closed or removed by sync.")
                plan.review.forEach{Text(it)}
                plan.conflicts.forEach{Text(it,color=red)}
                Text(if(plan.conflicts.isNotEmpty())"Resolve these differences manually before applying any records." else "${plan.writes.size} proposed local changes. Review expires after two minutes.")
            }},confirmButton={TextButton(onClick={vm.approveSync()},enabled=!s.syncBusy&&plan.conflicts.isEmpty()&&plan.writes.isNotEmpty()){Text("Apply reviewed changes")}},
            dismissButton={TextButton(onClick={vm.cancelSync()}){Text("Cancel")}})
    }
    val dismiss={dialog=""}
    when(dialog){
        "rollover"->NativeRolloverForm(vm,rolloverInventory,dismiss)
        "session"->reviewedInventory?.let{inv->
            val previous=sessionReview?.takeIf{it.inventory==inv}
            val names=listOf("Actual prior trading date","All actual session charges (including confirmed zero)","Type CONFIRM to reconcile against broker records")+
                inv.rows.flatMap{g->
                    val c=g.contract;val label=c.side+" "+c.type+" "+c.expiry+(c.strike?.let{" strike "+it}?:"")+" @ "+c.entry+" ("+g.totalLots+" lots total, "+g.closedLots+" closed)"
                    listOf(label+" · opening lots",label+" · prior settlement/close")
                }
            val initial=listOf(previous?.priorDate?.toString()?:"",previous?.charges?.let{(it/100.0).toString()}?:"","")+
                inv.rows.flatMap{g->
                    val old=previous?.rows?.singleOrNull{it.id==g.contract.id}
                    val suggested=g.contract.opened?.let{if(it==inv.day)0 else g.totalLots}
                    listOf(old?.openingLots?.toString()?:suggested?.toString()?:"",old?.priorMark?.toString()?:"")
                }
            Form("Reconcile actual trading session",names,initial,dismiss){a->
                val current=nativeSessionInventory(s.positions,s.ledger,LocalDate.now(ist))
                require(current==inv){"Saved records changed; reopen the review"}
                val rows=inv.rows.mapIndexed{i,g->NativeSessionInput(g.contract.id,a[3+2*i].toInt(),a[4+2*i].takeIf{it.isNotBlank()}?.toDouble())}
                val checked=prepareNativeSession(current,LocalDate.parse(a[0]),a[1].toDouble(),rows,a[2]=="CONFIRM")
                vm.saveSession(checked,reviewedSessionRecord)
                sessionError=""
            }
        }
        "alert"->Form("HAL spot alert",listOf("Condition: above / below / mtm above / mtm below","Threshold"),listOf("above",""),dismiss){a->
            val v=a[1].toDouble();require(v.isFinite() && (v>0 || a[0].startsWith("mtm")) && a[0] in listOf("above","below","mtm above","mtm below"))
            vm.saveAlert(PriceAlertEntity(UUID.randomUUID().toString(),when(a[0]){"above"->"Spot ≥";"below"->"Spot ≤";"mtm above"->"MTM ≥";else->"MTM ≤"},v,true))}
        "mcp"->Form("MCP connection",listOf("Server URL","Authorization header","Quote tool","Chain tool"),
            listOf("mcp","mcpAuth","quoteTool","chainTool").zip(listOf("","","get_stock_quote","get_option_chain")).map{vm.prefs.getString(it.first,it.second).orEmpty()},dismiss){a->
                val e=vm.prefs.edit();listOf("mcp","mcpAuth","quoteTool","chainTool").forEachIndexed{i,k->e.putString(k,a[i])};e.apply();vm.refresh()}
        "goal"->Form("Recovery goals",listOf("Starting loss today (₹)","Timeline (months)","Capital (₹)","Daily loss cap (₹)","Risk per trade (₹)","Type RESET to start a new opening ledger anchor"),
            listOf(goals?.startingLoss?.toString()?:"", (goals?.months?:12).toString(),goals?.capital?.toString()?:"",goals?.dailyCap?.toString()?:"",goals?.tradeCap?.toString()?:"",""),dismiss){a->
            val v=a[0].toDouble();val m=a[1].toInt()
            val reset=goals==null||goals.startingLoss!=v||a[5]=="RESET"
            if(reset)require(a[5]=="RESET"){"Type RESET to confirm a new recovery baseline"}
            val next=NativeRecoveryGoals(v,m,a[2].toDouble(),a[3].toDouble(),a[4].toDouble(),if(reset)s.ledger.map{it.id}.toSet() else anchor)
            vm.saveGoals(next,s.goalRow,s.ledger)}
        "close"->Form("Record completed close",listOf("Lots actually closed","Actual exit price","Actual charges (enter 0 only if confirmed)","Completed trade date"),listOf(JSONObject(chosen!!.payload).getInt("lots").toString(),"","",LocalDate.now(ist).toString()),dismiss,review={a->
            val p=chosen!!;val plan=planNativeClose(p,a[0].toIntOrNull()?:error("Enter whole lots"),a[1].toDoubleOrNull()?:error("Enter actual exit price"),a[2].toDoubleOrNull()?:error("Enter actual charges"),LocalDate.parse(a[3]),id="preview-close")
            val saved=JSONObject(p.payload);val remaining=plan.remaining?.let{JSONObject(it.payload).getInt("lots")}?:0
            val contract=saved.getString("type")+(if(saved.getString("type")=="FUT")"" else " "+saved.getDouble("strike"))
            "Review completed fill: "+saved.optString("side","BUY")+" HAL "+contract+" · "+saved.getString("expiry")+"\nGross realized "+currency(plan.record.gross/100.0)+" · Charges "+currency(plan.record.fees/100.0)+"\nNet realized "+currency(plan.record.gross/100.0-plan.record.fees/100.0)+" · Remaining lots "+remaining+"\nNo broker order will be sent. Confirm only an actual completed execution."
        },confirmLabel="Record actual close"){a->
            val p=chosen!!;val lots=a[0].toInt();val v=a[1].toDouble();val f=a[2].toDouble();val date=LocalDate.parse(a[3])
            planNativeClose(p,lots,v,f,date)
            vm.close(p,lots,v,f,date)
        }
        "log"->{
            val id=remember(reviewedAmountLedger){UUID.randomUUID().toString()}
            Form("Record actual amount-only history",
                listOf("Actual gross profit or loss (₹)","Actual charges (₹, including confirmed zero)","Actual close date","Type CONFIRM if not already recorded or imported"),
                listOf("","",LocalDate.now(ist).toString(),""),dismiss,review={a->
                    require(s.ledger==reviewedAmountLedger){"Saved ledger changed; reopen the review"}
                    val row=planNativeAmountOnlyClose(a[0].toDouble(),a[1].toDouble(),LocalDate.parse(a[2]),LocalDate.now(ist),reviewedAmountLedger,a[3].trim()=="CONFIRM",id)
                    "Actual gross "+currency(row.gross/100.0)+" · Charges "+currency(row.fees/100.0)+" · Net "+currency((row.gross-row.fees)/100.0)+
                        "\nAmount-only history cannot establish contract execution or session P&L. It does not close a saved position. Use Close lots & log for actual executions; do not enter duplicate statement totals."
                },confirmLabel="Record amount-only history"){a->
                vm.recordAmountOnlyClose(a[0].toDouble(),a[1].toDouble(),LocalDate.parse(a[2]),reviewedAmountLedger,a[3].trim()=="CONFIRM",id)
            }
        }
        "leg"->NativePositionForm(vm,chosen,dismiss)
    }
}
