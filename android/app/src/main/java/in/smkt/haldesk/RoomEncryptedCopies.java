package in.smkt.haldesk;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** User-created encrypted envelopes only. No plaintext, passwords, or restore writes. */
final class RoomEncryptedCopies {
 private static final String TABLE="atlas_room_encrypted_copies";
 private RoomEncryptedCopies(){}
 private static void check(SQLiteDatabase db)throws Exception{
  if(!db.inTransaction()||db.getVersion()!=2)throw new Exception("room_copy_requires_transaction");
  AtlasCompat.validateSchema(db);
 }
 private static boolean exists(SQLiteDatabase db){
  try(Cursor c=db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",new String[]{TABLE})){return c.moveToFirst();}
 }
 private static byte[] decoded(JSONObject doc,String name)throws Exception{
  Object field=doc.get(name);if(!(field instanceof String))throw new Exception("room_copy_invalid_envelope");
  String text=(String)field;byte[] raw=Base64.decode(text,Base64.NO_WRAP);
  if(!text.equals(Base64.encodeToString(raw,Base64.NO_WRAP)))throw new Exception("room_copy_invalid_envelope");
  return raw;
 }
 static JSONObject envelope(String raw)throws Exception{
  if(raw==null||raw.length()>2000000||raw.getBytes(StandardCharsets.UTF_8).length>2000000)throw new Exception("room_copy_too_large");
  JSONObject doc=new JSONObject(raw);
  if(doc.length()!=5||!"HAL Atlas encrypted Room archive".equals(doc.opt("format"))||
    !(doc.opt("version") instanceof Number)||((Number)doc.get("version")).doubleValue()!=1||
    decoded(doc,"salt").length!=16||decoded(doc,"iv").length!=12||decoded(doc,"ciphertext").length<16)
    throw new Exception("room_copy_invalid_envelope");
  return doc;
 }
 private static String digest(String raw)throws Exception{
  byte[] bytes=MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
  StringBuilder out=new StringBuilder();for(byte b:bytes)out.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
  return out.toString();
 }
 static JSONObject save(SQLiteDatabase db,String raw)throws Exception{
  check(db);envelope(raw);
  db.execSQL("CREATE TABLE IF NOT EXISTS "+TABLE+"(id INTEGER PRIMARY KEY AUTOINCREMENT,created_at INTEGER NOT NULL,envelope TEXT NOT NULL,digest TEXT NOT NULL)");
  ContentValues row=new ContentValues();
  row.put("created_at",System.currentTimeMillis());row.put("envelope",raw);row.put("digest",digest(raw));
  long id=db.insertOrThrow(TABLE,null,row);
  db.execSQL("DELETE FROM "+TABLE+" WHERE id NOT IN (SELECT id FROM "+TABLE+" ORDER BY id DESC LIMIT 3)");
  return new JSONObject().put("ok",true).put("id",Long.toString(id)).put("retained",list(db).getJSONArray("items").length());
 }
 static JSONObject list(SQLiteDatabase db)throws Exception{
  check(db);JSONArray items=new JSONArray();
  if(exists(db))try(Cursor c=db.rawQuery("SELECT id,created_at,envelope,digest FROM "+TABLE+" ORDER BY id DESC LIMIT 3",null)){
   while(c.moveToNext()){
    boolean valid=false;String raw=c.getString(2);
    try{valid=digest(raw).equals(c.getString(3));if(valid)envelope(raw);}catch(Exception invalid){valid=false;}
    items.put(new JSONObject().put("id",Long.toString(c.getLong(0))).put("createdAt",c.getLong(1)).put("valid",valid));
   }
  }
  return new JSONObject().put("ok",true).put("supported",true).put("items",items);
 }
 static JSONObject read(SQLiteDatabase db,String id)throws Exception{
  check(db);
  long n=Long.parseLong(id);
  if(n<=0||!Long.toString(n).equals(id)||!exists(db))throw new Exception("room_copy_unavailable");
  try(Cursor c=db.rawQuery("SELECT envelope,digest FROM "+TABLE+" WHERE id=?",new String[]{id})){
   if(!c.moveToFirst())throw new Exception("room_copy_unavailable");
   String raw=c.getString(0);
   if(!digest(raw).equals(c.getString(1)))throw new Exception("room_copy_checksum_mismatch");
   return new JSONObject().put("ok",true).put("envelope",envelope(raw));
  }
 }
}
