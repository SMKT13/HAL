package `in`.smkt.haldesk

import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import android.database.Cursor

/**
 * Library-5.1.24-style compatibility between legacy long FUT/PE book and
 * Room v2 sidecar. The native-only short/call rows and ledger IDs survive saves.
 * Invoked only for already-migrated v2 databases, never creates Room v2 on v1.
 */
object AtlasCompat {
    private fun requireColumns(db:SQLiteDatabase,table:String,columns:Map<String,String>) {
        val actual=mutableMapOf<String,String>()
        db.rawQuery("PRAGMA table_info(${table})",null).use { cursor ->
            while(cursor.moveToNext()) {
                val name=cursor.getString(1)
                val expectedPrimaryKey=if(name=="id") 1 else 0
                require(cursor.getInt(3)==1 && cursor.isNull(4) && cursor.getInt(5)==expectedPrimaryKey) {
                    "room_v2_schema_layout_mismatch"
                }
                actual[name]=cursor.getString(2).uppercase(java.util.Locale.ROOT)
            }
        }
        require(actual==columns) { "room_v2_schema_layout_mismatch" }
    }

    @JvmStatic fun validateSchema(db: SQLiteDatabase) {
        for (name in arrayOf("FoPositionEntity","TradeLedgerEntity","PriceAlertEntity","CachedSnapshotEntity")) {
            require(db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", arrayOf(name))
                .use { it.moveToFirst() }) { "room_v2_missing_tables" }
        }
        // A populated Room master hash alone is insufficient: reject altered
        // column layouts before opening legacy editor writes.
        requireColumns(db,"FoPositionEntity",linkedMapOf("id" to "TEXT","payload" to "TEXT"))
        requireColumns(db,"TradeLedgerEntity",linkedMapOf("id" to "TEXT","payload" to "TEXT","gross" to "INTEGER","fees" to "INTEGER"))
        requireColumns(db,"PriceAlertEntity",linkedMapOf("id" to "TEXT","kind" to "TEXT","threshold" to "REAL","enabled" to "INTEGER"))
        requireColumns(db,"CachedSnapshotEntity",linkedMapOf("id" to "TEXT","payload" to "TEXT","at" to "INTEGER"))
        require(db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='room_master_table'",null).use { it.moveToFirst() }) {
            "room_v2_identity_missing"
        }
        // Room v2 is only safe to bridge if its schema identity is present.
        val identity=db.rawQuery("SELECT identity_hash FROM room_master_table WHERE id=42",null).use {
            if(it.moveToFirst())it.getString(0) else null
        }
        require(!identity.isNullOrBlank()){"room_v2_identity_missing"}
        require(identity=="f53029bc4c6016b14152a2c56810b12d") { "room_v2_identity_mismatch" }
    }

    @JvmStatic fun track(db: SQLiteDatabase) {
        validateSchema(db)
        db.execSQL("CREATE TABLE IF NOT EXISTS atlas_serial(id INTEGER PRIMARY KEY, generation INTEGER NOT NULL)")
        db.execSQL("INSERT OR IGNORE INTO atlas_serial VALUES(1,0)")
        for (table in listOf("FoPositionEntity","TradeLedgerEntity")) {
            for (event in listOf("INSERT","UPDATE","DELETE")) {
                db.execSQL("CREATE TRIGGER IF NOT EXISTS atlas_${table}_${event} AFTER $event ON $table BEGIN UPDATE atlas_serial SET generation=generation+1 WHERE id=1; END")
            }
        }
    }
    @JvmStatic fun serial(db: SQLiteDatabase): Long =
        db.rawQuery("SELECT generation FROM atlas_serial WHERE id=1",null).use {
            check(it.moveToFirst()) { "room_v2_serial_missing" }
            it.getLong(0)
        }

    private fun supported(p:JSONObject): Boolean =
        p.optString("type") in listOf("FUT","PE") && p.optString("side","BUY") == "BUY"
    private fun nativeClose(id:String,p:JSONObject):Boolean =
        id!="opening" && !id.startsWith("journal/") && !id.startsWith("history/") &&
        p.optString("kind")=="close" && p.optJSONObject("leg")?.let(::supported)==true

