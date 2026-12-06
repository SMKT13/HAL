package `in`.smkt.haldesk
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk=[28])
class NativeAccountingSafetyTest {
 @Test fun nativeExpiryClockMatchesWebAndAndroidRules(){
   for((date,time) in listOf("2026-08-02" to "15:30","2026-08-03" to "15:40","2026-12-07" to "15:45")){
     val expected=Instant.parse(date+"T"+time+":00+05:30").toEpochMilli()
     assertEquals(expected,nativeExpiryTime(date))
     val p=JSONObject().put("expiry",date).put("type","FUT").put("lotSize",150).put("instrumentKey","NSE_FO|123")
     val mark=ContractMark(5000.0,null,expected-1000,nativeMarkIdentity(p),expected-1000)
     assertTrue(usableNativeMark(p,mark,expected-1))
     assertFalse(usableNativeMark(p,mark,expected+1))
   }
 }
 @Test fun openingDateAliasesAreNeverSilentlyConflicted(){
   val p=JSONObject().put("opened","2026-12-01")
   assertEquals(LocalDate.parse("2026-12-01"),recordedOpeningDate(p))
   p.put("openedDate","2026-12-02");assertNull(recordedOpeningDate(p))
   p.put("openedDate","2026-12-01");assertEquals(LocalDate.parse("2026-12-01"),recordedOpeningDate(p))
 }
 @Test fun nativeMarksCannotSurviveContractIdentityChangesOrStaleTradeTime(){
   val now=Instant.parse("2026-12-05T10:00:00Z").toEpochMilli()
   val p=JSONObject().put("expiry","2026-12-29").put("type","PE").put("strike",4400).put("lotSize",150).put("instrumentKey","NSE_FO|123")
   val mark=ContractMark(30.0,null,now-1000,nativeMarkIdentity(p),now-2000)
   assertNotNull(mark.identity)
   assertTrue(usableNativeMark(p,mark,now))
   for((k,v) in listOf("instrumentKey" to "NSE_FO|456","type" to "CE","expiry" to "2027-01-26","strike" to 4500,"lotSize" to 100)){
     assertFalse(k,usableNativeMark(JSONObject(p.toString()).put(k,v),mark,now))
   }
   assertFalse(usableNativeMark(JSONObject(p.toString()).apply{remove("instrumentKey")},mark,now))
   assertFalse(usableNativeMark(p,mark.copy(identity=null),now))
   assertFalse(usableNativeMark(p,mark.copy(lastTradeTime=now-300001),now))
   assertFalse(usableNativeMark(p,mark.copy(lastTradeTime=now+1),now))
   assertFalse(usableNativeMark(p,mark.copy(time=now-180001),now))
   assertTrue(usableNativeMark(p,mark,now))
 }

 @Test fun nativePartialAndFullClosesKeepSignedPnlAndDoNotPrematurelyMarkContractClosed(){
   val date=LocalDate.parse("2026-12-04")
   val j=JSONObject().put("type","PE").put("side","SELL").put("expiry","2026-12-29").put("strike",4400).put("lots",2).put("lotSize",150).put("entry",29.45).put("instrumentKey","NSE_FO|123")
   val p=FoPositionEntity("native",j.toString())
   val partial=planNativeClose(p,1,10.0,15.0,date,date,"partial")
   assertEquals(291750L,partial.record.gross)
   assertEquals(1500L,partial.record.fees)
   assertNull(partial.fullyClosedKey)
   assertEquals(1,JSONObject(partial.remaining!!.payload).getInt("lots"))
   assertEquals(29.45,JSONObject(partial.remaining.payload).getDouble("entry"),0.0)
   assertEquals(2,j.getInt("lots"))
   val full=planNativeClose(partial.remaining,1,40.0,0.0,date,date,"full")
   assertEquals(-158250L,full.record.gross)
   assertNull(full.remaining)
   assertEquals("NSE_FO|123",full.fullyClosedKey)
   assertThrows(IllegalArgumentException::class.java){planNativeClose(p,3,10.0,0.0,date,date)}
   assertThrows(IllegalArgumentException::class.java){planNativeClose(p,1,10.0,-1.0,date,date)}
   assertThrows(IllegalArgumentException::class.java){planNativeClose(p,1,10.0,0.0,date.plusDays(1),date)}
 }


