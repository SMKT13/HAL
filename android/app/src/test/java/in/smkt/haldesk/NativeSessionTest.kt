package `in`.smkt.haldesk

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk=[28])
class NativeSessionTest {
    private val day=LocalDate.parse("2026-12-04")
    private val now=Instant.parse("2026-12-04T06:00:00Z").toEpochMilli()
    private val prior=day.minusDays(1)
    private fun leg(id:String,type:String,side:String,entry:Double,opened:LocalDate,lots:Int):FoPositionEntity {
        val p=JSONObject().put("id",id).put("type",type).put("side",side).put("entry",entry)
            .put("expiry","2026-12-29").put("openedDate",opened.toString()).put("lots",lots).put("lotSize",150)
            .put("instrumentKey",if(id=="f")"NSE_FO|123" else "NSE_FO|456")
        if(type!="FUT")p.put("strike",4400)
        return FoPositionEntity(id,p.toString())
    }
    private fun mark(p:FoPositionEntity,price:Double)=ContractMark(price,null,now-1000,nativeMarkIdentity(JSONObject(p.payload)),now-2000)
    @Test fun overnightPartialExitAndIntradayPutExcludeFundingAndLifetimeLoss(){
        val f=leg("f","FUT","BUY",4927.35,prior,2)
        val close=planNativeClose(f,1,4800.0,25.0,day,day,"close-1")
        val p=leg("p","PE","BUY",29.45,day,2)
        val positions=listOf(close.remaining!!,p)
        val ledger=listOf(TradeLedgerEntity("opening","{}",-4390000,0),close.record,
            TradeLedgerEntity("journal/cash",JSONObject().put("kind","funding").put("date",day.toString()).put("amount",10000).toString(),0,0))
        val inv=nativeSessionInventory(positions,ledger,day)
        val review=prepareNativeSession(inv,prior,50.0,listOf(NativeSessionInput("f",2,4750.0),NativeSessionInput("p",0,null)),true)
        val marks=mapOf("f" to mark(positions[0],4820.0),"p" to mark(p,35.0))
        val result=nativeSessionPnl(positions,ledger,marks,review,now)
        // 150*(4820-4750)+150*(4800-4750)+300*(35-29.45)-50
        assertEquals(1961500L,result.net)
        assertNull(nativeSessionPnl(positions,ledger,emptyMap(),review,now).net)
        assertNull(nativeSessionPnl(positions,ledger,marks,review,now+86400000).net)
        assertNull(nativeSessionPnl(positions,ledger.dropLast(1),marks,review,now).net)
        assertThrows(IllegalArgumentException::class.java){prepareNativeSession(inv,prior,24.0,review.rows,true)}
        assertThrows(IllegalArgumentException::class.java){prepareNativeSession(inv,prior,50.0,review.rows,false)}
    }
    @Test fun fullyClosedShortOptionSessionNeedsNoOpenMark(){
        val p=leg("p","PE","SELL",30.0,prior,1)
        val close=planNativeClose(p,1,10.0,20.0,day,day,"close-2")
        val ledger=listOf(close.record)
        val inv=nativeSessionInventory(emptyList(),ledger,day)
        val review=prepareNativeSession(inv,prior,20.0,listOf(NativeSessionInput("p",1,25.0)),true)
        assertEquals(223000L,nativeSessionPnl(emptyList(),ledger,emptyMap(),review,now).net)
    }
    @Test fun amountOnlyOrReconciledCurrentCloseRequiresReview(){
        val p=leg("p","PE","BUY",30.0,day,1)
        val close=planNativeClose(p,1,10.0,20.0,day,day,"close-3")
        assertThrows(IllegalArgumentException::class.java){nativeSessionInventory(emptyList(),listOf(close.record.copy(gross=0)),day)}
        val unknown=TradeLedgerEntity("unknown",JSONObject().put("kind","close").put("date",day.toString()).toString(),100,0)
        assertThrows(IllegalStateException::class.java){nativeSessionInventory(emptyList(),listOf(unknown),day)}
    }
    @Test fun persistedReviewBindsExactRowsDateAndChargesWithoutSavingQuotes(){
        val f=leg("f","FUT","BUY",4927.35,prior,2)
        val close=planNativeClose(f,1,4800.0,25.0,day,day,"close-stored")
        val positions=listOf(close.remaining!!)
        val ledger=listOf(close.record)
        val inv=nativeSessionInventory(positions,ledger,day)
        val review=prepareNativeSession(inv,prior,25.25,listOf(NativeSessionInput("f",2,4750.0)),true)
        val raw=NativeSessionStore.encode(review)
        assertFalse(raw.contains("4927.35"))
        assertEquals(review,NativeSessionStore.decode(raw,positions,ledger,now))
        val loaded=NativeSessionStore.decode(raw,positions,ledger,now)
        assertEquals(1797475L,nativeSessionPnl(positions,ledger,mapOf("f" to mark(positions[0],4820.0)),loaded,now).net)
        assertNull(nativeSessionPnl(positions,ledger,emptyMap(),loaded,now).net)
        assertNull(NativeSessionStore.decode(raw,positions,ledger,now+86400000))
        assertNull(NativeSessionStore.decode(raw,positions,ledger.map{it.copy(fees=it.fees+1)},now))
        val changed=positions.map{it.copy(payload=JSONObject(it.payload).put("entry",4928.0).toString())}
        assertNull(NativeSessionStore.decode(raw,changed,ledger,now))
        assertNull(NativeSessionStore.decode(JSONObject(raw).put("chargePaise","2525").toString(),positions,ledger,now))
        assertNull(NativeSessionStore.decode(JSONObject(raw).put("chargePaise",2499).toString(),positions,ledger,now))
        assertNull(NativeSessionStore.decode(JSONObject(raw).put("fingerprint","forged").toString(),positions,ledger,now))
    }

    @Test fun dailyCapUsesExactSessionNetAndNotifiesOnlyOncePerDate(){
        val hit=NativeSessionPnl(-97500,2500,-100000,"Reconciled")
        val near=NativeSessionPnl(-97499,2500,-99999,"Reconciled")
        val unknown=NativeSessionPnl(null,null,null,"Missing marks")
        assertEquals(true,nativeDailyCapBreached(hit,1000.0))
        assertEquals(false,nativeDailyCapBreached(near,1000.0))
        assertNull(nativeDailyCapBreached(unknown,1000.0))
        assertNull(nativeDailyCapBreached(hit,0.0))
        assertNull(nativeDailyCapBreached(hit,Double.NaN))
        assertTrue(shouldNotifyNativeDailyCap(hit,1000.0,day,null))
        assertTrue(shouldNotifyNativeDailyCap(hit,1000.0,day,prior.toString()))
        assertFalse(shouldNotifyNativeDailyCap(hit,1000.0,day,day.toString()))
        assertFalse(shouldNotifyNativeDailyCap(hit,1000.0,day,day.plusDays(1).toString()))
        assertFalse(shouldNotifyNativeDailyCap(hit,1000.0,day,"invalid"))
        assertFalse(shouldNotifyNativeDailyCap(near,1000.0,day,null))
        assertFalse(shouldNotifyNativeDailyCap(unknown,1000.0,day,null))
    }

}