    private fun JSONObject.rows(key:String):List<JSONObject> {
        val a=optJSONArray(key) ?: return emptyList()
        return List(a.length()){a.getJSONObject(it)}
    }
    internal data class Ledger(val id:String,val payload:String,val gross:Long,val fees:Long)
    private fun paise(value:Double):Long {
        require(value.isFinite() && kotlin.math.abs(value)<=1e13) { "invalid_ledger_amount" }
        return Math.round(value*100.0)
    }
    internal fun project(book:JSONObject):List<Ledger> {
        val h=book.optJSONObject("history") ?: JSONObject()
        val legacy=book.optJSONObject("legacy") ?: JSONObject()
        val charges=h.optJSONObject("charges")
        val excluded=h.optJSONArray("excludedJournalIds")
        val skip=(0 until (excluded?.length()?:0)).map { excluded!!.getString(it) }.toSet()
        val rows=mutableListOf<Ledger>()
        fun record(id:String,p:JSONObject,g:Double,f:Double) {
            rows.add(Ledger(id,p.toString(),paise(g),paise(f)))
        }
        val opening=if(h.optBoolean("excludeLegacyRealized"))0.0 else legacy.optDouble("realized",0.0)
        val baseFees=charges?.getDouble("amount")?:legacy.optDouble("costs",0.0)
        if(opening!=0.0||baseFees!=0.0)record("opening",legacy,opening,baseFees)
        for(r in h.rows("records"))record("history/"+r.getString("id"),r,r.getDouble("gross"),0.0)
        for(j in book.rows("journal")) {
            val id=j.getString("id")
            val kind=j.getString("kind")
            val fee=when(kind) {"close"->j.getDouble("fees");"fee"->j.getDouble("amount");else->0.0}
            val gross=if(kind=="close" && id !in skip) {
                val leg=j.getJSONObject("leg")
                (j.getDouble("exit")-leg.getDouble("entry"))*leg.getInt("lots")*leg.getInt("lotSize")
            }else 0.0
            val later=charges==null || j.getString("date")>charges.getString("asOf")
            record("journal/"+id,j,gross,if(later)fee else 0.0)
        }
        return rows
    }

    private fun sameValue(a:Any?, b:Any?):Boolean = when {
        a is JSONObject && b is JSONObject -> a.length()==b.length() &&
            a.keys().asSequence().all { b.has(it) && sameValue(a.get(it),b.get(it)) }
        a is JSONArray && b is JSONArray -> a.length()==b.length() &&
            (0 until a.length()).all { sameValue(a.get(it),b.get(it)) }
        a is Number && b is Number -> a.toString().toBigDecimal().compareTo(b.toString().toBigDecimal())==0
        else -> a==b
    }