 @Test fun nativePayoffGroupsKeepSignedExpiriesSeparateAndWithholdExpired(){
   fun leg(type:String,side:String,expiry:String)=JSONObject().put("type",type).put("side",side).put("expiry",expiry)
     .put("lots",1).put("lotSize",150).put("entry",if(type=="FUT")5000 else 25).put("strike",4400)
   val before=Instant.parse("2026-12-07T15:45:00+05:30").toEpochMilli()
   val legs=listOf(leg("FUT","BUY","2026-12-07"),leg("PE","BUY","2026-12-29"),leg("CE","SELL","2026-12-29"))
   val groups=requireNotNull(nativePayoffGroups(legs,before))
   assertEquals(listOf("2026-12-07","2026-12-29"),groups.map{it.expiry})
   assertTrue(groups.all{it.active})
   assertEquals(2,groups[1].legs.size)
   assertEquals(-15000.0,payoff(groups[1].legs,4500.0),0.001)
   assertFalse(requireNotNull(nativePayoffGroups(legs,before+1))[0].active)
   assertNull(nativePayoffGroups(listOf(leg("FUT","BUY","invalid")),before))
   assertNull(nativePayoffGroups(listOf(leg("FUT","BUY","2026-12-29").put("lots",1.5)),before))
 }

 @Test fun nativeSignedBoundsAndStressMatchConditionalExpiryArithmetic(){
   val date="2026-12-29";val now=Instant.parse("2026-12-06T10:00:00Z").toEpochMilli()
   fun leg(type:String,side:String,entry:Double,strike:Double=4400.0)=JSONObject().put("type",type).put("side",side)
      .put("expiry",date).put("lots",2).put("lotSize",150).put("entry",entry).put("strike",strike)
   fun group(vararg legs:JSONObject)=requireNotNull(nativePayoffGroups(legs.toList(),now)).single()
   val protected=group(leg("FUT","BUY",4927.35),leg("PE","BUY",29.45))
   val b=requireNotNull(nativeExpiryBounds(protected))
   assertEquals(-167040.0,b.minimum!!,0.001);assertNull(b.maximum);assertEquals(300L,b.tailSlope)
   val naked=group(leg("CE","SELL",29.45))
   val n=requireNotNull(nativeExpiryBounds(naked))
   assertNull(n.minimum);assertEquals(8835.0,n.maximum!!,0.001);assertEquals(-300L,n.tailSlope)
   val covered=group(leg("FUT","BUY",4927.35),leg("CE","SELL",29.45,5000.0))
   val c=requireNotNull(nativeExpiryBounds(covered))
   assertEquals(0L,c.tailSlope);assertEquals(30630.0,c.maximum!!,0.001)
   val stress=requireNotNull(nativeExpiryStress(protected,5000.0))
   assertEquals(listOf(-20,-10,-5,0,5,10,20),stress.map{it.change})
   assertEquals(12960.0,stress[3].gross,0.001)
   assertNull(nativeExpiryStress(protected,0.0));assertNull(nativeExpiryStress(protected,Double.NaN))
   assertNull(nativeExpiryBounds(protected.copy(active=false)))
   assertNull(nativeExpiryStress(protected.copy(active=false),5000.0))
 }

 @Test fun nativeDatedSettlementRequiresEveryDistinctSettlementInput(){
   val now=Instant.parse("2026-12-06T10:00:00Z").toEpochMilli()
   val dec="2026-12-29";val jan="2027-01-26"
   fun leg(type:String,side:String,date:String,entry:Double)=JSONObject().put("type",type).put("side",side)
      .put("expiry",date).put("lots",1).put("lotSize",150).put("entry",entry).put("strike",4400)
   val legs=listOf(leg("FUT","BUY",dec,5000.0),leg("PE","BUY",dec,25.0),leg("CE","SELL",jan,30.0))
   val futures=mapOf(dec to 4900.0);val spots=mapOf(dec to 4300.0,jan to 4500.0)
   val result=requireNotNull(nativeDatedSettlement(legs,now,futures,spots))
   assertEquals(-15000.0,result.rows[0].futuresGross!!,0.001)
   assertEquals(11250.0,result.rows[0].optionsGross!!,0.001)
   assertNull(result.rows[1].futuresGross)
   assertEquals(-10500.0,result.rows[1].optionsGross!!,0.001)
   assertEquals(-14250.0,result.gross,0.001)
   assertNull(nativeDatedSettlement(legs,now,futures,mapOf(dec to 4300.0)))
   assertNull(nativeDatedSettlement(legs,now,futures+mapOf(jan to 4500.0),spots))
   assertNull(nativeDatedSettlement(legs,now,mapOf(dec to 0.0),spots))
   assertNull(nativeDatedSettlement(legs,now,futures,spots+mapOf(dec to Double.NaN)))
   assertNotNull(nativeDatedSettlement(legs,now,futures,spots+mapOf(dec to 0.0)))
   assertNull(nativeDatedSettlement(legs,requireNotNull(nativeExpiryTime(dec))+1,futures,spots))
   assertNull(nativeDatedSettlement(emptyList(),now,emptyMap(),emptyMap()))
 }

