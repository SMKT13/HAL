package in.smkt.haldesk;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Exact legacy accounting source records. Never project or normalize their stored bytes. */
final class RoomLegacyArchive {
 private static final String[] TABLES={"book","recovery"};
 private RoomLegacyArchive(){}
 interface Query {Cursor query(String sql);}
 private static void require(boolean condition)throws Exception{
  if(!condition)throw new Exception("room_archive_invalid_legacy_source");
 }
 private static String text(JSONObject o,String key)throws Exception{
  Object v=o.get(key);require(v instanceof String);return (String)v;
 }
 private static long integer(JSONObject o,String key)throws Exception{
  String s=text(o,key);long v=Long.parseLong(s);require(v>=0&&Long.toString(v).equals(s));return v;
 }
 private static String digest(String raw)throws Exception{
  byte[] bytes=MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
  StringBuilder out=new StringBuilder();for(byte b:bytes)out.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return out.toString();
 }
 static JSONObject read(Query q)throws Exception{
  JSONObject out=new JSONObject();
  for(String table:TABLES){
   boolean exists;
   try(Cursor c=q.query("SELECT 1 FROM sqlite_master WHERE type='table' AND name='"+table+"'")){exists=c.moveToFirst();}
   JSONObject info=new JSONObject().put("tablePresent",exists).put("row",JSONObject.NULL);
   if(exists)try(Cursor c=q.query("SELECT id,revision,payload,digest,updated_at FROM "+table)){
    if(c.moveToFirst()){
     require(c.getType(0)==Cursor.FIELD_TYPE_INTEGER&&c.getLong(0)==1&&c.getType(1)==Cursor.FIELD_TYPE_INTEGER&&c.getType(2)==Cursor.FIELD_TYPE_STRING&&c.getType(3)==Cursor.FIELD_TYPE_STRING&&c.getType(4)==Cursor.FIELD_TYPE_INTEGER);
     info.put("row",new JSONObject().put("revision",Long.toString(c.getLong(1))).put("payload",c.getString(2)).put("digest",c.getString(3)).put("updatedAt",Long.toString(c.getLong(4))));
     require(!c.moveToNext());
    }
   }
   out.put(table,info);
  }
  out.put("migrationSource",JSONObject.NULL);
  try(Cursor c=q.query("SELECT payload,at FROM CachedSnapshotEntity WHERE id='atlas-original'")){
   if(c.moveToFirst()){
    require(c.getType(0)==Cursor.FIELD_TYPE_STRING&&c.getType(1)==Cursor.FIELD_TYPE_INTEGER);
    out.put("migrationSource",new JSONObject().put("payload",c.getString(0)).put("at",Long.toString(c.getLong(1))));
   }
  }
  validate(out);return out;
 }
 static void validate(JSONObject legacy)throws Exception{
  require(legacy.length()==3);
  for(String table:TABLES){
   JSONObject info=legacy.getJSONObject(table);
   require(info.length()==2&&info.get("tablePresent") instanceof Boolean&&info.has("row"));
   if(info.isNull("row"))continue;
   require(info.getBoolean("tablePresent"));
   JSONObject row=info.getJSONObject("row");require(row.length()==4);
   integer(row,"revision");integer(row,"updatedAt");
   String raw=text(row,"payload");require(digest(raw).equals(text(row,"digest")));
   BookValidator.parse(raw);
  }
  if(!legacy.isNull("migrationSource")){
   JSONObject source=legacy.getJSONObject("migrationSource");require(source.length()==2);
   BookValidator.parse(text(source,"payload"));integer(source,"at");
  }
 }
 static boolean same(JSONObject a,JSONObject b)throws Exception{
  validate(a);validate(b);
  for(String table:TABLES){
   JSONObject x=a.getJSONObject(table),y=b.getJSONObject(table);
   if(x.getBoolean("tablePresent")!=y.getBoolean("tablePresent")||x.isNull("row")!=y.isNull("row"))return false;
   if(!x.isNull("row")){
    JSONObject l=x.getJSONObject("row"),r=y.getJSONObject("row");
    for(String k:new String[]{"revision","payload","digest","updatedAt"})if(!text(l,k).equals(text(r,k)))return false;
   }
  }
  if(a.isNull("migrationSource")!=b.isNull("migrationSource"))return false;
  if(!a.isNull("migrationSource")){
   JSONObject x=a.getJSONObject("migrationSource"),y=b.getJSONObject("migrationSource");
   if(!text(x,"payload").equals(text(y,"payload"))||integer(x,"at")!=integer(y,"at"))return false;
  }
  return true;
 }
 /** Insert-only reconstruction; caller must have verified empty destination. */
 static void reconstruct(SQLiteDatabase db,JSONObject legacy)throws Exception{
  validate(legacy);
  for(String table:TABLES){
   JSONObject info=legacy.getJSONObject(table);
   if(!info.getBoolean("tablePresent"))continue;
   db.execSQL("CREATE TABLE IF NOT EXISTS "+table+"(id INTEGER PRIMARY KEY CHECK(id=1),revision INTEGER NOT NULL,payload TEXT NOT NULL,digest TEXT NOT NULL,updated_at INTEGER NOT NULL)");
   if(!info.isNull("row")){
    JSONObject r=info.getJSONObject("row");
    db.execSQL("INSERT INTO "+table+" VALUES(1,?,?,?,?)",new Object[]{integer(r,"revision"),text(r,"payload"),text(r,"digest"),integer(r,"updatedAt")});
   }
  }
  if(!legacy.isNull("migrationSource")){
   JSONObject r=legacy.getJSONObject("migrationSource");
   db.execSQL("INSERT INTO CachedSnapshotEntity VALUES('atlas-original',?,?)",new Object[]{text(r,"payload"),integer(r,"at")});
  }
 }
}
