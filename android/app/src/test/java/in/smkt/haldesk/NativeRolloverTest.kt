package `in`.smkt.haldesk

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk=[28])
class NativeRolloverTest {
    private val day=LocalDate.parse("2026-12-04")
    private val expiry=LocalDate.parse("2027-01-26")
    private fun row(id:String,type:String,entry:Double,lots:Int,key:String)=FoPositionEntity(id,
        JSONObject().put("id",id).put("type",type).put("side","BUY").put("entry",entry)
            .put("expiry","2026-12-29").put("lots",lots).put("lotSize",150).put("instrumentKey",key)
            .put("manual",100).apply{if(type=="PE")put("strike",4400)}.toString())
    private val f=row("f","FUT",4927.35,2,"NSE_FO|101")
    private val p=row("p","PE",29.45,2,"NSE_FO|102")
    private val listed=mapOf("NSE_FO|201" to NativeMarkIdentity("NSE_FO|201","FUT",expiry.toString(),150,null),
        "NSE_FO|202" to NativeMarkIdentity("NSE_FO|202","PE",expiry.toString(),150,4500.0))
    private val future=NativeRollRequest("f",2,"NSE_FO|201",expiry,null,4800.0,4820.0,30.0,40.0)
    private val put=NativeRollRequest("p",2,"NSE_FO|202",expiry,4500.0,10.0,35.0,20.0,25.0)
    @Test fun combinedRolloverKeepsLossAndActualChargesSeparate(){
        val plan=planNativeRollover(listOf(f,p),listOf(future,put),listed,day,day,"roll-test")
        assertEquals(-4404000L,plan.gross)
        assertEquals(11500L,plan.charges)
        assertEquals(2,plan.after.size)
        assertEquals(0L,rollCoverage(plan.after,day).uncovered)
        assertTrue(plan.after.all{JSONObject(it.payload).isNull("manual")})
        assertTrue(plan.after.all{JSONObject(it.payload).getString("rolloverGroup")=="roll-test"})
        assertTrue(plan.rows.all{JSONObject(it.openingFee.payload).getString("note").contains("roll-test")})
    }
    @Test fun partialFuturesOnlyPreservesUnselectedPutAndOriginalEntry(){
        val plan=planNativeRollover(listOf(f,p),listOf(future.copy(lots=1)),listed,day,day,"roll-test")
        assertTrue(plan.after.contains(p))
        val remaining=JSONObject(plan.after.single{it.id=="f"}.payload)
        assertEquals(1,remaining.getInt("lots"));assertEquals(4927.35,remaining.getDouble("entry"),0.0)
        assertTrue(rollCoverage(plan.after,day).notes.any{it.contains("expire before")})
    }
    @Test fun mismatchedOrDuplicateTargetsReject(){
        assertThrows(IllegalArgumentException::class.java){planNativeRollover(listOf(f,p),listOf(future,future),listed,day,day)}
        assertThrows(IllegalArgumentException::class.java){planNativeRollover(listOf(f,p),listOf(put.copy(strike=4400.0)),listed,day,day)}
        assertThrows(IllegalArgumentException::class.java){planNativeRollover(listOf(f,p),listOf(future),listed.mapValues{it.value.copy(lotSize=100)},day,day)}
    }
    @Test fun pickerOnlyOffersLaterMatchingContractTypeAndLotSize(){
        val all=listed.values+listOf(
            NativeMarkIdentity("NSE_FO|333","FUT","2026-12-29",150,null),
            NativeMarkIdentity("NSE_FO|444","FUT","2027-01-26",100,null),
            NativeMarkIdentity("NSE_FO|555","CE","2027-01-26",150,4500.0),
            NativeMarkIdentity("NSE_FO|666","PE","2027-02-23",150,4400.0))
        assertEquals(listOf("NSE_FO|201"),eligibleNativeRolloverTargets(f,all,day).map{it.key})
        assertEquals(listOf("NSE_FO|202","NSE_FO|666"),eligibleNativeRolloverTargets(p,all,day).map{it.key})
        assertTrue(eligibleNativeRolloverTargets(f,all,expiry).isEmpty())
    }

}