 @Test fun nativePreExpiryModelSupportsSignedOptionsAndRejectsCrossedExpiry(){
   val now=Instant.parse("2026-12-06T10:00:00Z").toEpochMilli()
   val date="2026-12-29";val later="2027-01-26";val expiry=requireNotNull(nativeExpiryTime(date))
   fun leg(type:String,side:String,entry:Double,whenDate:String=date)=JSONObject().put("type",type).put("side",side)
     .put("expiry",whenDate).put("lots",2).put("lotSize",150).put("entry",entry).put("strike",4400)
   val book=listOf(leg("FUT","BUY",4927.35),leg("PE","BUY",29.45))
   val terminal=requireNotNull(nativeModelScenario(book,now,expiry,4400.0,null,6.0,0.0))
   assertEquals(-167040.0,terminal.gross,0.001)
   val call=leg("CE","BUY",30.0);val put=leg("PE","BUY",30.0)
   val pair=requireNotNull(nativeModelScenario(listOf(call,put),now,now,4500.0,25.0,6.0,1.0))
   val years=(expiry-now)/31536000000.0
   assertEquals(4500*kotlin.math.exp(-.01*years)-4400*kotlin.math.exp(-.06*years),pair.rows[0].modelPrice-pair.rows[1].modelPrice,0.01)
   val short=requireNotNull(nativeModelScenario(listOf(leg("CE","SELL",30.0)),now,now,4500.0,25.0,6.0,1.0))
   assertEquals(-pair.rows[0].gross,short.gross,0.001)
   assertNotNull(nativeModelScenario(listOf(call,leg("PE","BUY",30.0,later)),now,expiry,4500.0,25.0,6.0,0.0))
   assertNull(nativeModelScenario(book,now,now,4500.0,null,6.0,0.0))
   assertNull(nativeModelScenario(book,now,expiry+1,4500.0,25.0,6.0,0.0))
   assertNull(nativeModelScenario(book,now,now-1,4500.0,25.0,6.0,0.0))
   assertNull(nativeModelScenario(book,now,now,4500.0,Double.NaN,6.0,0.0))
   assertNull(nativeModelScenario(book,now,now,4500.0,25.0,Double.NaN,0.0))
 }

 @Test fun nativePositionReviewSupportsAllSidesAndPreservesReviewedIdentity(){
   val today=LocalDate.parse("2026-12-06")
   val fields=listOf("BUY","PE","2026-12-29","4400","2","150","29.45","","","2026-12-01")
   fun edited(index:Int,value:String)=fields.toMutableList().apply{this[index]=value}
   val p=planNativePosition(null,"reviewed",fields,today)
   val j=JSONObject(p.payload)
   assertEquals(300L,quantity(j));assertEquals("2026-12-01",j.getString("openedDate"));assertFalse(j.has("instrumentKey"))
   val existing=p.copy(payload=j.put("instrumentKey","NSE_FO|123").put("source","Broker").toString())
   val same=planNativePosition(existing,"reviewed",edited(6,"30"),today)
   assertEquals("NSE_FO|123",JSONObject(same.payload).getString("instrumentKey"))
   val short=JSONObject(planNativePosition(existing,"reviewed",edited(0,"SELL"),today).payload)
   assertEquals(-300L,quantity(short));assertFalse(short.has("instrumentKey"))
   assertTrue(JSONObject(existing.payload).has("instrumentKey"))
   for(type in listOf("FUT","PE","CE"))for(side in listOf("BUY","SELL")){
      val a=fields.toMutableList().apply{this[0]=side;this[1]=type}
      val row=JSONObject(planNativePosition(null,"fixture",a,today).payload)
      assertEquals(type,row.getString("type"));assertEquals(side,row.getString("side"))
      assertEquals(type!="FUT",row.has("strike"))
   }
   assertThrows(IllegalArgumentException::class.java){planNativePosition(existing,"different",fields,today)}
   assertThrows(IllegalArgumentException::class.java){planNativePosition(null,"fixture",edited(6,"10000001"),today)}
   assertThrows(IllegalArgumentException::class.java){planNativePosition(null,"fixture",edited(9,"2026-12-07"),today)}
   assertThrows(IllegalArgumentException::class.java){planNativePosition(null,"fixture",edited(4,"1.5"),today)}
 }

