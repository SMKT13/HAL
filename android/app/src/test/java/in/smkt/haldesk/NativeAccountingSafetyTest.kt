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

}
