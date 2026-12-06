package in.smkt.haldesk;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.JSONObject;
import org.json.JSONArray;
import javax.crypto.SecretKey;

/** Reviewed replacement of the archived financial scope, never the entire database.
 * Both states must have an authoritative recovery goal/anchor, including an explicit zero goal.
 * The previous complete financial state is authenticated and retained before any deletion.
 */
final class RoomPopulatedRestore {
 private RoomPopulatedRestore(){}
 static final String CONFIRM="RESTORE SNAPSHOT";
 private static void require(boolean ok,String code)throws Exception{if(!ok)throw new Exception(code);}
 private static boolean completeGoal(JSONObject doc)throws Exception{
  JSONArray rows=doc.getJSONArray("controls");
  for(int i=0;i<rows.length();i++){
   JSONObject row=rows.getJSONObject(i);
   if("recovery-goals".equals(row.getString("id")))
    return new JSONObject(row.getString("payload")).has("goalSchema");
  }
  return false;
 }
 static boolean eligible(SQLiteDatabase db,JSONObject source,JSONObject current)throws Exception{
  if(!db.inTransaction()||db.getVersion()!=2||source.getInt("schema")!=3||current.getInt("schema")!=3)return false;
  if(!completeGoal(source)||!completeGoal(current))return false;
  RoomArchiveReview.validate(source.toString());RoomArchiveReview.validate(current.toString());
  // Never drop or replace a table: both archive scopes must have the same legacy layout.
  for(String table:new String[]{"book","recovery"}){
   JSONObject a=source.getJSONObject("legacySource").getJSONObject(table),b=current.getJSONObject("legacySource").getJSONObject(table);
   if(a.getBoolean("tablePresent")!=b.getBoolean("tablePresent"))return false;
  }
  JSONObject diff=RoomArchiveReview.compare(source.toString(),current);
  return diff.getLong("conflicts")+diff.getLong("archiveOnly")+diff.getLong("localOnly")>0;
 }
 static JSONObject apply(SQLiteDatabase db,String raw,JSONObject reviewedTarget,SecretKey key,String confirmation)throws Exception{
  require(CONFIRM.equals(confirmation),"room_restore_confirmation_required");
  require(db.inTransaction()&&db.getVersion()==2,"room_restore_requires_transaction");
  JSONObject source=RoomArchiveReview.validate(raw),current=RoomNativeArchive.read(db);
  JSONObject change=RoomArchiveReview.compare(reviewedTarget.toString(),current);
  require(change.getLong("conflicts")==0&&change.getLong("archiveOnly")==0&&change.getLong("localOnly")==0,"room_restore_target_changed");
  require(eligible(db,source,current),"room_restore_incomplete_financial_scope");
  RoomEmptyRestore.validateLedger(db,current);
  // Snapshot uses the same transaction; failure aborts before deleting any row.
  RoomAutoCopies.capture(RoomAutoCopies.store(db),current,key);
  // Only the archived financial scope. Retain historical backup tables, unrelated caches,
  // schema metadata, AI state and encrypted connection preferences.
  db.execSQL("DELETE FROM FoPositionEntity");
  db.execSQL("DELETE FROM TradeLedgerEntity");
  db.execSQL("DELETE FROM PriceAlertEntity");
  db.execSQL("DELETE FROM CachedSnapshotEntity WHERE id='atlas-original' OR id='recovery-goals' OR id LIKE 'closed/%'");
  JSONObject legacy=current.getJSONObject("legacySource");
  for(String table:new String[]{"book","recovery"}){
   if(legacy.getJSONObject(table).getBoolean("tablePresent"))db.execSQL("DELETE FROM "+table+" WHERE id=1");
  }
  RoomArchiveRehearsal.insertRows(db,source);
  RoomEmptyRestore.validateLedger(db,source);
  try(Cursor c=db.rawQuery("PRAGMA quick_check",null)){
   require(c.moveToFirst()&&"ok".equals(c.getString(0))&&!c.moveToNext(),"room_restore_integrity_failed");
  }
  JSONObject result=RoomArchiveReview.compare(raw,RoomNativeArchive.read(db));
  require(result.getBoolean("legacyExact")&&result.getLong("conflicts")==0&&result.getLong("archiveOnly")==0&&result.getLong("localOnly")==0,"room_restore_roundtrip_mismatch");
  return new JSONObject().put("ok",true).put("restored",true).put("scope","reviewed_room_v2_financial_replacement");
 }
}
