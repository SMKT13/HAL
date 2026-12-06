package in.smkt.haldesk;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class RoomReadOnlyPreviewTest {
 private Context context;
 @Before public void setup(){context=RuntimeEnvironment.getApplication();context.deleteDatabase("haldesk_book.db");}
 private SQLiteDatabase fixture(boolean broken) throws Exception {
  SQLiteDatabase db=context.openOrCreateDatabase("haldesk_book.db",Context.MODE_PRIVATE,null);
  db.execSQL("CREATE TABLE book (id INTEGER PRIMARY KEY,revision INTEGER,payload TEXT,digest TEXT,updated_at INTEGER)");
  db.execSQL("CREATE TABLE FoPositionEntity (id TEXT NOT NULL PRIMARY KEY,payload TEXT NOT NULL)");
  db.execSQL("CREATE TABLE TradeLedgerEntity (id TEXT NOT NULL PRIMARY KEY,payload TEXT NOT NULL,gross INTEGER NOT NULL,fees INTEGER NOT NULL)");
  db.execSQL("CREATE TABLE PriceAlertEntity(id TEXT NOT NULL PRIMARY KEY,kind TEXT NOT NULL,threshold REAL NOT NULL,enabled INTEGER NOT NULL)");
  db.execSQL("CREATE TABLE CachedSnapshotEntity(id TEXT NOT NULL PRIMARY KEY,payload TEXT NOT NULL,at INTEGER NOT NULL)");
  db.execSQL("CREATE TABLE room_master_table(id INTEGER PRIMARY KEY,identity_hash TEXT)");
  db.execSQL("INSERT INTO room_master_table VALUES(42,'f53029bc4c6016b14152a2c56810b12d')");
  String book="{\"version\":4,\"legs\":[],\"journal\":[]}";
  byte[] digest=MessageDigest.getInstance("SHA-256").digest(book.getBytes(StandardCharsets.UTF_8));
  StringBuilder hash=new StringBuilder();for(byte b:digest)hash.append(String.format("%02x",b&255));
  db.execSQL("INSERT INTO book VALUES(1,1,?,?,123)",new Object[]{book,broken?"broken":hash.toString()});
  db.execSQL("INSERT INTO FoPositionEntity VALUES(?,?)",new Object[]{"native-put","{\"id\":\"native-put\",\"type\":\"PE\",\"side\":\"SELL\",\"expiry\":\"2026-12-29\",\"strike\":4500,\"lots\":1,\"lotSize\":150,\"entry\":55}"});
  db.execSQL("INSERT INTO TradeLedgerEntity VALUES(?,?,?,?)",new Object[]{"native-closed","{\"kind\":\"close\"}",1000L,15L});
  db.setVersion(2);
  return db;
 }
 @Test public void previewsNativePositionWithoutChangingVersionOrLedger() throws Exception {
  fixture(false).close();
  JSONObject view=RoomReadOnlyPreview.read(context);
  assertEquals(2,view.getInt("schema"));
  assertEquals(1,view.getInt("nativeOnly"));
  assertEquals(1,view.getLong("ledgerRows"));
  assertEquals(1000L,view.getLong("ledgerGrossPaise"));
  assertEquals(15L,view.getLong("ledgerFeesPaise"));
  assertEquals(985L,view.getLong("ledgerNetPaise"));
  assertEquals(1L,view.getLong("nativeLedgerRows"));
  assertEquals("SELL",view.getJSONArray("legs").getJSONObject(0).getString("side"));
  assertEquals("PE",view.getJSONArray("legs").getJSONObject(0).getString("type"));
  try(SQLiteDatabase db=SQLiteDatabase.openDatabase(context.getDatabasePath("haldesk_book.db").getPath(),null,SQLiteDatabase.OPEN_READONLY)) {
   assertEquals(2,db.getVersion());
   try(android.database.Cursor c=db.rawQuery("SELECT COUNT(*) FROM TradeLedgerEntity",null)){
    assertTrue(c.moveToFirst());assertEquals(1,c.getInt(0));
   }
  }
 }

 @Test public void nativeOnlySignedExecutionMismatchWithholdsEditingWithoutDeletingRows() throws Exception {
  try(SQLiteDatabase db=fixture(false)){
   db.execSQL("DELETE FROM TradeLedgerEntity");
   JSONObject leg=new JSONObject().put("id","native-put").put("type","PE").put("side","SELL")
     .put("expiry","2026-12-29").put("strike",4500).put("lots",1).put("lotSize",150).put("entry",55);
   JSONObject close=new JSONObject().put("id","execution").put("kind","close").put("date","2026-12-04")
     .put("leg",leg).put("exit",40).put("fees",15);
   db.execSQL("INSERT INTO TradeLedgerEntity VALUES(?,?,?,?)",new Object[]{"execution",close.toString(),225000L,1500L});
  }
  assertTrue(RoomReadOnlyPreview.read(context).getBoolean("ledgerReconciled"));
  try(SQLiteDatabase db=context.openOrCreateDatabase("haldesk_book.db",Context.MODE_PRIVATE,null)){
   db.execSQL("UPDATE TradeLedgerEntity SET gross=-225000 WHERE id='execution'");
  }
  JSONObject preview=RoomReadOnlyPreview.read(context);
  assertFalse(preview.getBoolean("ledgerReconciled"));
  assertEquals(1,preview.getLong("ledgerRows"));
  assertEquals(-225000L,preview.getLong("ledgerGrossPaise"));
  try(SQLiteDatabase db=context.openOrCreateDatabase("haldesk_book.db",Context.MODE_PRIVATE,null)){
   db.execSQL("UPDATE TradeLedgerEntity SET gross=225000 WHERE id='execution'");
   db.execSQL("INSERT INTO TradeLedgerEntity SELECT 'journal/execution',payload,gross,fees FROM TradeLedgerEntity WHERE id='execution'");
  }
  assertFalse(RoomReadOnlyPreview.read(context).getBoolean("ledgerReconciled"));
  assertEquals(2,RoomReadOnlyPreview.read(context).getLong("ledgerRows"));
 }
 @Test public void unmirroredNativeFeeMustMatchPayloadAndHaveNoTradingGross() throws Exception {
  try(SQLiteDatabase db=fixture(false)){
   JSONObject fee=new JSONObject().put("id","opening-fee").put("kind","fee").put("date","2026-12-04").put("amount",12.5);
   db.execSQL("INSERT INTO TradeLedgerEntity VALUES(?,?,?,?)",new Object[]{"journal/opening-fee",fee.toString(),0L,1250L});
  }
  assertTrue(RoomReadOnlyPreview.read(context).getBoolean("ledgerReconciled"));
  try(SQLiteDatabase db=context.openOrCreateDatabase("haldesk_book.db",Context.MODE_PRIVATE,null)){
   db.execSQL("UPDATE TradeLedgerEntity SET gross=1 WHERE id='journal/opening-fee'");
  }
  assertFalse(RoomReadOnlyPreview.read(context).getBoolean("ledgerReconciled"));
 }
 @Test public void nativeChangedAndMissingLegacyContractsFlagged() throws Exception {
  SQLiteDatabase db=fixture(false);
  // A valid original record not in Room indicates a discrepancy requiring reconciliation.
  String legacy="{\"version\":4,\"legs\":[{\"id\":\"legacy-future\",\"type\":\"FUT\",\"expiry\":\"2026-12-29\",\"lots\":1,\"lotSize\":150,\"entry\":4900}],\"journal\":[]}";
  byte[] bytes=MessageDigest.getInstance("SHA-256").digest(legacy.getBytes(StandardCharsets.UTF_8));
  StringBuilder digest=new StringBuilder();
  for(byte b:bytes)digest.append(String.format("%02x",b&255));
  db.execSQL("UPDATE book SET payload=?,digest=? WHERE id=1",new Object[]{legacy,digest.toString()});
  db.close();
  JSONObject result=RoomReadOnlyPreview.read(context);
  assertEquals(1,result.getInt("nativeOnly"));
  assertEquals(0,result.getInt("contractDifferences"));
  assertEquals(1,result.getInt("legacyOnly"));
 }
 @Test public void modifiedMatchingRoomContractIsExplicitlyCounted() throws Exception {
  SQLiteDatabase db=fixture(false);
  String legacy="{\"version\":4,\"legs\":[{\"id\":\"native-put\",\"type\":\"PE\",\"expiry\":\"2026-12-29\",\"lots\":1,\"lotSize\":150,\"entry\":55,\"strike\":4500}],\"journal\":[]}";
  byte[] bytes=MessageDigest.getInstance("SHA-256").digest(legacy.getBytes(StandardCharsets.UTF_8));
  StringBuilder digest=new StringBuilder();
  for(byte b:bytes)digest.append(String.format("%02x",b&255));
  db.execSQL("UPDATE book SET payload=?,digest=? WHERE id=1",new Object[]{legacy,digest.toString()});
  db.close();
  JSONObject result=RoomReadOnlyPreview.read(context);
  assertEquals(0,result.getInt("nativeOnly"));
  assertEquals(1,result.getInt("contractDifferences"));
  assertEquals(0,result.getInt("legacyOnly"));
 }
 @Test public void invalidLedgerFeesFailClosed() throws Exception {
  SQLiteDatabase db=fixture(false);
  db.execSQL("UPDATE TradeLedgerEntity SET fees=-1");
  db.close();
  try{RoomReadOnlyPreview.read(context);fail("Negative saved fees must be rejected");}
  catch(Exception expected){assertEquals("room_v2_invalid_ledger_fees",expected.getMessage());}
 }
 @Test public void ledgerAmountsCannotOverflowSilently() throws Exception {
  SQLiteDatabase db=fixture(false);
  db.execSQL("UPDATE TradeLedgerEntity SET gross=?",new Object[]{Long.MAX_VALUE});
  db.execSQL("INSERT INTO TradeLedgerEntity VALUES(?,?,?,?)",new Object[]{"extra","{\"kind\":\"close\"}",3L,0L});
  db.close();
  try{RoomReadOnlyPreview.read(context);fail("Overflow must block summaries");}
  catch(Exception expected){assertEquals("room_v2_ledger_overflow",expected.getMessage());}
 }
 @Test public void corruptBookCannotBeSilentlyPreviewed() throws Exception {
  fixture(true).close();
  try{RoomReadOnlyPreview.read(context);fail("Corrupt saved book must be blocked");}
  catch(Exception expected){assertEquals("book_corrupted_recovery_available",expected.getMessage());}
 }
 @Test public void legacyV1IsHandledByExistingBookStore() throws Exception {
  SQLiteDatabase db=context.openOrCreateDatabase("haldesk_book.db",Context.MODE_PRIVATE,null);db.setVersion(1);db.close();
  assertNull(RoomReadOnlyPreview.read(context));
 }

 @Test public void nativeArchivePreservesShortAndExactPaiseWithoutRewritingRows()throws Exception{
  try(SQLiteDatabase db=fixture(false)){
   db.execSQL("UPDATE TradeLedgerEntity SET gross=?",new Object[]{9007199254740993L});
   db.execSQL("INSERT INTO PriceAlertEntity VALUES('a','above',5000,1)");
   db.execSQL("INSERT INTO CachedSnapshotEntity VALUES(?,?,?)",new Object[]{"closed/NSE_FO|123","{}",9007199254740993L});
   db.execSQL("INSERT INTO CachedSnapshotEntity VALUES(?,?,?)",new Object[]{"recovery-goals","{\"startingLoss\":123}",123L});
   db.execSQL("INSERT INTO CachedSnapshotEntity VALUES(?,?,?)",new Object[]{"spot","{\"price\":999}",124L});
   db.beginTransaction();
   try{
    JSONObject a=RoomNativeArchive.read(db);
    assertEquals(2,a.getInt("roomSchema"));
    assertEquals(3,a.getInt("schema"));
    assertEquals(2,a.getJSONArray("controls").length());
    JSONObject closed=a.getJSONArray("controls").getJSONObject(0);
    assertEquals("closed/NSE_FO|123",closed.getString("id"));
    assertEquals("9007199254740993",closed.getString("at"));
    assertEquals("{}",closed.getString("payload"));
    assertEquals("recovery-goals",a.getJSONArray("controls").getJSONObject(1).getString("id"));
    assertEquals("SELL",new JSONObject(a.getJSONArray("positions").getJSONObject(0).getString("payload")).getString("side"));
    assertEquals("9007199254740993",a.getJSONArray("ledger").getJSONObject(0).getString("grossPaise"));
    assertEquals("15",a.getJSONArray("ledger").getJSONObject(0).getString("feesPaise"));
    assertTrue(a.getJSONArray("alerts").getJSONObject(0).getBoolean("enabled"));
    assertFalse(a.has("cache"));assertFalse(a.has("book"));
    db.setTransactionSuccessful();
   }finally{db.endTransaction();}
   assertEquals(2,db.getVersion());
   try(android.database.Cursor c=db.rawQuery("SELECT gross FROM TradeLedgerEntity",null)){assertTrue(c.moveToFirst());assertEquals(9007199254740993L,c.getLong(0));}
  }
 }
 @Test public void nativeArchiveRejectsCredentialFieldsAndNegativeFees()throws Exception{
  try(SQLiteDatabase db=fixture(false)){
   db.execSQL("UPDATE TradeLedgerEntity SET fees=-1");
   db.beginTransaction();
   try{assertThrows(Exception.class,()->RoomNativeArchive.read(db));}finally{db.endTransaction();}
   db.execSQL("UPDATE TradeLedgerEntity SET fees=0,payload=?",new Object[]{new JSONObject().put("apiKey","synthetic").toString()});
   db.beginTransaction();
   try{assertThrows(Exception.class,()->RoomNativeArchive.read(db));}finally{db.endTransaction();}
  }
 }
 @Test public void nativeArchiveRejectsInvalidControlInsteadOfDroppingIt()throws Exception{
  try(SQLiteDatabase db=fixture(false)){
   db.execSQL("INSERT INTO CachedSnapshotEntity VALUES(?,?,?)",new Object[]{"closed/invalid","{}",1L});
   db.beginTransaction();
   try{assertThrows(Exception.class,()->RoomNativeArchive.read(db));}finally{db.endTransaction();}
   db.execSQL("DELETE FROM CachedSnapshotEntity WHERE id='closed/invalid'");
   db.execSQL("INSERT INTO CachedSnapshotEntity VALUES(?,?,?)",new Object[]{"recovery-goals","{\"apiKey\":\"synthetic\"}",1L});
   db.beginTransaction();
   try{assertThrows(Exception.class,()->RoomNativeArchive.read(db));}finally{db.endTransaction();}
  }
 }

 @Test public void archiveReviewSeparatesMissingChangedIdenticalAndLocalOnlyRows()throws Exception{
  try(SQLiteDatabase db=fixture(false)){
   db.beginTransaction();
   try{
    JSONObject current=RoomNativeArchive.read(db);
    JSONObject backup=new JSONObject(current.toString());
    backup.getJSONArray("ledger").getJSONObject(0).put("grossPaise","9007199254740993");
    backup.getJSONArray("positions").put(new JSONObject().put("id","older").put("payload",new JSONObject(backup.getJSONArray("positions").getJSONObject(0).getString("payload")).put("id","older").toString()));
    db.execSQL("INSERT INTO PriceAlertEntity VALUES('local','above',5000,1)");
    JSONObject updated=RoomNativeArchive.read(db);
    JSONObject result=RoomArchiveReview.compare(backup.toString(),updated);
    assertEquals(1,result.getLong("conflicts"));
    assertEquals(1,result.getLong("archiveOnly"));
    assertEquals(1,result.getLong("localOnly"));
    assertEquals(1,result.getJSONObject("groups").getJSONObject("positions").getInt("identical"));
    assertEquals(0,result.getInt("writes"));
    assertEquals(1000L,Long.parseLong(RoomNativeArchive.read(db).getJSONArray("ledger").getJSONObject(0).getString("grossPaise")));
    db.setTransactionSuccessful();
   }finally{db.endTransaction();}
  }
 }
 @Test public void archiveReviewRejectsMalformedRowsAndNeverTreatsOldControlsAsMissing()throws Exception{
  try(SQLiteDatabase db=fixture(false)){
   db.execSQL("INSERT INTO CachedSnapshotEntity VALUES(?,?,?)",new Object[]{"closed/NSE_FO|123","{}",1L});
   db.beginTransaction();
   try{
    JSONObject current=RoomNativeArchive.read(db),older=new JSONObject(current.toString());
    older.put("schema",1);older.remove("controls");older.remove("legacySource");
    JSONObject review=RoomArchiveReview.compare(older.toString(),current);
    assertFalse(review.getBoolean("controlsCovered"));
    assertEquals(0,review.getLong("localOnly"));
    JSONObject bad=new JSONObject(current.toString());
    bad.getJSONArray("ledger").getJSONObject(0).put("grossPaise",9007199254740993L);
    assertThrows(Exception.class,()->RoomArchiveReview.compare(bad.toString(),current));
    bad.getJSONArray("ledger").getJSONObject(0).put("grossPaise","1000");
    bad.getJSONArray("positions").put(bad.getJSONArray("positions").getJSONObject(0));
    assertThrows(Exception.class,()->RoomArchiveReview.compare(bad.toString(),current));
   }finally{db.endTransaction();}
  }
 }

 @Test public void isolatedArchiveRehearsalRetainsExactRowsAndNeverTouchesSource()throws Exception{
  try(SQLiteDatabase db=fixture(false)){
   db.execSQL("UPDATE TradeLedgerEntity SET gross=?",new Object[]{9007199254740993L});
   db.execSQL("INSERT INTO PriceAlertEntity VALUES('a','above',5000,1)");
   db.execSQL("INSERT INTO CachedSnapshotEntity VALUES(?,?,?)",new Object[]{"closed/NSE_FO|123","{}",9007199254740993L});
   db.beginTransaction();
   try{
    JSONObject archive=RoomNativeArchive.read(db);
    JSONObject result=RoomArchiveRehearsal.rehearse(archive.toString());
    assertTrue(result.getBoolean("ok"));
    assertEquals(1,result.getInt("positions"));
    assertEquals(1,result.getInt("ledger"));
    assertEquals(1,result.getInt("alerts"));
    assertEquals(1,result.getInt("controls"));
    assertEquals(0,result.getInt("deviceWrites"));
    assertFalse(result.getBoolean("liveRestoreAuthorized"));
    assertEquals(1,result.getJSONObject("groups").getJSONObject("ledger").getInt("identical"));
    JSONObject older=new JSONObject(archive.toString());older.put("schema",1);older.remove("controls");older.remove("legacySource");
    assertFalse(RoomArchiveRehearsal.rehearse(older.toString()).getBoolean("controlsCovered"));
    JSONObject invalid=new JSONObject(archive.toString());invalid.getJSONArray("ledger").getJSONObject(0).put("feesPaise","-1");
    assertThrows(Exception.class,()->RoomArchiveRehearsal.rehearse(invalid.toString()));
    JSONObject after=RoomNativeArchive.read(db);
    assertEquals(0,RoomArchiveReview.compare(archive.toString(),after).getLong("conflicts"));
    assertEquals("9007199254740993",after.getJSONArray("ledger").getJSONObject(0).getString("grossPaise"));
    db.setTransactionSuccessful();
   }finally{db.endTransaction();}
  }
 }

 private String sampleEnvelope(int sequence)throws Exception{
  byte[] bytes=new byte[32];bytes[0]=(byte)sequence;
  return new JSONObject().put("format","HAL Atlas encrypted Room archive").put("version",1)
   .put("salt",android.util.Base64.encodeToString(new byte[16],android.util.Base64.NO_WRAP))
   .put("iv",android.util.Base64.encodeToString(new byte[12],android.util.Base64.NO_WRAP))
   .put("ciphertext",android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP)).toString();
 }
 @Test public void encryptedCopiesRotateAtomicallyAndPreserveTradingRows()throws Exception{
  try(SQLiteDatabase db=fixture(false)){
   db.beginTransaction();
   try{
    JSONObject before=RoomNativeArchive.read(db);
    assertEquals(0,RoomEncryptedCopies.list(db).getJSONArray("items").length());
    for(int i=1;i<=4;i++)RoomEncryptedCopies.save(db,sampleEnvelope(i));
    org.json.JSONArray copies=RoomEncryptedCopies.list(db).getJSONArray("items");
    assertEquals(3,copies.length());
    assertEquals("4",copies.getJSONObject(0).getString("id"));
    assertEquals("2",copies.getJSONObject(2).getString("id"));
    assertEquals(new JSONObject(sampleEnvelope(4)).getString("ciphertext"),RoomEncryptedCopies.read(db,"4").getJSONObject("envelope").getString("ciphertext"));
    assertThrows(Exception.class,()->RoomEncryptedCopies.read(db,"1"));
    assertThrows(Exception.class,()->RoomEncryptedCopies.save(db,"{\"plaintext\":\"private\"}"));
    assertEquals(3,RoomEncryptedCopies.list(db).getJSONArray("items").length());
    db.execSQL("UPDATE atlas_room_encrypted_copies SET digest='broken' WHERE id=4");
    assertFalse(RoomEncryptedCopies.list(db).getJSONArray("items").getJSONObject(0).getBoolean("valid"));
    assertThrows(Exception.class,()->RoomEncryptedCopies.read(db,"4"));
    assertEquals(0,RoomArchiveReview.compare(before.toString(),RoomNativeArchive.read(db)).getLong("conflicts"));
    db.setTransactionSuccessful();
   }finally{db.endTransaction();}
  }
 }

 @Test public void automaticSnapshotsAuthenticateRotateAndRollbackWithMutation()throws Exception{
  try(SQLiteDatabase db=fixture(false)){
   javax.crypto.KeyGenerator generator=javax.crypto.KeyGenerator.getInstance("AES");generator.init(256);
   javax.crypto.SecretKey key=generator.generateKey(),wrong=generator.generateKey();
   RoomAutoCopies.Store storage=RoomAutoCopies.store(db);
   db.beginTransaction();
   try{
    for(int i=0;i<4;i++)RoomAutoCopies.capture(storage,RoomNativeArchive.read(db),key);
    assertEquals(3,RoomAutoCopies.items(storage).length());
    assertThrows(Exception.class,()->RoomAutoCopies.read(storage,"1",key));
    assertThrows(Exception.class,()->RoomAutoCopies.read(storage,"4",wrong));
    String raw=RoomAutoCopies.read(storage,"4",key);
    assertEquals(0L,RoomArchiveReview.compare(raw,RoomNativeArchive.read(db)).getLong("conflicts"));
    db.setTransactionSuccessful();
   }finally{db.endTransaction();}
   db.beginTransaction();
   try{
    RoomAutoCopies.capture(storage,RoomNativeArchive.read(db),key);
    db.execSQL("DELETE FROM FoPositionEntity");
    // No setTransactionSuccessful: simulated failed edit rolls back both.
   }finally{db.endTransaction();}
   db.beginTransaction();
   try{
    assertEquals("4",RoomAutoCopies.items(storage).getJSONObject(0).getString("id"));
    assertEquals("2",RoomAutoCopies.items(storage).getJSONObject(2).getString("id"));
    assertEquals(1,RoomNativeArchive.read(db).getJSONArray("positions").length());
    db.execSQL("UPDATE atlas_room_auto_copies SET ciphertext=zeroblob(32) WHERE id=4");
    assertThrows(Exception.class,()->RoomAutoCopies.read(storage,"4",key));
   }finally{db.endTransaction();}
  }
 }

 @Test public void combinedArchiveReconstructsOriginalLegacySourceAndDistinguishesOlderCopies()throws Exception{
  try(SQLiteDatabase db=fixture(false)){
   db.execSQL("CREATE TABLE recovery(id INTEGER PRIMARY KEY,revision INTEGER,payload TEXT,digest TEXT,updated_at INTEGER)");
   db.execSQL("INSERT INTO recovery SELECT id,revision,payload,digest,updated_at FROM book");
   db.execSQL("INSERT INTO CachedSnapshotEntity SELECT 'atlas-original',payload,updated_at FROM book");
   db.beginTransaction();
   try{
    JSONObject a=RoomNativeArchive.read(db);
    JSONObject source=a.getJSONObject("legacySource");
    assertTrue(source.getJSONObject("book").getBoolean("tablePresent"));
    assertEquals("1",source.getJSONObject("book").getJSONObject("row").getString("revision"));
    assertEquals(source.getJSONObject("book").getJSONObject("row").getString("payload"),source.getJSONObject("migrationSource").getString("payload"));
    JSONObject result=RoomArchiveRehearsal.rehearse(a.toString());
    assertTrue(result.getBoolean("legacyCovered"));assertTrue(result.getBoolean("legacyExact"));
    JSONObject older=new JSONObject(a.toString());older.put("schema",2);older.remove("legacySource");
    assertFalse(RoomArchiveRehearsal.rehearse(older.toString()).getBoolean("legacyCovered"));
    db.execSQL("UPDATE book SET revision=2 WHERE id=1");
    JSONObject diff=RoomArchiveReview.compare(a.toString(),RoomNativeArchive.read(db));
    assertFalse(diff.getBoolean("legacyExact"));assertEquals(1L,diff.getLong("conflicts"));
    db.execSQL("UPDATE recovery SET digest='invalid'");
    assertThrows(Exception.class,()->RoomNativeArchive.read(db));
   }finally{db.endTransaction();}
  }
 }

 @Test public void emptyRestoreInsertsExactArchiveAndRejectsPopulatedDestination()throws Exception{
  try(SQLiteDatabase db=fixture(false)){
   db.beginTransaction();
   try{
    JSONObject source=RoomNativeArchive.read(db);
    assertFalse(RoomEmptyRestore.eligible(db,source,source));
    db.execSQL("DELETE FROM FoPositionEntity");db.execSQL("DELETE FROM TradeLedgerEntity");db.execSQL("DELETE FROM book");
    JSONObject target=RoomNativeArchive.read(db);
    assertTrue(RoomEmptyRestore.eligible(db,source,target));
    JSONObject result=RoomEmptyRestore.apply(db,source.toString(),target);
    assertTrue(result.getBoolean("restored"));
    assertEquals(0L,RoomArchiveReview.compare(source.toString(),RoomNativeArchive.read(db)).getLong("conflicts"));
    assertThrows(Exception.class,()->RoomEmptyRestore.apply(db,source.toString(),target));
    db.setTransactionSuccessful();
   }finally{db.endTransaction();}
  }
 }
 @Test public void emptyRestoreFailureRollsBackInsertedRowsAndBlocksHistoricalDestination()throws Exception{
  try(SQLiteDatabase db=fixture(false)){
   db.beginTransaction();
   JSONObject source;
   try{
    source=RoomNativeArchive.read(db);
    db.execSQL("DELETE FROM FoPositionEntity");db.execSQL("DELETE FROM TradeLedgerEntity");db.execSQL("DELETE FROM book");
    db.setTransactionSuccessful();
   }finally{db.endTransaction();}
   db.beginTransaction();
   try{
    JSONObject target=RoomNativeArchive.read(db);
    JSONObject broken=new JSONObject(source.toString());
    broken.getJSONArray("ledger").put(new JSONObject().put("id","overflow").put("payload","{}").put("grossPaise",Long.toString(Long.MAX_VALUE)).put("feesPaise","0"));
    assertThrows(Exception.class,()->RoomEmptyRestore.apply(db,broken.toString(),target));
    // caller intentionally leaves transaction unsuccessful.
   }finally{db.endTransaction();}
   db.beginTransaction();
   try{
    JSONObject target=RoomNativeArchive.read(db);
    assertEquals(0,target.getJSONArray("positions").length());
    assertEquals(0,target.getJSONArray("ledger").length());
    assertTrue(target.getJSONObject("legacySource").getJSONObject("book").isNull("row"));
    db.execSQL("CREATE TABLE quarantine(id INTEGER)");db.execSQL("INSERT INTO quarantine VALUES(1)");
    assertFalse(RoomEmptyRestore.eligible(db,source,RoomNativeArchive.read(db)));
   }finally{db.endTransaction();}
  }
 }

 @Test public void emptyRestoreApprovalIsSingleUseAndCannotSurviveCancellationOrChangedTarget()throws Exception{
  String raw;
  try(SQLiteDatabase db=fixture(false)){
   db.beginTransaction();
   try{
    raw=RoomNativeArchive.read(db).toString();
    db.execSQL("DELETE FROM FoPositionEntity");db.execSQL("DELETE FROM TradeLedgerEntity");db.execSQL("DELETE FROM book");
    db.setTransactionSuccessful();
   }finally{db.endTransaction();}
  }
  try(BookStore store=new BookStore(context)){
   JSONObject first=store.reviewNativeArchive(raw);
   assertTrue(first.getBoolean("emptyRestoreEligible"));
   String cancelled=first.getString("restoreTicket");
   store.clearRestoreReview();
   assertThrows(Exception.class,()->store.restoreEmptyRoom(cancelled));
   String stale=store.reviewNativeArchive(raw).getString("restoreTicket");
   store.getWritableDatabase().execSQL("INSERT INTO PriceAlertEntity VALUES('new','above',5000,1)");
   assertThrows(Exception.class,()->store.restoreEmptyRoom(stale));
   assertEquals(1,store.nativeArchive().getJSONObject("archive").getJSONArray("alerts").length());
   store.getWritableDatabase().execSQL("DELETE FROM PriceAlertEntity WHERE id='new'");
   String approved=store.reviewNativeArchive(raw).getString("restoreTicket");
   assertTrue(store.restoreEmptyRoom(approved).getBoolean("restored"));
   assertThrows(Exception.class,()->store.restoreEmptyRoom(approved));
   assertFalse(store.reviewNativeArchive(raw).getBoolean("emptyRestoreEligible"));
  }
 }
 @Test public void schemaThreeRehearsalRejectsInvalidAccountingBeforeOfferingRestore()throws Exception{
  try(SQLiteDatabase db=fixture(false)){
   db.beginTransaction();
   try{
    JSONObject archive=RoomNativeArchive.read(db);
    archive.getJSONArray("ledger").put(new JSONObject().put("id","overflow").put("payload","{}").put("grossPaise",Long.toString(Long.MAX_VALUE)).put("feesPaise","0"));
    assertThrows(Exception.class,()->RoomArchiveRehearsal.rehearse(archive.toString()));
    assertEquals(1,RoomNativeArchive.read(db).getJSONArray("ledger").length());
   }finally{db.endTransaction();}
  }
 }

 @Test public void populatedRestoreRetainsAuthenticatedPriorStateAndUnrelatedCache()throws Exception{
  try(SQLiteDatabase db=fixture(false)){
   javax.crypto.KeyGenerator generator=javax.crypto.KeyGenerator.getInstance("AES");generator.init(256);
   javax.crypto.SecretKey key=generator.generateKey();
   String goal=new JSONObject().put("goalSchema",1).put("startingLoss",43900).put("months",12).put("capital",100000).put("dailyCap",5000).put("tradeCap",2500).put("openingRows",new org.json.JSONArray()).toString();
   db.beginTransaction();
   try{
    db.execSQL("INSERT INTO CachedSnapshotEntity VALUES('recovery-goals',?,1)",new Object[]{goal});
    JSONObject source=RoomNativeArchive.read(db);
    db.execSQL("INSERT INTO TradeLedgerEntity VALUES('later','{}',2000,50)");
    db.execSQL("INSERT INTO CachedSnapshotEntity VALUES('unrelated','{}',2)");
    JSONObject target=RoomNativeArchive.read(db);
    assertTrue(RoomPopulatedRestore.eligible(db,source,target));
    assertThrows(Exception.class,()->RoomPopulatedRestore.apply(db,source.toString(),target,key,"wrong"));
    assertEquals(2,RoomNativeArchive.read(db).getJSONArray("ledger").length());
    assertTrue(RoomPopulatedRestore.apply(db,source.toString(),target,key,"RESTORE SNAPSHOT").getBoolean("restored"));
    assertEquals(0L,RoomArchiveReview.compare(source.toString(),RoomNativeArchive.read(db)).getLong("conflicts"));
    String preserved=RoomAutoCopies.read(RoomAutoCopies.store(db),"1",key);
    assertEquals(0L,RoomArchiveReview.compare(preserved,target).getLong("conflicts"));
    assertEquals(2,new JSONObject(preserved).getJSONArray("ledger").length());
    try(Cursor c=db.rawQuery("SELECT COUNT(*) FROM CachedSnapshotEntity WHERE id='unrelated'",null)){assertTrue(c.moveToFirst());assertEquals(1,c.getInt(0));}
    assertThrows(Exception.class,()->RoomPopulatedRestore.apply(db,source.toString(),target,key,"RESTORE SNAPSHOT"));
    db.setTransactionSuccessful();
   }finally{db.endTransaction();}
  }
 }
 @Test public void populatedRestoreCannotUseOldGoalOrLoseCurrentBookOnFailure()throws Exception{
  try(SQLiteDatabase db=fixture(false)){
   javax.crypto.KeyGenerator generator=javax.crypto.KeyGenerator.getInstance("AES");generator.init(256);
   javax.crypto.SecretKey key=generator.generateKey();
   String goal=new JSONObject().put("goalSchema",1).put("startingLoss",43900).put("months",12).put("capital",100000).put("dailyCap",5000).put("tradeCap",2500).put("openingRows",new org.json.JSONArray()).toString();
   JSONObject source,target;
   db.beginTransaction();
   try{
    JSONObject old=RoomNativeArchive.read(db);
    db.execSQL("INSERT INTO CachedSnapshotEntity VALUES('recovery-goals',?,1)",new Object[]{goal});
    source=RoomNativeArchive.read(db);
    db.execSQL("INSERT INTO TradeLedgerEntity VALUES('later','{}',2000,50)");
    target=RoomNativeArchive.read(db);
    assertFalse(RoomPopulatedRestore.eligible(db,old,target));
    db.setTransactionSuccessful();
   }finally{db.endTransaction();}
   db.beginTransaction();
   try{
    JSONObject bad=new JSONObject(source.toString());
    bad.getJSONArray("ledger").put(new JSONObject().put("id","overflow").put("payload","{}").put("grossPaise",Long.toString(Long.MAX_VALUE)).put("feesPaise","0"));
    assertThrows(Exception.class,()->RoomPopulatedRestore.apply(db,bad.toString(),target,key,"RESTORE SNAPSHOT"));
   }finally{db.endTransaction();}
   db.beginTransaction();
   try{
    assertEquals(2,RoomNativeArchive.read(db).getJSONArray("ledger").length());
    assertEquals(0,RoomAutoCopies.items(RoomAutoCopies.store(db)).length());
   }finally{db.endTransaction();}
  }
 }

}