    /**
     * Native close IDs are immutable executions, even if a different close
     * happens to produce the same paise totals. The WebView adds normalized
     * optional fields and derived gross; compare execution economics and note,
     * not raw JSON spelling. Unsupported types remain native-only.
     */
    private fun closeIdentity(id:String,p:JSONObject):JSONObject {
        require(p.optString("kind")=="close"&&p.optString("id",id)==id){"room_v2_native_close_identity_mismatch"}
        val l=p.getJSONObject("leg")
        val expiry=java.time.LocalDate.parse(l.getString("expiry"))
        val date=java.time.LocalDate.parse(p.getString("date"))
        val opened=recordedOpeningDate(l)
        val hasOpening=listOf("opened","openedDate").any{!l.isNull(it)&&l.optString(it).isNotBlank()}
        require(!hasOpening||opened!=null){"room_v2_native_close_opening_mismatch"}
        require(date<=expiry&&(opened==null||opened<=date)){"room_v2_native_close_date_mismatch"}
        val type=l.getString("type");val side=l.optString("side","BUY")
        require(type in listOf("FUT","PE","CE")&&side in listOf("BUY","SELL"))
        fun numeric(obj:JSONObject,key:String,min:Double,max:Double):Double {
            val n=(obj.opt(key) as? Number)?.toDouble()?:error("room_v2_native_close_invalid_number")
            require(n.isFinite()&&n in min..max)
            return n
        }
        val lots=numeric(l,"lots",1.0,10000.0);val size=numeric(l,"lotSize",1.0,100000.0)
        require(lots==Math.rint(lots)&&size==Math.rint(size))
        val min=if(type=="FUT")Double.MIN_VALUE else 0.0
        val entry=numeric(l,"entry",min,1e7);val exit=numeric(p,"exit",min,1e7)
        val fees=numeric(p,"fees",0.0,1e10)
        val key=l.optString("instrumentKey","").takeUnless{it.isBlank()||it=="null"}
        return JSONObject().put("id",id).put("legId",l.optString("id").ifBlank{id})
            .put("type",type).put("side",side).put("expiry",expiry.toString()).put("date",date.toString())
            .put("opened",opened?.toString()?:JSONObject.NULL).put("key",key?:JSONObject.NULL)
            .put("strike",if(type=="FUT")JSONObject.NULL else numeric(l,"strike",Double.MIN_VALUE,1e7))
            .put("lots",lots.toInt()).put("lotSize",size.toInt()).put("entry",entry).put("exit",exit)
            .put("feePaise",paise(fees)).put("note",p.optString("note",""))
    }
    private fun checkNativeExecution(row:Ledger):JSONObject {
        val p=JSONObject(row.payload)
        val identity=closeIdentity(row.id,p)
        val signed=if(identity.getString("side")=="SELL")-1 else 1
        val gross=paise((identity.getDouble("exit")-identity.getDouble("entry"))*
            identity.getInt("lots")*identity.getInt("lotSize")*signed)
        check(gross==row.gross&&identity.getLong("feePaise")==row.fees){"room_v2_native_close_amount_mismatch"}
        return identity
    }
    private fun checkNativeAlias(native:Ledger,mirror:Ledger) {
        check(native.id==mirror.id.removePrefix("journal/")&&native.gross==mirror.gross&&native.fees==mirror.fees&&
            sameValue(checkNativeExecution(native),closeIdentity(native.id,JSONObject(mirror.payload)))){"room_v2_native_ledger_conflict"}
    }


    /** Validate explicit native execution evidence independently of the legacy
     * long-only projection. Amount-only/opaque historical rows remain raw
     * records; this does not attest broker completeness or authorize rewriting. */
    @JvmStatic fun checkNativeExecutionEvidence(db:SQLiteDatabase,original:JSONObject?) {
        val originalRows=original?.let(::project).orEmpty().map{it.id}.toSet()
        val coverage=original?.optJSONObject("history")?.optJSONObject("charges")?.getString("asOf")
        val seen=mutableSetOf<String>()
        val aliases=mutableSetOf<String>()
        db.rawQuery("SELECT id,payload,gross,fees FROM TradeLedgerEntity",null).use { cursor ->
            while(cursor.moveToNext()){
                val row=Ledger(cursor.getString(0),cursor.getString(1),cursor.getLong(2),cursor.getLong(3))
                check(seen.add(row.id)){"room_v2_duplicate_ledger_id"}
                val p=JSONObject(row.payload)
                val mirror=row.id.startsWith("journal/")
                if(mirror)aliases.add(row.id.removePrefix("journal/"))
                if(row.id in originalRows || row.id=="opening" || row.id.startsWith("history/"))continue
                // An alias of an original close has already been checked
                // against that original execution by checkOriginalLedger.
                if(!mirror && "journal/"+row.id in originalRows)continue
                if(p.optString("kind")=="close" && p.has("leg")){
                    val id=if(mirror)row.id.removePrefix("journal/") else row.id
                    checkNativeExecution(row.copy(id=id))
                    check(coverage==null||p.getString("date")>coverage){"room_v2_native_close_charge_overlap"}
                }else if(mirror && p.optString("kind")=="fee"){
                    check(p.getString("id")==row.id.removePrefix("journal/")){"room_v2_native_fee_identity_mismatch"}
                    java.time.LocalDate.parse(p.getString("date"))
                    val amount=(p.opt("amount") as? Number)?.toDouble()?:error("room_v2_native_fee_invalid_number")
                    check(amount.isFinite()&&amount in 0.0..1e10&&row.gross==0L&&row.fees==paise(amount)){"room_v2_native_fee_amount_mismatch"}
                    check(coverage==null||p.getString("date")>coverage){"room_v2_native_fee_charge_overlap"}
                }
            }
        }
        check(aliases.none{it in seen}){"room_v2_duplicate_native_journal_identity"}
    }

