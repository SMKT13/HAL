package in.smkt.haldesk;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.JSONObject;
import org.json.JSONArray;

/** A narrow, insert-only restore for a completely empty compatible Room v2 destination.
 * No replacement, merge, deletion, schema upgrade, or credential restoration.
 */
final class RoomEmptyRestore {
 private RoomEmptyRestore(){}
 private static void require(boolean ok,String code)throws Exception{if(!ok)throw new Exception(code);}
 private static final String[] GROUPS={"positions","ledger","alerts","controls"};
 private static boolean hasRows(SQLiteDatabase db,String table){
  try(Cursor c=db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",new String[]{table})){
   if(!c.moveToFirst())return false;
  }
  try(Cursor c=db.rawQuery("SELECT 1 FROM "+table+" LIMIT 1",null)){return c.moveToFirst();}
 }
 static boolean eligible(SQLiteDatabase db,JSONObject source,JSONObject current)throws Exception{
  if(!db.inTransaction()||db.getVersion()!=2||source.getInt("schema")!=3||current.getInt("schema")!=3)return false;
  boolean nonempty=false;
  for(String group:GROUPS){
   if(current.getJSONArray(group).length()!=0)return false;
   nonempty|=source.getJSONArray(group).length()!=0;
  }
  // Historical evidence is also a populated destination, even if open positions are empty.
  for(String table:new String[]{"quarantine","atlas_recovery","atlas_room_auto_copies","atlas_room_encrypted_copies"})
   if(hasRows(db,table))return false;
  JSONObject from=source.getJSONObject("legacySource"),to=current.getJSONObject("legacySource");
  for(String table:new String[]{"book","recovery"}){
   JSONObject a=from.getJSONObject(table),b=to.getJSONObject(table);
   if(!b.isNull("row")||(!a.getBoolean("tablePresent")&&b.getBoolean("tablePresent")))return false;
   nonempty|=!a.isNull("row");
  }
  if(!to.isNull("migrationSource"))return false;
  nonempty|=!from.isNull("migrationSource");
  return nonempty;
 }
 static void validateLedger(SQLiteDatabase db,JSONObject source)throws Exception{
  long gross=0,fees=0;
  JSONArray rows=source.getJSONArray("ledger");
  for(int i=0;i<rows.length();i++){
   JSONObject r=rows.getJSONObject(i);
   gross=Math.addExact(gross,Long.parseLong(r.getString("grossPaise")));
   fees=Math.addExact(fees,Long.parseLong(r.getString("feesPaise")));
  }
  Math.subtractExact(gross,fees);
  JSONObject book=source.getJSONObject("legacySource").getJSONObject("book");
  JSONObject original=book.isNull("row")?null:BookValidator.parse(book.getJSONObject("row").getString("payload"));
  AtlasCompat.checkOriginalLedger(db,original);
 }
 static JSONObject apply(SQLiteDatabase db,String raw,JSONObject reviewedTarget)throws Exception{
  require(db.inTransaction()&&db.getVersion()==2,"room_restore_requires_transaction");
  JSONObject source=RoomArchiveReview.validate(raw),current=RoomNativeArchive.read(db);
  JSONObject change=RoomArchiveReview.compare(reviewedTarget.toString(),current);
  require(change.getLong("conflicts")==0&&change.getLong("archiveOnly")==0&&change.getLong("localOnly")==0,"room_restore_target_changed");
  require(eligible(db,source,current),"room_restore_target_not_empty");
  RoomArchiveRehearsal.insertRows(db,source);
  validateLedger(db,source);
  try(Cursor c=db.rawQuery("PRAGMA quick_check",null)){
   require(c.moveToFirst()&&"ok".equals(c.getString(0))&&!c.moveToNext(),"room_restore_integrity_failed");
  }
  JSONObject result=RoomArchiveReview.compare(raw,RoomNativeArchive.read(db));
  require(result.getBoolean("legacyExact")&&result.getLong("conflicts")==0&&result.getLong("archiveOnly")==0&&result.getLong("localOnly")==0,"room_restore_roundtrip_mismatch");
  return new JSONObject().put("ok",true).put("restored",true).put("scope","empty_room_v2_insert_only");
 }
}
