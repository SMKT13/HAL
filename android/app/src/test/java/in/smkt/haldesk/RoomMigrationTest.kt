package `in`.smkt.haldesk

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE)
class RoomMigrationTest {
    private val first="""{"version":4,"legs":[],"journal":[]}"""
    private val second="""{"version":4,"legs":[{"id":"f","type":"FUT","entry":4900,"lots":2,"lotSize":150,"expiry":"2026-12-29"}],"journal":[{"id":"fee","kind":"fee","date":"2026-10-01","amount":25.25}],"legacy":{"realized":-10000,"costs":50}}"""

    @Test fun syntheticMixedExpiryBookRetainsMarksMarginsChargesAndPriorRevision() {
        val c:Context=RuntimeEnvironment.getApplication()
        c.deleteDatabase("haldesk_book.db")
        val raw=requireNotNull(javaClass.getResource("/mixed-expiry-book.json")).readText()
        val original=BookStore(c).use { store ->
            store.save(first,0)
            store.save(raw,1)
            store.load(false).getJSONObject("book").toString()
        }
        repeat(2) {
            val db=Room.databaseBuilder(c,TradebookDb::class.java,"haldesk_book.db")
                .openHelperFactory(PreservingRoomHelper).addMigrations(atlasMigration).allowMainThreadQueries().build()
            try { runBlocking {
                assertEquals(original, db.book().cached("atlas-original")!!.payload)
                val ledger=db.book().ledger().first()
                assertEquals(-12000L, ledger.sumOf { it.gross })
                assertEquals(1350L, ledger.sumOf { it.fees })
                val open=db.book().positions().first().sumOf { row ->
                    val leg=org.json.JSONObject(row.payload)
                    paise((leg.getDouble("manual")-leg.getDouble("entry"))*leg.getInt("lots")*leg.getInt("lotSize"))
                }
                assertEquals(14000L,open)
                assertEquals(650L,open+ledger.sumOf { it.gross-it.fees })
            } } finally { db.close() }
            BookStore(c).use { store ->
                val visible=store.load(false).getJSONObject("book")
                assertEquals(3000,visible.getJSONObject("funding").getInt("margin"))
                assertEquals(500,visible.getJSONObject("funding").getInt("free"))
                assertEquals(2,visible.getJSONArray("journal").length())
                assertEquals(1,store.load(true).getInt("revision"))
            }
        }
    }

    @Test fun openingCorruptRoomFilePreservesItsOriginalBytes() {
        val c=RuntimeEnvironment.getApplication() as Context
        val name="room-corruption-test"
        val file=c.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        val original="fixture with invalid database header".toByteArray()
        file.writeBytes(original)
        val db=Room.databaseBuilder(c,TradebookDb::class.java,name)
            .openHelperFactory(PreservingRoomHelper).addMigrations(atlasMigration).allowMainThreadQueries().build()
        try {
            assertThrows(Exception::class.java) { db.openHelper.writableDatabase }
            assertArrayEquals(original,file.readBytes())
        } finally { db.close() }
    }