 @Test fun selectedPositionListingMustMatchExactIdentityAndRemainActive(){
   val today=LocalDate.parse("2026-12-06")
   val now=Instant.parse("2026-12-06T10:00:00Z").toEpochMilli()
   val fields=listOf("SELL","CE","2026-12-29","4400","2","150","29.45","","","2026-12-01")
   val row=planNativePosition(null,"fixture",fields,today)
   val target=NativeMarkIdentity("NSE_FO|123","CE","2026-12-29",150,4400.0)
   val bound=bindNativePositionListing(row,target,now)
   assertEquals(target,nativeMarkIdentity(JSONObject(bound.payload)))
   assertFalse(JSONObject(row.payload).has("instrumentKey"))
   assertThrows(IllegalArgumentException::class.java){bindNativePositionListing(row,target.copy(lotSize=100),now)}
   assertThrows(IllegalArgumentException::class.java){bindNativePositionListing(row,target.copy(strike=4500.0),now)}
   assertThrows(IllegalArgumentException::class.java){bindNativePositionListing(row,target.copy(type="PE"),now)}
   assertThrows(IllegalArgumentException::class.java){bindNativePositionListing(row,target,requireNotNull(nativeExpiryTime(target.expiry))+1)}
   assertTrue(eligibleNativePositionTargets(listOf(target,target),now).isEmpty())
   assertEquals(listOf(target),eligibleNativePositionTargets(listOf(target,target.copy(key="NSE_FO|456",expiry="2026-11-24")),now))
 }

 @Test fun nativeIndicativeOpenPnlRequiresConsistentSignedInventoryAndMarks(){
   val now=Instant.parse("2026-12-06T10:00:00Z").toEpochMilli()
   fun row(id:String,side:String)=FoPositionEntity(id,JSONObject().put("id",id).put("side",side).put("type","CE")
      .put("expiry","2026-12-29").put("strike",4400).put("entry",30).put("lots",2).put("lotSize",150)
      .put("instrumentKey","NSE_FO|123").toString())
   val long=row("long","BUY");val short=row("short","SELL")
   val identity=requireNotNull(nativeMarkIdentity(JSONObject(long.payload)))
   val mark=ContractMark(40.0,null,now-1000,identity,now-2000)
   assertEquals(3000.0,totalMtm(listOf(long),mapOf(long.id to mark),now)!!,0.001)
   assertEquals(-3000.0,totalMtm(listOf(short),mapOf(short.id to mark),now)!!,0.001)
   val book=listOf(long,short);val marks=mapOf(long.id to mark,short.id to mark)
   assertEquals(0.0,totalMtm(book,marks,now)!!,0.001)
   assertNull(totalMtm(book,mapOf(long.id to mark),now))
   assertNull(totalMtm(book,marks+(short.id to mark.copy(price=41.0)),now))
   assertNull(totalMtm(listOf(long,long),marks,now))
   for((key,value) in listOf("lots" to 1.5,"side" to "UNKNOWN","entry" to -1,"id" to "different")){
      val bad=long.copy(payload=JSONObject(long.payload).put(key,value).toString())
      assertNull(totalMtm(listOf(bad),marks,now))
   }
   assertNull(totalMtm(listOf(long),mapOf(long.id to mark.copy(price=1e8)),now))
   assertNull(totalMtm(book,marks,now+301000))
   assertEquals(0.0,totalMtm(emptyList(),emptyMap(),now)!!,0.0)
 }

 @Test fun amountOnlyHistoryRequiresActualReconciliationAndRejectsAmbiguousDuplicate(){
    val today=LocalDate.parse("2026-12-06");val date=today.minusDays(1)
    val row=planNativeAmountOnlyClose(-1250.25,12.5,date,today,emptyList(),true,"actual")
    assertEquals(-125025L,row.gross);assertEquals(1250L,row.fees)
    assertFalse(JSONObject(row.payload).has("leg"))
    assertThrows(IllegalArgumentException::class.java){planNativeAmountOnlyClose(-1250.25,12.5,date,today,listOf(row),true,"again")}
    assertThrows(IllegalArgumentException::class.java){planNativeAmountOnlyClose(10.0,0.0,date,today,emptyList(),false,"new")}
    assertThrows(IllegalArgumentException::class.java){planNativeAmountOnlyClose(10.0,-0.001,date,today,emptyList(),true,"new")}
    assertThrows(IllegalArgumentException::class.java){planNativeAmountOnlyClose(10.0,0.0,today.plusDays(1),today,emptyList(),true,"new")}
    assertThrows(IllegalArgumentException::class.java){planNativeAmountOnlyClose(Double.NaN,0.0,date,today,emptyList(),true,"new")}
    assertThrows(IllegalArgumentException::class.java){planNativeAmountOnlyClose(20.0,0.0,date,today,listOf(row),true,"actual")}
    assertEquals(2000L,planNativeAmountOnlyClose(20.0,0.0,date,today,listOf(row),true,"different").gross)
 }

