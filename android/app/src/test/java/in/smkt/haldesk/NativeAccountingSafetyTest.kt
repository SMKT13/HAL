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
}