    @JvmStatic fun checkOriginalLedger(db:SQLiteDatabase, original:JSONObject?) {
        if(original!=null) {
            val mirrors=mutableMapOf<String,Ledger>()
            db.rawQuery("SELECT id,payload,gross,fees FROM TradeLedgerEntity",null).use { cursor ->
                while(cursor.moveToNext()){
                    check(cursor.getType(2)==Cursor.FIELD_TYPE_INTEGER && cursor.getType(3)==Cursor.FIELD_TYPE_INTEGER) {
                        "room_v2_invalid_ledger"
                    }
                    val row=Ledger(cursor.getString(0),cursor.getString(1),cursor.getLong(2),cursor.getLong(3))
                    mirrors[row.id]=row
                }
            }
            for(row in project(original)) {
                val direct=mirrors[row.id]
                val alias=if(row.id.startsWith("journal/"))mirrors[row.id.removePrefix("journal/")] else null
                check(direct==null||alias==null){"room_v2_duplicate_native_journal_identity"}
                val matching=direct?:alias
                if(matching==null) {
                    when {
                        row.id.startsWith("history/")->throw IllegalStateException("room_v2_history_mismatch")
                        row.id=="opening"->throw IllegalStateException("room_v2_opening_mismatch")
                        row.id.startsWith("journal/")->throw IllegalStateException("room_v2_journal_mismatch")
                    }
                } else if(matching.gross!=row.gross || matching.fees!=row.fees) {
                    // Conflicting realised amounts or charges must never be
                    // silently overwritten by either ledger implementation.
                    throw IllegalStateException("room_v2_mirror_amount_mismatch")
                } else if(matching.id!=row.id) {
                    checkNativeAlias(matching,row)
                } else if(!sameValue(JSONObject(row.payload),JSONObject(matching.payload))) {
                    throw IllegalStateException("room_v2_mirror_payload_mismatch")
                }
            }
        }
    }

    /**
     * Reconcile the supported subset. A snapshot does not misclassify native-only
     * short positions or calls as long protective exposure.
     */
    @JvmStatic fun visible(db:SQLiteDatabase,original:JSONObject?):JSONObject? {
        val legs=JSONArray()
        val accountedPositions=mutableSetOf<String>()
        var hasNativeOnlyExposure=false
        db.rawQuery("SELECT id,payload FROM FoPositionEntity ORDER BY rowid",null).use { cursor ->
            while(cursor.moveToNext()) {
                val p=JSONObject(cursor.getString(1))
                accountedPositions.add(cursor.getString(0))
                if(supported(p))legs.put(p.put("id",cursor.getString(0)))
                else hasNativeOnlyExposure=true
            }
        }
        val journal=JSONArray()
        val historic=JSONArray()
        var openingPresent=false
        var hasNativeOnlyLedger=false
        db.rawQuery("SELECT id,payload,gross,fees FROM TradeLedgerEntity ORDER BY rowid",null).use { cursor ->
            while(cursor.moveToNext()) {
                val id=cursor.getString(0)
                val p=JSONObject(cursor.getString(1))
                val gross=cursor.getLong(2)
                val fee=cursor.getLong(3)
                if(id.startsWith("journal/") || id.startsWith("history/"))
                    check(id.substringAfter('/')==p.getString("id")) { "room_v2_record_id_mismatch" }
                when {
                    id=="opening"->openingPresent=true
                    id.startsWith("journal/")->journal.put(p)
                    id.startsWith("history/")->historic.put(p)
                    nativeClose(id,p)-> {
                        checkNativeExecution(Ledger(id,p.toString(),gross,fee))
                        val leg=p.getJSONObject("leg")
                        accountedPositions.add(leg.optString("id"))
                        if(leg.optString("id").isBlank())leg.put("id",id)
                        journal.put(p.put("id",id).put("fees",fee/100.0))
                    }
                    else->hasNativeOnlyLedger=true
                }
            }
        }
        if(hasNativeOnlyExposure||hasNativeOnlyLedger)
            throw IllegalStateException("room_v2_native_exposure_requires_review")
        require(original?.rows("legs").orEmpty().all { it.getString("id") in accountedPositions }) {
            "room_v2_position_mismatch"
        }
        if(openingPresent && (original==null || project(original).none { it.id=="opening" }))
            throw IllegalStateException("room_v2_opening_mismatch")
        if(original==null&&legs.length()==0&&journal.length()==0&&historic.length()==0)return null
        if(historic.length()>0 && original?.optJSONObject("history")==null)
            throw IllegalStateException("room_v2_history_mismatch")
        // Missing source rows must never silently erase history or lifetime charges.
        checkOriginalLedger(db,original)
        val book=original?:JSONObject().put("version",4)
        if(!openingPresent && original!=null && project(original).any { it.id=="opening" }) {
            throw IllegalStateException("room_v2_opening_mismatch")
        }
        book.put("legs",legs).put("journal",journal)
        book.optJSONObject("history")?.let { history ->
            history.put("records",historic)
            val ids=(0 until journal.length()).map { journal.getJSONObject(it).optString("id") }.toSet()
            history.optJSONArray("excludedJournalIds")?.let { old ->
                history.put("excludedJournalIds",JSONArray((0 until old.length()).map { old.getString(it) }.filter{it in ids}))
            }
        }
        checkOriginalLedger(db,book)
        return book
    }

