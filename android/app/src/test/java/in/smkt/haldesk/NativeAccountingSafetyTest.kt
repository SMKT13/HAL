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
     val p=JSONObject().put("expiry",date)
     assertTrue(usableNativeMark(p,ContractMark(5000.0,null,expected-1000),expected-1))
     assertFalse(usableNativeMark(p,ContractMark(5000.0,null,expected-1000),expected+1))
   }
 }
 @Test fun openingDateAliasesAreNeverSilentlyConflicted(){
   val p=JSONObject().put("opened","2026-12-01")
   assertEquals(LocalDate.parse("2026-12-01"),recordedOpeningDate(p))
   p.put("openedDate","2026-12-02");assertNull(recordedOpeningDate(p))
   p.put("openedDate","2026-12-01");assertEquals(LocalDate.parse("2026-12-01"),recordedOpeningDate(p))
 }
}