    @Test fun migratesOnceAndKeepsOriginalRecoveryCacheAndStaleWriterIsBlocked(){
        val c:Context=RuntimeEnvironment.getApplication()
        c.deleteDatabase("haldesk_book.db")
        BookStore(c).use { old ->
            old.save(first,0)
            old.save(second,1)
            old.cachePut("health","""{"test":true}""")
            val saved=old.load(false).getJSONObject("book").toString()
            val recovery=old.load(true).getJSONObject("book").toString()
            repeat(2) {
                val db=Room.databaseBuilder(c,TradebookDb::class.java,"haldesk_book.db")
                    .openHelperFactory(PreservingRoomHelper).addMigrations(atlasMigration).allowMainThreadQueries().build()
                try { runBlocking {
                    assertEquals("f",db.book().positions().first().single().id)
                    val ledger=db.book().ledger().first()
                    assertEquals(2,ledger.size)
                    assertEquals(-1007525L,ledger.sumOf { it.gross-it.fees })
                    assertEquals(saved,db.book().cached("atlas-original")!!.payload)
                }} finally { db.close() }
            }
            assertThrows(Exception::class.java){old.save(first,2)}
            BookStore(c).use { upgraded ->
                assertEquals(2,upgraded.load(false).getInt("revision"))
                assertEquals(recovery,upgraded.load(true).getJSONObject("book").toString())
                assertTrue(upgraded.cacheGet("health").getJSONObject("data").getBoolean("test"))
            }
        }
    }
    @Test fun nativePartialClosePreservesRemainingEntryAndExactChargesAcrossLegacyView(){
        val c:Context=RuntimeEnvironment.getApplication()
        c.deleteDatabase("haldesk_book.db")
        BookStore(c).use { it.save(second,0) }
        val db=Room.databaseBuilder(c,TradebookDb::class.java,"haldesk_book.db")
            .openHelperFactory(PreservingRoomHelper).addMigrations(atlasMigration).allowMainThreadQueries().build()
        try { runBlocking {
            val dao=db.book()
            val p=dao.positions().first().single()
            val date=java.time.LocalDate.parse("2026-12-04")
            val plan=planNativeClose(p,1,5000.0,25.25,date,date,"native-partial")
            db.withTransaction { applyNativeClose(dao,plan) }
            val remaining=dao.positions().first().single()
            assertEquals("f",remaining.id)
            assertEquals(1,org.json.JSONObject(remaining.payload).getInt("lots"))
            assertEquals(4900.0,org.json.JSONObject(remaining.payload).getDouble("entry"),0.0)
            assertEquals(1500000L,plan.record.gross)
            assertEquals(2525L,plan.record.fees)
            assertEquals(null,plan.fullyClosedKey)
            try{db.withTransaction{applyNativeClose(dao,plan)};fail("stale reviewed close accepted")}catch(_:IllegalStateException){}
            assertEquals(1,dao.ledger().first().count{it.id=="native-partial"})
        }} finally { db.close() }
        BookStore(c).use { store->
            val visible=store.load(false).getJSONObject("book")
            assertEquals(1,visible.getJSONArray("legs").getJSONObject(0).getInt("lots"))
            val journal=visible.getJSONArray("journal")
            assertEquals(2,journal.length())
            assertEquals(1,journal.getJSONObject(1).getJSONObject("leg").getInt("lots"))
        }
    }

    @Test fun linkedRolloverIsAtomicAndOpeningChargesSurviveLegacyProjection(){
        val c:Context=RuntimeEnvironment.getApplication()
        c.deleteDatabase("haldesk_book.db")
        BookStore(c).use { it.save(second,0) }
        val db=Room.databaseBuilder(c,TradebookDb::class.java,"haldesk_book.db")
            .openHelperFactory(PreservingRoomHelper).addMigrations(atlasMigration).allowMainThreadQueries().build()
        try { runBlocking {
            val dao=db.book();val before=dao.positions().first()
            val day=java.time.LocalDate.parse("2026-12-04")
            val expiry=java.time.LocalDate.parse("2027-01-26")
            val key="NSE_FO|777"
            val target=NativeMarkIdentity(key,"FUT",expiry.toString(),150,null)
            val plan=planNativeRollover(before,listOf(NativeRollRequest("f",1,key,expiry,null,4800.0,4820.0,25.0,30.0)),
                mapOf(key to target),day,day,"roll-atomic")
            db.withTransaction{applyNativeRollover(dao,plan)}
            assertEquals(2,dao.positions().first().size)
            assertEquals(-1500000L,plan.gross);assertEquals(5500L,plan.charges)
            try{db.withTransaction{applyNativeRollover(dao,plan)};fail("duplicate accepted")}catch(_:IllegalStateException){}
            assertEquals(2,dao.ledger().first().count{it.id.contains("roll-atomic")})
        }} finally {db.close()}
        BookStore(c).use{store->
            val visible=store.load(false).getJSONObject("book")
            val legs=visible.getJSONArray("legs");val journal=visible.getJSONArray("journal")
            assertEquals(2,legs.length());assertEquals(3,journal.length())
            assertTrue((0 until legs.length()).any{legs.getJSONObject(it).optString("rolloverGroup")=="roll-atomic"})
            assertTrue((0 until journal.length()).any{journal.getJSONObject(it).optString("id")=="roll-atomic-0-fee"})
        }
    }

