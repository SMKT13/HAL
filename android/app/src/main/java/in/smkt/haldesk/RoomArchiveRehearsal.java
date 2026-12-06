package in.smkt.haldesk;

import android.database.sqlite.SQLiteDatabase;
import org.json.JSONArray;
import org.json.JSONObject;
import android.database.Cursor;

/** Reconstruct the authenticated archive in a private in-memory SQLite database only.
 * No caller-provided database, no path, no app storage mutation or Room migration.
 */
final class RoomArchiveRehearsal {
 private RoomArchiveRehearsal(){}
 static JSONObject rehearse(String raw)throws Exception{
  JSONObject source=RoomArchiveReview.validate(raw);
  try(SQLiteDatabase db=SQLiteDatabase.create(null)){
   db.beginTransaction();
   try{
    db.setVersion(2);
    db.execSQL("CREATE TABLE FoPositionEntity(id TEXT NOT NULL PRIMARY KEY,payload TEXT NOT NULL)");
    db.execSQL("CREATE TABLE TradeLedgerEntity(id TEXT NOT NULL PRIMARY KEY,payload TEXT NOT NULL,gross INTEGER NOT NULL,fees INTEGER NOT NULL)");
    db.execSQL("CREATE TABLE PriceAlertEntity(id TEXT NOT NULL PRIMARY KEY,kind TEXT NOT NULL,threshold REAL NOT NULL,enabled INTEGER NOT NULL)");
    db.execSQL("CREATE TABLE CachedSnapshotEntity(id TEXT NOT NULL PRIMARY KEY,payload TEXT NOT NULL,at INTEGER NOT NULL)");
    db.execSQL("CREATE TABLE room_master_table(id INTEGER PRIMARY KEY,identity_hash TEXT)");
    db.execSQL("INSERT INTO room_master_table VALUES(42,'f53029bc4c6016b14152a2c56810b12d')");
    insertRows(db,source);
    // Exact reconstruction alone does not establish accounting consistency.
    if(source.getInt("schema")==3)RoomEmptyRestore.validateLedger(db,source);
    try(Cursor c=db.rawQuery("PRAGMA quick_check",null)){
     if(!c.moveToFirst()||!"ok".equals(c.getString(0))||c.moveToNext())throw new Exception("room_rehearsal_integrity_failed");
    }
    JSONObject rebuilt=RoomNativeArchive.read(db);
    JSONObject diff=RoomArchiveReview.compare(raw,rebuilt);
    if(diff.getLong("conflicts")!=0||diff.getLong("archiveOnly")!=0||diff.getLong("localOnly")!=0)
     throw new Exception("room_rehearsal_roundtrip_mismatch");
    JSONObject result=new JSONObject().put("ok",true).put("scope","isolated_sqlite_archive_roundtrip")
      .put("groups",diff.getJSONObject("groups")).put("controlsCovered",diff.getBoolean("controlsCovered"))
      .put("legacyCovered",diff.getBoolean("legacyCovered")).put("legacyExact",diff.getBoolean("legacyExact"))
      .put("positions",rebuilt.getJSONArray("positions").length()).put("ledger",rebuilt.getJSONArray("ledger").length())
      .put("alerts",rebuilt.getJSONArray("alerts").length()).put("controls",rebuilt.getJSONArray("controls").length())
      .put("deviceWrites",0).put("liveRestoreAuthorized",false);
    db.setTransactionSuccessful();
    return result;
   }finally{db.endTransaction();}
  }
 }
 /** Shared insert-only reconstruction. Caller validates the source and destination. */
 static void insertRows(SQLiteDatabase db,JSONObject source)throws Exception{
  if(!db.inTransaction())throw new Exception("room_restore_requires_transaction");
    JSONArray rows=source.getJSONArray("positions");
    for(int i=0;i<rows.length();i++){
     JSONObject r=rows.getJSONObject(i);
     db.execSQL("INSERT INTO FoPositionEntity VALUES(?,?)",new Object[]{r.getString("id"),r.getString("payload")});
    }
    rows=source.getJSONArray("ledger");
    for(int i=0;i<rows.length();i++){
     JSONObject r=rows.getJSONObject(i);
     db.execSQL("INSERT INTO TradeLedgerEntity VALUES(?,?,?,?)",new Object[]{r.getString("id"),r.getString("payload"),Long.parseLong(r.getString("grossPaise")),Long.parseLong(r.getString("feesPaise"))});
    }
    rows=source.getJSONArray("alerts");
    for(int i=0;i<rows.length();i++){
     JSONObject r=rows.getJSONObject(i);
     db.execSQL("INSERT INTO PriceAlertEntity VALUES(?,?,?,?)",new Object[]{r.getString("id"),r.getString("kind"),r.getDouble("threshold"),r.getBoolean("enabled")?1:0});
    }
    if(source.getInt("schema")>=2){
     rows=source.getJSONArray("controls");
     for(int i=0;i<rows.length();i++){
      JSONObject r=rows.getJSONObject(i);
      db.execSQL("INSERT INTO CachedSnapshotEntity VALUES(?,?,?)",new Object[]{r.getString("id"),r.getString("payload"),Long.parseLong(r.getString("at"))});
     }
    }
    if(source.getInt("schema")==3)RoomLegacyArchive.reconstruct(db,source.getJSONObject("legacySource"));
 }

}
