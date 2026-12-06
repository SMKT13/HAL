package `in`.smkt.haldesk
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class BrokerSyncPlanTest {
    private fun row(id:String,key:String?=null,lots:Int=2,entry:Double=4900.0):FoPositionEntity {
        val j=JSONObject().put("id",id).put("type","FUT").put("side","BUY").put("expiry","2026-12-29").put("lots",lots).put("lotSize",150).put("entry",entry).put("note","preserve")
        if(key!=null)j.put("instrumentKey",key)
        return FoPositionEntity(id,j.toString())
    }
    private val key="NSE_FO|123"
    @Test fun matchingImportOnlyLinksAndPreservesSavedData(){
        val original=row("local")
        val plan=planBrokerSync(listOf(original),listOf(row(key,key)),emptySet())
        assertTrue(plan.conflicts.isEmpty())
        val saved=JSONObject(plan.writes.single().payload)
        assertEquals("local",plan.writes.single().id)
        assertEquals(key,saved.getString("instrumentKey"))
        assertEquals("preserve",saved.getString("note"))
        assertEquals(4900.0,saved.getDouble("entry"),0.0)
        assertFalse(JSONObject(original.payload).has("instrumentKey"))
        validateBrokerApproval(plan,listOf(original),emptySet(),100)
    }
    @Test fun conflictsAndStalePreviewsCannotApply(){
        val original=row("local")
        val incoming=row(key,key)
        for(plan in listOf(planBrokerSync(listOf(original),listOf(row(key,key,lots=1)),emptySet()),
            planBrokerSync(listOf(original),listOf(row(key,key,entry=5000.0)),emptySet()),
            planBrokerSync(listOf(original),listOf(incoming),setOf(key)))){
            assertTrue(plan.conflicts.isNotEmpty())
            assertThrows(IllegalArgumentException::class.java){validateBrokerApproval(plan,listOf(original),plan.closedKeys,100)}
        }
        val plan=planBrokerSync(listOf(original),listOf(incoming),emptySet())
        assertThrows(IllegalArgumentException::class.java){validateBrokerApproval(plan,listOf(original),emptySet(),120001)}
        assertThrows(IllegalArgumentException::class.java){validateBrokerApproval(plan,listOf(row("local",lots=1)),emptySet(),100)}
        assertThrows(IllegalArgumentException::class.java){validateBrokerApproval(plan,listOf(original),setOf(key),100)}
    }
    @Test fun emptyResponseCannotEraseOrApproveExistingPositions(){
        val original=row("local")
        val plan=planBrokerSync(listOf(original),emptyList(),emptySet())
        assertEquals(1,plan.localOnly)
        assertTrue(plan.writes.isEmpty())
        assertThrows(IllegalArgumentException::class.java){validateBrokerApproval(plan,listOf(original),emptySet(),100)}
    }
    @Test fun newPositionRequiresAnExplicitPlanAndDuplicateMatchesBlock(){
        val incoming=row(key,key)
        val plan=planBrokerSync(emptyList(),listOf(incoming),emptySet())
        assertEquals(key,plan.writes.single().id)
        assertTrue(plan.conflicts.isEmpty())
        validateBrokerApproval(plan,emptyList(),emptySet(),100)
        assertTrue(planBrokerSync(listOf(row("a"),row("b")),listOf(incoming),emptySet()).conflicts.isNotEmpty())
        assertThrows(IllegalArgumentException::class.java){planBrokerSync(emptyList(),listOf(incoming,incoming),emptySet())}
    }
    @Test fun duplicateEconomicContractsWithDifferentTokensCannotBothBeInserted(){
        val other="NSE_FO|456"
        assertThrows(IllegalArgumentException::class.java){planBrokerSync(emptyList(),listOf(row(key,key),row(other,other)),emptySet())}
    }
    @Test fun nonzeroBrokerQuantityCannotDisappearThroughIntegerTruncation(){
        fun positions(quantity:Any,token:String=key)=org.json.JSONArray().put(JSONObject().put("exchange","NFO").put("quantity",quantity).put("instrument_token",token))
        assertTrue(nonzeroNfoPositions(positions(0)).isEmpty())
        assertEquals(1,nonzeroNfoPositions(positions(150)).size)
        assertEquals(1,nonzeroNfoPositions(positions(-150)).size)
        for(bad in listOf(0.5,-0.5,"0","150",JSONObject.NULL,1000000001L)){
            assertThrows(Exception::class.java){nonzeroNfoPositions(positions(bad))}
        }
        assertThrows(Exception::class.java){nonzeroNfoPositions(positions(150,"unknown"))}
    }

}