    @Test fun nativeCloseCannotBeOmittedOrReplacedByDifferentExecutionWithEqualTotals(){
        val c:Context=RuntimeEnvironment.getApplication()
        c.deleteDatabase("haldesk_book.db")
        BookStore(c).use{it.save(second,0)}
        val db=Room.databaseBuilder(c,TradebookDb::class.java,"haldesk_book.db")
            .openHelperFactory(PreservingRoomHelper).addMigrations(atlasMigration).allowMainThreadQueries().build()
        val day=java.time.LocalDate.parse("2026-12-04")
        try{runBlocking{
            val dao=db.book();val p=dao.positions().first().single()
            val close=planNativeClose(p,1,5000.0,25.25,day,day,"native-immutable")
            db.withTransaction{applyNativeClose(dao,close)}
        }}finally{db.close()}
        BookStore(c).use{store->
            val snapshot=store.load(false)
            val revision=snapshot.getLong("revision")
            val visible=snapshot.getJSONObject("book").toString()
            val missing=org.json.JSONObject(visible)
            missing.getJSONArray("journal").remove(1)
            assertThrows(Exception::class.java){store.save(missing.toString(),revision)}
            assertEquals(visible,store.load(false).getJSONObject("book").toString())
            val altered=org.json.JSONObject(visible)
            val close=altered.getJSONArray("journal").getJSONObject(1)
            close.getJSONObject("leg").put("entry",4950.0)
            close.put("exit",5050.0) // identical gross and fees, different executed prices
            assertThrows(Exception::class.java){store.save(altered.toString(),revision)}
            assertEquals(visible,store.load(false).getJSONObject("book").toString())
            // A normal WebView serialization may add optional null fields and
            // derived gross, but the actual transaction identity remains exact.
            val normalized=org.json.JSONObject(visible)
            val row=normalized.getJSONArray("journal").getJSONObject(1)
            row.put("gross",15000.0).put("note","")
            row.getJSONObject("leg").put("manual",org.json.JSONObject.NULL).put("strike",org.json.JSONObject.NULL)
            assertEquals(revision+1,store.save(normalized.toString(),revision).getLong("revision"))
            assertEquals(2,store.load(false).getJSONObject("book").getJSONArray("journal").length())
        }
    }

    @Test fun corruptNativeExecutionAmountsCannotBecomeAVisibleJournal(){
        val c:Context=RuntimeEnvironment.getApplication()
        c.deleteDatabase("haldesk_book.db")
        BookStore(c).use{it.save(second,0)}
        val db=Room.databaseBuilder(c,TradebookDb::class.java,"haldesk_book.db")
            .openHelperFactory(PreservingRoomHelper).addMigrations(atlasMigration).allowMainThreadQueries().build()
        val day=java.time.LocalDate.parse("2026-12-04")
        try{runBlocking{
            val dao=db.book();val close=planNativeClose(dao.positions().first().single(),1,5000.0,25.25,day,day,"native-invalid")
            db.withTransaction{applyNativeClose(dao,close)}
            db.openHelper.writableDatabase.execSQL("UPDATE TradeLedgerEntity SET gross=gross+1 WHERE id='native-invalid'")
        }}finally{db.close()}
        BookStore(c).use{store->assertThrows(Exception::class.java){store.load(false)}}
    }

}
