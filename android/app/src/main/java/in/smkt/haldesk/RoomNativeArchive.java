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
  JSONArray positions=new JSONArray(),ledger=new JSONArray(),alerts=new JSONArray();
  long bytes=0;
  try(Cursor c=db.rawQuery("SELECT id,payload FROM FoPositionEntity ORDER BY id",null)){
   while(c.moveToNext()){
    if(positions.length()>=1000)throw new Exception("room_archive_too_large");
    String id=c.getString(0),raw=c.getString(1);
    bytes=check(bytes,id,raw);
    positions.put(new JSONObject().put("id",id).put("payload",raw));
   }
  }
  try(Cursor c=db.rawQuery("SELECT id,payload,gross,fees FROM TradeLedgerEntity ORDER BY id",null)){
   while(c.moveToNext()){
    if(ledger.length()>=50000||c.getType(2)!=Cursor.FIELD_TYPE_INTEGER||c.getType(3)!=Cursor.FIELD_TYPE_INTEGER||c.getLong(3)<0)
     throw new Exception("room_archive_invalid_ledger");
    String id=c.getString(0),raw=c.getString(1);
    bytes=check(bytes,id,raw)+64;
    // Preserve exact signed 64-bit paise even across JavaScript parsing.
    ledger.put(new JSONObject().put("id",id).put("payload",raw).put("grossPaise",Long.toString(c.getLong(2))).put("feesPaise",Long.toString(c.getLong(3))));
   }
  }
  try(Cursor c=db.rawQuery("SELECT id,kind,threshold,enabled FROM PriceAlertEntity ORDER BY id",null)){
   while(c.moveToNext()){
    String id=c.getString(0),kind=c.getString(1);double threshold=c.getDouble(2);
    if(alerts.length()>=10000||id==null||id.isEmpty()||kind==null||!Double.isFinite(threshold)||c.getType(3)!=Cursor.FIELD_TYPE_INTEGER||(c.getLong(3)!=0&&c.getLong(3)!=1))
     throw new Exception("room_archive_invalid_alert");
    bytes+=id.getBytes(StandardCharsets.UTF_8).length+kind.getBytes(StandardCharsets.UTF_8).length+64;
    if(bytes>1300000)throw new Exception("room_archive_too_large");
    alerts.put(new JSONObject().put("id",id).put("kind",kind).put("threshold",threshold).put("enabled",c.getLong(3)==1));
   }
  }
  JSONObject out=new JSONObject().put("schema",1).put("roomSchema",2).put("identity","f53029bc4c6016b14152a2c56810b12d")
    .put("createdAt",Instant.now().toString()).put("positions",positions).put("ledger",ledger).put("alerts",alerts);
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
