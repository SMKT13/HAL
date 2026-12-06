package in.smkt.haldesk;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/** Lossless logical preservation of the Room trading rows, not an import/migration. */
final class RoomNativeArchive {
 private RoomNativeArchive(){}
 static JSONObject read(SQLiteDatabase db)throws Exception{
  if(!db.inTransaction()||db.getVersion()!=2)throw new Exception("room_archive_requires_transaction");
  AtlasCompat.validateSchema(db);
  return readRows(sql->db.rawQuery(sql,null));
 }
 static JSONObject read(androidx.sqlite.db.SupportSQLiteDatabase db)throws Exception{
  if(!db.inTransaction()||db.getVersion()!=2)throw new Exception("room_archive_requires_transaction");
  try(Cursor c=db.query("SELECT identity_hash FROM room_master_table WHERE id=42")){
   if(!c.moveToFirst()||!"f53029bc4c6016b14152a2c56810b12d".equals(c.getString(0)))throw new Exception("room_v2_identity_mismatch");
  }
  return readRows(db::query);
 }
 private interface Query { Cursor query(String sql); }
 private static JSONObject readRows(Query db)throws Exception{
  JSONArray positions=new JSONArray(),ledger=new JSONArray(),alerts=new JSONArray(),controls=new JSONArray();
  long bytes=0;
  try(Cursor c=db.query("SELECT id,payload FROM FoPositionEntity ORDER BY id")){
   while(c.moveToNext()){
    if(positions.length()>=1000)throw new Exception("room_archive_too_large");
    String id=c.getString(0),raw=c.getString(1);
    bytes=check(bytes,id,raw);
    positions.put(new JSONObject().put("id",id).put("payload",raw));
   }
  }
  try(Cursor c=db.query("SELECT id,payload,gross,fees FROM TradeLedgerEntity ORDER BY id")){
   while(c.moveToNext()){
    if(ledger.length()>=50000||c.getType(2)!=Cursor.FIELD_TYPE_INTEGER||c.getType(3)!=Cursor.FIELD_TYPE_INTEGER||c.getLong(3)<0)
     throw new Exception("room_archive_invalid_ledger");
    String id=c.getString(0),raw=c.getString(1);
    bytes=check(bytes,id,raw)+64;
    // Preserve exact signed 64-bit paise even across JavaScript parsing.
    ledger.put(new JSONObject().put("id",id).put("payload",raw).put("grossPaise",Long.toString(c.getLong(2))).put("feesPaise",Long.toString(c.getLong(3))));
   }
  }
  try(Cursor c=db.query("SELECT id,kind,threshold,enabled FROM PriceAlertEntity ORDER BY id")){
   while(c.moveToNext()){
    String id=c.getString(0),kind=c.getString(1);double threshold=c.getDouble(2);
    if(alerts.length()>=10000||id==null||id.isEmpty()||kind==null||!Double.isFinite(threshold)||c.getType(3)!=Cursor.FIELD_TYPE_INTEGER||(c.getLong(3)!=0&&c.getLong(3)!=1))
     throw new Exception("room_archive_invalid_alert");
    bytes+=id.getBytes(StandardCharsets.UTF_8).length+kind.getBytes(StandardCharsets.UTF_8).length+64;
    if(bytes>1300000)throw new Exception("room_archive_too_large");
    alerts.put(new JSONObject().put("id",id).put("kind",kind).put("threshold",threshold).put("enabled",c.getLong(3)==1));
   }
  }
  // Only explicit native control records; never export arbitrary cache data.
  try(Cursor c=db.query("SELECT id,payload,at FROM CachedSnapshotEntity WHERE id='recovery-goals' OR id LIKE 'closed/%' ORDER BY id")){
   while(c.moveToNext()){
    String id=c.getString(0),raw=c.getString(1);
    if(controls.length()>=10000||id==null||!(id.equals("recovery-goals")||id.matches("closed/NSE_FO\\|[A-Za-z0-9]+"))||
       c.getType(2)!=Cursor.FIELD_TYPE_INTEGER||c.getLong(2)<0)
     throw new Exception("room_archive_invalid_control");
    bytes=check(bytes,id,raw)+32;
    controls.put(new JSONObject().put("id",id).put("payload",raw).put("at",Long.toString(c.getLong(2))));
   }
  }
  JSONObject legacy=RoomLegacyArchive.read(db::query);
  JSONObject out=new JSONObject().put("schema",3).put("roomSchema",2).put("identity","f53029bc4c6016b14152a2c56810b12d")
    .put("createdAt",Instant.now().toString()).put("positions",positions).put("ledger",ledger).put("alerts",alerts).put("controls",controls).put("legacySource",legacy);
  if(out.toString().getBytes(StandardCharsets.UTF_8).length>1300000)throw new Exception("room_archive_too_large");
  return out;
 }
 private static long check(long bytes,String id,String raw)throws Exception{
  if(id==null||id.isEmpty()||raw==null)throw new Exception("room_archive_invalid_row");
  long next=bytes+id.getBytes(StandardCharsets.UTF_8).length+raw.getBytes(StandardCharsets.UTF_8).length;
  if(next>1300000)throw new Exception("room_archive_too_large");
  BookValidator.rejectCredentials(new JSONObject(raw),0);
  return next;
 }
}
