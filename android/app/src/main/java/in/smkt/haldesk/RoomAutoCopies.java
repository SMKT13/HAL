package in.smkt.haldesk;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import androidx.sqlite.db.SupportSQLiteDatabase;
import org.json.JSONObject;
import org.json.JSONArray;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Device-bound automatic snapshots; separate from portable password archives and APK signing. */
final class RoomAutoCopies {
 private static final String ALIAS="hal-room-auto-recovery-v1", TABLE="atlas_room_auto_copies";
 private static final byte[] AAD="HAL native pre-change snapshot v1".getBytes(StandardCharsets.UTF_8);
 private RoomAutoCopies(){}
 static boolean enabled(Context c){return c.getSharedPreferences("room_auto_recovery",Context.MODE_PRIVATE).getBoolean("enabled",false);}
 private static synchronized SecretKey key(boolean create)throws Exception{
  KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
  if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
  if(!create)throw new Exception("room_auto_key_unavailable");
  KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
  g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
   .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
   .setRandomizedEncryptionRequired(true).build());
  return g.generateKey();
 }
 interface Store {
  Cursor query(String sql);
  void exec(String sql,Object[] args);
 }
 static Store store(SQLiteDatabase db){return new Store(){
  public Cursor query(String s){return db.rawQuery(s,null);}
  public void exec(String s,Object[] a){db.execSQL(s,a);}
 };}
 static Store store(SupportSQLiteDatabase db){return new Store(){
  public Cursor query(String s){return db.query(s);}
  public void exec(String s,Object[] a){db.execSQL(s,a);}
 };}
 private static boolean exists(Store db){
  try(Cursor c=db.query("SELECT 1 FROM sqlite_master WHERE type='table' AND name='"+TABLE+"'")){return c.moveToFirst();}
 }
 static void configure(Context c,SQLiteDatabase db,boolean enable)throws Exception{
  if(!db.inTransaction()||db.getVersion()!=2)throw new Exception("room_auto_requires_transaction");
  if(enable){
   // Never replace a lost device key if any encrypted snapshot survives.
   boolean hasCopies=false;
   if(exists(store(db)))try(Cursor cur=db.rawQuery("SELECT 1 FROM "+TABLE+" LIMIT 1",null)){hasCopies=cur.moveToFirst();}
   SecretKey k=key(!hasCopies);
   Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,k);
   cipher.updateAAD(AAD);byte[] probe=cipher.doFinal(new byte[]{42});
   if(open(k,cipher.getIV(),probe)[0]!=42)throw new Exception("room_auto_key_check_failed");
  }
  if(!c.getSharedPreferences("room_auto_recovery",Context.MODE_PRIVATE).edit().putBoolean("enabled",enable).commit())
   throw new Exception("room_auto_setting_failed");
 }
 private static byte[] open(SecretKey k,byte[] iv,byte[] ciphertext)throws Exception{
  if(iv.length!=12||ciphertext.length<16||ciphertext.length>1300016)throw new Exception("room_auto_invalid_ciphertext");
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,k,new GCMParameterSpec(128,iv));
  cipher.updateAAD(AAD);return cipher.doFinal(ciphertext);
 }
 static void capture(Context c,SQLiteDatabase db)throws Exception{
  if(!enabled(c))return;
  capture(store(db),RoomNativeArchive.read(db),key(false));
 }
 static void capture(Context c,SupportSQLiteDatabase db)throws Exception{
  if(!enabled(c))return;
  capture(store(db),RoomNativeArchive.read(db),key(false));
 }
 // Caller owns the same transaction as the financial mutation.
 static void capture(Store db,JSONObject archive,SecretKey k)throws Exception{
  byte[] plain=archive.toString().getBytes(StandardCharsets.UTF_8);
  if(plain.length>1300000)throw new Exception("room_auto_copy_too_large");
  RoomArchiveReview.validate(archive.toString());
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,k);cipher.updateAAD(AAD);
  byte[] encrypted=cipher.doFinal(plain),iv=cipher.getIV();
  if(!MessageDigestEqual(plain,open(k,iv,encrypted)))throw new Exception("room_auto_roundtrip_failed");
  db.exec("CREATE TABLE IF NOT EXISTS "+TABLE+"(id INTEGER PRIMARY KEY AUTOINCREMENT,created_at INTEGER NOT NULL,iv BLOB NOT NULL,ciphertext BLOB NOT NULL)",new Object[]{});
  db.exec("INSERT INTO "+TABLE+"(created_at,iv,ciphertext) VALUES(?,?,?)",new Object[]{System.currentTimeMillis(),iv,encrypted});
  db.exec("DELETE FROM "+TABLE+" WHERE id NOT IN (SELECT id FROM "+TABLE+" ORDER BY id DESC LIMIT 3)",new Object[]{});
 }
 private static boolean MessageDigestEqual(byte[] a,byte[] b){return java.security.MessageDigest.isEqual(a,b);}
 static JSONObject list(Context c,SQLiteDatabase db)throws Exception{
  return new JSONObject().put("ok",true).put("enabled",enabled(c)).put("items",items(store(db)));
 }
 static JSONArray items(Store db)throws Exception{
  JSONArray items=new JSONArray();
  if(exists(db))try(Cursor c=db.query("SELECT id,created_at FROM "+TABLE+" ORDER BY id DESC LIMIT 3")){
   while(c.moveToNext())items.put(new JSONObject().put("id",Long.toString(c.getLong(0))).put("createdAt",c.getLong(1)));
  }
  return items;
 }
 static SecretKey restoreKey(Context c)throws Exception{
  if(!enabled(c))throw new Exception("room_restore_requires_automatic_recovery");
  return key(false);
 }
 static String readForReview(SQLiteDatabase db,String id)throws Exception{
  if(!db.inTransaction()||db.getVersion()!=2)throw new Exception("room_auto_requires_transaction");
  return read(store(db),id,key(false));
 }
 static JSONObject review(SQLiteDatabase db,String id)throws Exception{
  if(!db.inTransaction()||db.getVersion()!=2)throw new Exception("room_auto_requires_transaction");
  String raw=read(store(db),id,key(false));
  JSONObject review=RoomArchiveReview.compare(raw,RoomNativeArchive.read(db));
  return review.put("rehearsal",RoomArchiveRehearsal.rehearse(raw));
 }
 static String read(Store db,String id,SecretKey key)throws Exception{
  long n=Long.parseLong(id);
  if(n<=0||!Long.toString(n).equals(id)||!exists(db))throw new Exception("room_auto_copy_unavailable");
  // n is a parsed positive integer, never a caller-provided SQL fragment.
  try(Cursor c=db.query("SELECT iv,ciphertext FROM "+TABLE+" WHERE id="+n)){
   if(!c.moveToFirst())throw new Exception("room_auto_copy_unavailable");
   return new String(open(key,c.getBlob(0),c.getBlob(1)),StandardCharsets.UTF_8);
  }
 }
}
