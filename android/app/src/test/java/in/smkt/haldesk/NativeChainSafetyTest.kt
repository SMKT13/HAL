package `in`.smkt.haldesk

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class NativeChainSafetyTest {
    private val expiry="2026-12-29"
    private val now=java.time.Instant.parse("2026-12-10T06:00:00Z").toEpochMilli()
    private val id=NativeMarkIdentity("NSE_FO|123","PE",expiry,150,4400.0)
    private val position=JSONObject().put("type","PE").put("expiry",expiry).put("strike",4400).put("instrumentKey",id.key).put("lotSize",150).put("lots",2)
    private val row=Strike(4400.0,100,20.0,30.0,200,25.0,putIdentity=id,putIvAt=now-1000)
    private val chain=Chain(expiry,listOf(row),now)
    @Test fun exactRecentIvIsRequired(){
        assertEquals(25.0,nativeChainIv(chain,position,now)!!,0.0)
        for(bad in listOf(chain.copy(retrievedAt=now-120001),chain.copy(rows=listOf(row,row)),chain.copy(rows=listOf(row.copy(putIdentity=id.copy(lotSize=300)))),chain.copy(rows=listOf(row.copy(putIvAt=0))),chain.copy(rows=listOf(row.copy(putIvAt=now+1))),chain.copy(rows=listOf(row.copy(iv=501.0))))){
            assertNull(nativeChainIv(bad,position,now))
        }
        assertNull(nativeChainIv(chain,position,nativeExpiryTime(expiry)!!+1))
    }
    @Test fun invalidOiAndDuplicateStrikesCannotProduceAggregates(){
        assertEquals(2.0,chain.pcr!!,0.0)
        assertNull(chain.copy(rows=listOf(row,row)).pcr)
        assertNull(chain.copy(rows=listOf(row.copy(putOi=-1))).pain())
        assertNull(nativeChainOi(JSONObject().put("oi",0.5),"oi"))
        assertNull(nativeChainOi(JSONObject().put("oi","1"),"oi"))
        assertEquals(0L,nativeChainOi(JSONObject().put("oi",0),"oi")!!)
    }
}
