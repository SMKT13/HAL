package `in`.smkt.haldesk

import com.google.gson.JsonObject
import com.google.gson.JsonArray
import com.google.gson.stream.JsonReader
import java.io.StringReader
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class NativeListedContractsTest {
    private val key="NSE_FO|123"
    private fun row(type:String="PE"):JsonObject=JsonObject().apply{
        addProperty("instrument_key",key)
        addProperty("underlying_symbol","HAL")
        addProperty("segment","NSE_FO")
        addProperty("instrument_type",type)
        addProperty("expiry",Instant.parse("2026-12-29T00:00:00Z").toEpochMilli())
        addProperty("lot_size",150)
        addProperty("strike_price",4400)
    }
    private fun read(vararg rows:JsonObject)=JsonReader(StringReader(JsonArray().apply{rows.forEach{add(it)}}.toString())).use{
        readNativeListedContracts(it,setOf(key))
    }
    @Test fun exactListedFieldsAreRetained(){
        for(type in listOf("PE","CE","FUT")){
            val identity=read(row(type)).getValue(key)
            assertEquals(NativeMarkIdentity(key,type,"2026-12-29",150,if(type=="FUT")null else 4400.0),identity)
        }
    }
    @Test fun unrelatedOrInvalidMetadataCannotAuthorizeMarks(){
        for((field,value) in listOf("underlying_symbol" to "OTHER","segment" to "NSE_EQ","instrument_type" to "EQ","lot_size" to "150","expiry" to "2026-12-29")){
            assertTrue(field,read(row().apply{addProperty(field,value)}).isEmpty())
        }
        assertTrue(read(row().apply{addProperty("lot_size",150.5)}).isEmpty())
        assertTrue(read(row().apply{addProperty("strike_price",0)}).isEmpty())
        assertTrue(read(row().apply{remove("strike_price")}).isEmpty())
        assertTrue(read(row().apply{addProperty("instrument_key","NSE_FO|456")}).isEmpty())
    }
    @Test fun duplicateRequestedKeysAreAlwaysAmbiguous(){
        assertTrue(read(row(),row()).isEmpty())
        assertTrue(read(row(),row().apply{addProperty("underlying_symbol","OTHER")}).isEmpty())
        assertTrue(read(row().apply{remove("lot_size")},row(),row()).isEmpty())
    }
    @Test fun fullHalCatalogRejectsDuplicateKeysEvenWhenOtherRowIsUnrelated(){
        val a=row();val b=row("FUT").apply{addProperty("instrument_key","NSE_FO|456")}
        val other=row().apply{addProperty("underlying_symbol","OTHER")}
        val raw=JsonArray().apply{add(a);add(b);add(other)}
        val listed=JsonReader(StringReader(raw.toString())).use{readNativeListedContracts(it,null)}
        assertEquals(setOf("NSE_FO|456"),listed.keys)
        assertEquals("FUT",listed.getValue("NSE_FO|456").type)
    }

}
