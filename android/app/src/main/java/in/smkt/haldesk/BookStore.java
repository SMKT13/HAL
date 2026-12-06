package in.smkt.haldesk;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import org.json.JSONObject;
import org.json.JSONArray;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
/** Atomic snapshots. Never wipes legacy WebView data or silently resets corrupt records. */
final class BookStore extends SQLiteOpenHelper implements java.io.Closeable {
 // Android's default corruption handler deletes the database and its sidecars.
 static final android.database.DatabaseErrorHandler PRESERVE_CORRUPT = db -> {
  throw new android.database.sqlite.SQLiteDatabaseCorruptException("database_unreadable_or_unsupported");
 };
 private final int schemaAtOpen;
 private final Context appContext;
 private long seen=-1;
 private String restoreTicket,restoreRaw;
 private boolean restorePopulated;
 private JSONObject restoreTarget;
 private long restoreReviewedAt=-1,restoreSerial=-1;
 synchronized void clearRestoreReview(){restoreTicket=null;restoreRaw=null;restoreTarget=null;restoreReviewedAt=-1;restoreSerial=-1;restorePopulated=false;}
 /**
  * Detect the installed database version WITHOUT opening it for mutation.
  * Existing Room v2 data must not be silently downgraded or reinterpreted
  * by this legacy-only implementation.
  */
 static int schemaOf(Context context) {
  java.io.File file=context.getDatabasePath("haldesk_book.db");
  if(!file.exists())return 1;
  try(SQLiteDatabase db=SQLiteDatabase.openDatabase(file.getPath(),null,SQLiteDatabase.OPEN_READONLY,PRESERVE_CORRUPT)){
   int version=db.getVersion();
   return (version==1||version==2)?version:0;
  }catch(android.database.sqlite.SQLiteException failure){
   // An unrecognised or damaged file must not crash MainActivity construction.
   // Never open it with SQLiteOpenHelper; both reads and writes fail closed.
   return 0;
  }
 }
 BookStore(Context context){this(context,schemaOf(context));}
 private BookStore(Context context,int observedSchema){
  // SQLiteOpenHelper requires a positive target version. No DB is actually
  // opened when the observed version is 0 (unreadable/unsupported).
  super(context,"haldesk_book.db",null,observedSchema==1?1:2,PRESERVE_CORRUPT);
  schemaAtOpen=observedSchema;
  appContext=context.getApplicationContext();
  if(schemaAtOpen==1||schemaAtOpen==2)setWriteAheadLoggingEnabled(true);
 }
 private void requireCompatible(){
  if(schemaAtOpen==0)throw new IllegalStateException("database_unreadable_or_unsupported");
 }
 @Override public synchronized SQLiteDatabase getWritableDatabase(){
  requireCompatible();return super.getWritableDatabase();
 }
 @Override public synchronized SQLiteDatabase getReadableDatabase(){
  requireCompatible();return super.getReadableDatabase();
 }
 @Override public void onConfigure(SQLiteDatabase db){db.setForeignKeyConstraintsEnabled(true);}
 @Override public void onOpen(SQLiteDatabase db){super.onOpen(db);if(schemaAtOpen==2)AtlasCompat.track(db);}
 @Override public void onCreate(SQLiteDatabase db){
  for(String table:new String[]{"book","recovery"})db.execSQL("CREATE TABLE "+table+" (id INTEGER PRIMARY KEY CHECK(id=1),revision INTEGER NOT NULL,payload TEXT NOT NULL,digest TEXT NOT NULL,updated_at INTEGER NOT NULL)");
  db.execSQL("CREATE TABLE cache (key TEXT PRIMARY KEY,payload TEXT NOT NULL,digest TEXT NOT NULL,updated_at INTEGER NOT NULL)");
 }
 @Override public void onUpgrade(SQLiteDatabase db,int before,int after){throw new IllegalStateException("Explicit database migration required");}
 synchronized JSONObject load(boolean previous)throws Exception{
  SQLiteDatabase db=getReadableDatabase();
  db.beginTransaction();
  try{
   if(!previous)seen=-1;
   JSONObject out=read(db,previous?"recovery":"book");
   if(db.getVersion()!=schemaAtOpen)throw new IllegalStateException("revision_conflict_reload_required");
   if(schemaAtOpen==2 && !previous){
    JSONObject visible=AtlasCompat.visible(db,out.optJSONObject("book"));
    if(visible!=null)out.put("book",BookValidator.parse(visible.toString()));
    seen=AtlasCompat.serial(db);
   }
   db.setTransactionSuccessful();
   return out;
  }finally{db.endTransaction();}
 }
 private JSONObject read(SQLiteDatabase db,String table)throws Exception{
  JSONObject out=new JSONObject().put("ok",true).put("revision",0).put("book",JSONObject.NULL);
  try(Cursor c=db.query(table,new String[]{"revision","payload","digest","updated_at"},"id=1",null,null,null,null)){if(c.moveToFirst()){String payload=c.getString(1);if(!digest(payload).equals(c.getString(2)))throw new Exception("book_corrupted_recovery_available");out.put("revision",c.getLong(0)).put("book",BookValidator.parse(payload)).put("updatedAt",c.getLong(3));}}
  return out;
 }
 synchronized JSONObject save(String payload,long expected)throws Exception{
  JSONObject valid=BookValidator.parse(payload);if(expected<0)throw new Exception("invalid_revision");SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{if(db.getVersion()!=schemaAtOpen)throw new Exception("revision_conflict_reload_required");if(schemaAtOpen==2 && (seen<0 || seen!=AtlasCompat.serial(db)))throw new Exception("revision_conflict_reload_required");JSONObject old=read(db,"book");long rev=old.getLong("revision");if(rev!=expected)throw new Exception("revision_conflict_reload_required");if(schemaAtOpen==2)RoomAutoCopies.capture(appContext,db);if(!old.isNull("book")){
    if(schemaAtOpen==1)archiveCurrent(db);
    db.execSQL("INSERT OR REPLACE INTO recovery SELECT * FROM book WHERE id=1");
   }
   long next=rev+1,now=System.currentTimeMillis();valid.put("revision",next);String encoded=valid.toString();ContentValues v=new ContentValues();v.put("id",1);v.put("revision",next);v.put("payload",encoded);v.put("digest",digest(encoded));v.put("updated_at",now);if(db.insertWithOnConflict("book",null,v,SQLiteDatabase.CONFLICT_REPLACE)==-1)throw new Exception("book_save_failed");if(schemaAtOpen==2){AtlasCompat.write(db,valid);seen=AtlasCompat.serial(db);}db.setTransactionSuccessful();return new JSONObject().put("ok",true).put("revision",next).put("updatedAt",now);
  }finally{db.endTransaction();}
 }
 // Keep three prior persisted v1 book revisions. The old singleton remains
 // readable by older APKs. Do not reinterpret or archive Room v2 mirrors.
 private boolean hasArchive(SQLiteDatabase db){
  try(Cursor c=db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='atlas_recovery'",null)){return c.moveToFirst();}
 }
 private void archiveCurrent(SQLiteDatabase db){
  db.execSQL("CREATE TABLE IF NOT EXISTS atlas_recovery(revision INTEGER PRIMARY KEY,payload TEXT NOT NULL,digest TEXT NOT NULL,updated_at INTEGER NOT NULL)");
  db.execSQL("INSERT OR IGNORE INTO atlas_recovery(revision,payload,digest,updated_at) SELECT revision,payload,digest,updated_at FROM recovery WHERE id=1");
  db.execSQL("INSERT OR IGNORE INTO atlas_recovery(revision,payload,digest,updated_at) SELECT revision,payload,digest,updated_at FROM book WHERE id=1");
  db.execSQL("DELETE FROM atlas_recovery WHERE revision NOT IN (SELECT revision FROM atlas_recovery ORDER BY revision DESC LIMIT 3)");
 }
 private String copiesQuery(SQLiteDatabase db){
  String old="SELECT revision,payload,digest,updated_at FROM recovery WHERE id=1";
  return hasArchive(db)? "SELECT revision,payload,digest,updated_at FROM atlas_recovery UNION ALL "+old+" AND revision NOT IN (SELECT revision FROM atlas_recovery)":old;
 }
 synchronized JSONObject nativeArchive()throws Exception{
  if(schemaAtOpen!=2)return new JSONObject().put("ok",true).put("supported",false);
  SQLiteDatabase db=getReadableDatabase();db.beginTransaction();
  try{
   JSONObject archive=RoomNativeArchive.read(db);
   db.setTransactionSuccessful();
   return new JSONObject().put("ok",true).put("supported",true).put("archive",archive);
  }finally{db.endTransaction();}
 }
 synchronized JSONObject reviewNativeArchive(String raw)throws Exception{
  clearRestoreReview();
  JSONObject rehearsal=RoomArchiveRehearsal.rehearse(raw);
  if(schemaAtOpen!=2)return new JSONObject().put("ok",true).put("supported",false).put("rehearsal",rehearsal);
  SQLiteDatabase db=getReadableDatabase();db.beginTransaction();
  try{JSONObject out=reviewRoomRestore(db,raw,rehearsal);db.setTransactionSuccessful();return out;}finally{db.endTransaction();}
 }
 private JSONObject reviewRoomRestore(SQLiteDatabase db,String raw,JSONObject rehearsal)throws Exception{
  JSONObject target=RoomNativeArchive.read(db);
  JSONObject review=RoomArchiveReview.compare(raw,target);
  review.put("rehearsal",rehearsal);
  JSONObject source=RoomArchiveReview.validate(raw);
  boolean empty=RoomEmptyRestore.eligible(db,source,target);
  boolean populated=!empty&&RoomAutoCopies.enabled(appContext)&&RoomPopulatedRestore.eligible(db,source,target);
  if(populated)RoomEmptyRestore.validateLedger(db,target);
  review.put("emptyRestoreEligible",empty).put("populatedRestoreEligible",populated);
  if(empty||populated){
   restoreTicket=java.util.UUID.randomUUID().toString();restoreRaw=raw;restoreTarget=target;restorePopulated=populated;
   restoreReviewedAt=android.os.SystemClock.elapsedRealtime();restoreSerial=AtlasCompat.serial(db);
   review.put("restoreTicket",restoreTicket);
  }
  return review;
 }
 synchronized JSONObject restoreEmptyRoom(String ticket)throws Exception{return applyRoomRestore(ticket,false,"");}
 synchronized JSONObject restorePopulatedRoom(String ticket,String confirmation)throws Exception{return applyRoomRestore(ticket,true,confirmation);}
 private JSONObject applyRoomRestore(String ticket,boolean populated,String confirmation)throws Exception{
  String raw=restoreRaw,expected=restoreTicket;JSONObject target=restoreTarget;
  boolean reviewedPopulated=restorePopulated;
  long at=restoreReviewedAt,serial=restoreSerial;clearRestoreReview();
  if(populated!=reviewedPopulated)throw new Exception("room_restore_scope_mismatch");
  long age=android.os.SystemClock.elapsedRealtime()-at;
  if(schemaAtOpen!=2||expected==null||!expected.equals(ticket)||raw==null||target==null||age<0||age>120000)
   throw new Exception("room_restore_review_expired");
  SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   if(AtlasCompat.serial(db)!=serial)throw new Exception("room_restore_target_changed");
   JSONObject out=populated?RoomPopulatedRestore.apply(db,raw,target,RoomAutoCopies.restoreKey(appContext),confirmation):RoomEmptyRestore.apply(db,raw,target);
   seen=-1;db.setTransactionSuccessful();return out;
  }finally{db.endTransaction();}
 }
 synchronized JSONObject roomAutoCopies()throws Exception{
  if(schemaAtOpen!=2)throw new Exception("recovery_scope_unsupported");
  SQLiteDatabase db=getReadableDatabase();db.beginTransaction();
  try{JSONObject out=RoomAutoCopies.list(appContext,db);db.setTransactionSuccessful();return out;}finally{db.endTransaction();}
 }
 synchronized JSONObject configureRoomAutoCopies(boolean enabled)throws Exception{
  if(schemaAtOpen!=2)throw new Exception("recovery_scope_unsupported");
  SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{RoomAutoCopies.configure(appContext,db,enabled);JSONObject out=RoomAutoCopies.list(appContext,db);db.setTransactionSuccessful();return out;}finally{db.endTransaction();}
 }
 synchronized JSONObject reviewRoomAutoCopy(String id)throws Exception{
  clearRestoreReview();
  if(schemaAtOpen!=2)throw new Exception("recovery_scope_unsupported");
  SQLiteDatabase db=getReadableDatabase();db.beginTransaction();
  try{
   String raw=RoomAutoCopies.readForReview(db,id);
   JSONObject out=reviewRoomRestore(db,raw,RoomArchiveRehearsal.rehearse(raw));
   db.setTransactionSuccessful();return out;
  }finally{db.endTransaction();}
 }
 synchronized JSONObject roomEncryptedCopies()throws Exception{
  if(schemaAtOpen!=2)return new JSONObject().put("ok",true).put("supported",false);
  SQLiteDatabase db=getReadableDatabase();db.beginTransaction();
  try{JSONObject out=RoomEncryptedCopies.list(db);db.setTransactionSuccessful();return out;}finally{db.endTransaction();}
 }
 synchronized JSONObject saveRoomEncryptedCopy(String raw)throws Exception{
  if(schemaAtOpen!=2)throw new Exception("recovery_scope_unsupported");
  SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{JSONObject out=RoomEncryptedCopies.save(db,raw);db.setTransactionSuccessful();return out;}finally{db.endTransaction();}
 }
 synchronized JSONObject readRoomEncryptedCopy(String id)throws Exception{
  if(schemaAtOpen!=2)throw new Exception("recovery_scope_unsupported");
  SQLiteDatabase db=getReadableDatabase();db.beginTransaction();
  try{JSONObject out=RoomEncryptedCopies.read(db,id);db.setTransactionSuccessful();return out;}finally{db.endTransaction();}
 }
 synchronized JSONObject recoveryCopies()throws Exception{
  if(schemaAtOpen==2)return new JSONObject().put("ok",true).put("supported",false).put("nativeRecoveryRequired",true);
  if(schemaAtOpen!=1)throw new Exception("database_unreadable_or_unsupported");
  SQLiteDatabase db=getReadableDatabase();db.beginTransaction();
  try{
   if(db.getVersion()!=1)throw new Exception("revision_conflict_reload_required");
   long current=currentRevision();if(current<0)throw new Exception("storage_unavailable");
   JSONArray items=new JSONArray();
   try(Cursor c=db.rawQuery("SELECT * FROM ("+copiesQuery(db)+") ORDER BY revision DESC LIMIT 3",null)){
    while(c.moveToNext()){
     JSONObject item=new JSONObject().put("revision",c.getLong(0)).put("updatedAt",c.getLong(3));
     try{
      String raw=c.getString(1),sha=c.getString(2);
      if(!digest(raw).equals(sha))throw new Exception("checksum_mismatch");
      JSONObject b=BookValidator.parse(raw);
      item.put("valid",true).put("legs",b.getJSONArray("legs").length()).put("journal",b.getJSONArray("journal").length());
     }catch(Exception invalid){item.put("valid",false);}
     items.put(item);
    }
   }
   db.setTransactionSuccessful();
   return new JSONObject().put("ok",true).put("supported",true).put("revision",current).put("items",items);
  }finally{db.endTransaction();}
 }
 private JSONObject copyAt(SQLiteDatabase db,long selected)throws Exception{
  try(Cursor c=db.rawQuery("SELECT * FROM ("+copiesQuery(db)+") WHERE revision=? ORDER BY revision DESC LIMIT 1",new String[]{Long.toString(selected)})){
   if(!c.moveToFirst())throw new Exception("no_recovery_copy");
   String raw=c.getString(1),sha=c.getString(2);
   if(!digest(raw).equals(sha))throw new Exception("book_corrupted_recovery_available");
   return new JSONObject().put("ok",true).put("revision",selected).put("digest",sha).put("updatedAt",c.getLong(3)).put("book",BookValidator.parse(raw));
  }
 }
 synchronized JSONObject recoveryCopy(long selected,long expected)throws Exception{
  if(schemaAtOpen!=1)throw new Exception("recovery_scope_unsupported");
  SQLiteDatabase db=getReadableDatabase();db.beginTransaction();
  try{
   if(db.getVersion()!=1||currentRevision()!=expected||selected>=expected||selected<1)throw new Exception("revision_conflict_reload_required");
   JSONObject out=copyAt(db,selected);db.setTransactionSuccessful();return out;
  }finally{db.endTransaction();}
 }
 synchronized JSONObject restoreCopy(long selected,String reviewedDigest,long expected)throws Exception{
  if(schemaAtOpen!=1)throw new Exception("recovery_scope_unsupported");
  SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   if(db.getVersion()!=1||currentRevision()!=expected||selected>=expected||selected<1)throw new Exception("revision_conflict_reload_required");
   JSONObject snapshot=copyAt(db,selected);
   if(!snapshot.getString("digest").equals(reviewedDigest))throw new Exception("revision_conflict_reload_required");
   JSONObject valid=snapshot.getJSONObject("book");
   // Quarantine exact current bytes, even if unreadable. Retain a verified
   // current book as another recovery revision; never archive corrupt bytes
   // as a valid snapshot.
   db.execSQL("CREATE TABLE IF NOT EXISTS quarantine (id INTEGER PRIMARY KEY AUTOINCREMENT,revision INTEGER NOT NULL,payload TEXT NOT NULL,digest TEXT NOT NULL,updated_at INTEGER NOT NULL)");
   db.execSQL("INSERT INTO quarantine(revision,payload,digest,updated_at) SELECT revision,payload,digest,updated_at FROM book WHERE id=1");
   boolean currentValid=false;
   try{currentValid=!read(db,"book").isNull("book");}catch(Exception invalid){}
   if(currentValid){
    archiveCurrent(db);
    db.execSQL("INSERT OR REPLACE INTO recovery SELECT * FROM book WHERE id=1");
   }
   JSONObject risk=valid.optJSONObject("riskProfile");if(risk!=null){risk.put("confirmedAt",JSONObject.NULL);risk.put("confirmedBook",JSONObject.NULL);}
   long next=expected+1,now=System.currentTimeMillis();valid.put("revision",next);
   String encoded=valid.toString();ContentValues v=new ContentValues();
   v.put("id",1);v.put("revision",next);v.put("payload",encoded);v.put("digest",digest(encoded));v.put("updated_at",now);
   if(db.insertWithOnConflict("book",null,v,SQLiteDatabase.CONFLICT_REPLACE)==-1)throw new Exception("book_save_failed");
   db.setTransactionSuccessful();return new JSONObject().put("ok",true).put("revision",next).put("book",valid).put("updatedAt",now);
  }finally{db.endTransaction();}
 }
 boolean requiresReopen(Context context){return schemaAtOpen!=schemaOf(context);}
 synchronized long currentRevision(){try(Cursor c=getReadableDatabase().rawQuery("SELECT revision FROM book WHERE id=1",null)){return c.moveToFirst()?c.getLong(0):0;}catch(Exception e){return -1;}}
 synchronized JSONObject restorePrevious(long expected)throws Exception{
  // A legacy recovery row is not a complete Room recovery point.
  // Replacing its mirror can resurrect closed positions and discard later ledger entries.
  if(schemaAtOpen==2)throw new Exception("room_v2_recovery_requires_native_review");
  if(schemaAtOpen!=1)throw new Exception("database_unreadable_or_unsupported");
  SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{if(db.getVersion()!=schemaAtOpen)throw new Exception("revision_conflict_reload_required");long current=currentRevision();if(current<0||current!=expected)throw new Exception("revision_conflict_reload_required");JSONObject old=read(db,"recovery");if(old.isNull("book"))throw new Exception("no_recovery_copy");JSONObject valid=BookValidator.parse(old.getJSONObject("book").toString());
   db.execSQL("CREATE TABLE IF NOT EXISTS quarantine (id INTEGER PRIMARY KEY AUTOINCREMENT,revision INTEGER NOT NULL,payload TEXT NOT NULL,digest TEXT NOT NULL,updated_at INTEGER NOT NULL)");
   db.execSQL("INSERT INTO quarantine(revision,payload,digest,updated_at) SELECT revision,payload,digest,updated_at FROM book WHERE id=1");
   JSONObject risk=valid.optJSONObject("riskProfile");if(risk!=null){risk.put("confirmedAt",JSONObject.NULL);risk.put("confirmedBook",JSONObject.NULL);}
   long next=current+1,now=System.currentTimeMillis();valid.put("revision",next);String encoded=valid.toString();ContentValues v=new ContentValues();v.put("id",1);v.put("revision",next);v.put("payload",encoded);v.put("digest",digest(encoded));v.put("updated_at",now);if(db.insertWithOnConflict("book",null,v,SQLiteDatabase.CONFLICT_REPLACE)==-1)throw new Exception("book_save_failed");db.setTransactionSuccessful();return new JSONObject().put("ok",true).put("revision",next).put("book",valid).put("updatedAt",now);
  }finally{db.endTransaction();}
 }
 synchronized JSONObject cacheGet(String key)throws Exception{key(key);try(Cursor c=getReadableDatabase().query("cache",new String[]{"payload","digest","updated_at"},"key=?",new String[]{key},null,null,null)){if(!c.moveToFirst())return new JSONObject().put("ok",true).put("data",JSONObject.NULL);String p=c.getString(0);if(!digest(p).equals(c.getString(1)))throw new Exception("cache_corrupted");return new JSONObject().put("ok",true).put("data",new JSONObject(p)).put("storedAt",c.getLong(2)).put("cached",true);}}
 synchronized void cachePut(String key,String payload)throws Exception{key(key);if(payload==null||payload.getBytes(StandardCharsets.UTF_8).length>4000000)throw new Exception("cache_too_large");BookValidator.rejectCredentials(new JSONObject(payload),0);ContentValues v=new ContentValues();v.put("key",key);v.put("payload",payload);v.put("digest",digest(payload));v.put("updated_at",System.currentTimeMillis());if(getWritableDatabase().insertWithOnConflict("cache",null,v,SQLiteDatabase.CONFLICT_REPLACE)==-1)throw new Exception("cache_save_failed");}
 private void key(String k)throws Exception{if(k==null||!k.matches("(snapshot|research|health)(:[A-Za-z0-9_-]{1,40}){0,4}"))throw new Exception("invalid_cache_key");}
 private static String digest(String value)throws Exception{byte[] hash=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));StringBuilder s=new StringBuilder();for(byte b:hash)s.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return s.toString();}
}