 @Test fun nativeBidAskCloseEstimateRequiresFreshUncrossedDepthAndAggregateQuantity(){
   val now=Instant.parse("2026-12-06T10:00:00Z").toEpochMilli()
   fun row(id:String,side:String)=FoPositionEntity(id,JSONObject().put("id",id).put("side",side).put("type","CE")
      .put("expiry","2026-12-29").put("strike",4400).put("entry",30).put("lots",1).put("lotSize",150)
      .put("instrumentKey","NSE_FO|123").toString())
   val a=row("a","BUY");val b=row("b","BUY");val c=row("c","SELL")
   val identity=requireNotNull(nativeMarkIdentity(JSONObject(a.payload)))
   val quote=ContractMark(40.0,null,now-1000,identity,now-2000,38.0,42.0,300,150)
   val book=listOf(a,b,c);fun marks(q:ContractMark)=book.associate{it.id to q}
   assertEquals(1500.0,totalMtm(book,marks(quote),now)!!,0.001)
   assertEquals(600.0,nativeSidedCloseEstimate(book,marks(quote),now)!!,0.001)
   assertNull(nativeSidedCloseEstimate(book,marks(quote.copy(bidQty=299)),now))
   assertNull(nativeSidedCloseEstimate(book,marks(quote.copy(askQty=149)),now))
   assertNull(nativeSidedCloseEstimate(book,marks(quote.copy(bid=43.0)),now))
   assertNull(nativeSidedCloseEstimate(book,marks(quote.copy(ask=null)),now))
   assertNull(nativeSidedCloseEstimate(book,marks(quote.copy(time=now-30001,lastTradeTime=now-31000)),now))
   assertNotNull(totalMtm(book,marks(quote.copy(bid=null,ask=null)),now))
   assertNull(nativeSidedCloseEstimate(book,marks(quote).minus("c"),now))
 }

 @Test fun linkedPositionCorrectionCannotRewritePartiallyClosedOrRolledEconomics(){
    val today=LocalDate.parse("2026-12-06")
    val fields=listOf("BUY","FUT","2026-12-29","","2","150","4900","","","2026-12-01")
    val initial=planNativePosition(null,"held",fields,today)
    val close=planNativeClose(initial,1,5000.0,15.0,today,today,"partial")
    val before=requireNotNull(close.remaining)
    val ledger=listOf(close.record)
    val remaining=fields.toMutableList().apply{this[4]="1"}
    val stop=remaining.toMutableList().apply{this[7]="4800"}
    requireNativePositionCorrectionSafe(before,planNativePosition(before,"held",stop,today),ledger)
    for((index,value) in listOf(0 to "SELL",2 to "2027-01-26",4 to "2",5 to "300",6 to "4800",9 to "2026-12-02")){
       val changed=remaining.toMutableList().apply{this[index]=value}
       val after=planNativePosition(before,"held",changed,today)
       assertThrows(IllegalArgumentException::class.java){requireNativePositionCorrectionSafe(before,after,ledger)}
    }
    val listed=before.copy(payload=JSONObject(before.payload).put("instrumentKey","NSE_FO|123").toString())
    assertThrows(IllegalArgumentException::class.java){requireNativePositionCorrectionSafe(before,listed,ledger)}
    assertThrows(IllegalArgumentException::class.java){requireNativePositionCorrectionSafe(null,before,ledger)}
    val rolled=before.copy(payload=JSONObject(before.payload).put("rolloverGroup","roll").toString())
    val revised=rolled.copy(payload=JSONObject(rolled.payload).put("entry",4800).toString())
    assertThrows(IllegalArgumentException::class.java){requireNativePositionCorrectionSafe(rolled,revised,emptyList())}
    requireNativePositionCorrectionSafe(before,before.copy(payload=JSONObject(before.payload).put("entry",4800).toString()),emptyList())
    val conflict=before.copy(payload=JSONObject(before.payload).put("opened","2026-11-30").toString())
    val blank=remaining.toMutableList().apply{this[9]=""}
    assertThrows(IllegalArgumentException::class.java){planNativePosition(conflict,"held",blank,today)}
 }
}