    /**
     * Must run within BookStore's single SQLite transaction. Do not touch
     * Room-native short/call contracts, native non-mirror ledger entries,
     * alerts, or cached data. A conflict must abort ALL writes atomically.
     */
    @JvmStatic fun write(db:SQLiteDatabase,book:JSONObject) {
        val legs=book.getJSONArray("legs")
        val incoming=(0 until legs.length()).associate { legs.getJSONObject(it).let { p -> p.getString("id") to p } }
        val removed=mutableListOf<String>()
        db.rawQuery("SELECT id,payload FROM FoPositionEntity",null).use { cursor ->
            while(cursor.moveToNext()){
                val id=cursor.getString(0)
                val native=JSONObject(cursor.getString(1))
                if(supported(native) && id !in incoming)removed.add(id)
                if(!supported(native))require(id !in incoming) { "room_v2_contract_id_conflict" }
            }
        }
        removed.forEach { db.delete("FoPositionEntity","id=?",arrayOf(it)) }
        incoming.forEach { (id,p) ->
            require(supported(p)) { "unsupported_contract_in_legacy_book" }
            db.execSQL("INSERT OR REPLACE INTO FoPositionEntity(id,payload) VALUES(?,?)",arrayOf(id,p.toString()))
        }
        val mirrored=project(book).associateBy { it.id }.toMutableMap()
        val obsolete=mutableListOf<String>()
        db.rawQuery("SELECT id,payload,gross,fees FROM TradeLedgerEntity",null).use { cursor ->
            while(cursor.moveToNext()) {
                val id=cursor.getString(0)
                val p=JSONObject(cursor.getString(1))
                when {
                    nativeClose(id,p)-> {
                        // Native-only close entries are immutable evidence, not
                        // stale mirror rows. Never delete or rewrite them when
                        // importing a legacy snapshot that omits the close.
                        val native=Ledger(id,p.toString(),cursor.getLong(2),cursor.getLong(3))
                        val match=mirrored.remove("journal/"+id)
                            ?:throw IllegalStateException("room_v2_native_close_missing_from_replacement")
                        checkNativeAlias(native,match)
                    }
                    (id=="opening" || id.startsWith("history/") || id.startsWith("journal/")) && id !in mirrored->
                        obsolete.add(id)
                }
            }
        }
        obsolete.forEach { db.delete("TradeLedgerEntity","id=?",arrayOf(it)) }
        mirrored.values.forEach { row ->
            db.execSQL("INSERT OR REPLACE INTO TradeLedgerEntity(id,payload,gross,fees) VALUES(?,?,?,?)",
                arrayOf<Any>(row.id,row.payload,row.gross,row.fees))
        }
    }
}
