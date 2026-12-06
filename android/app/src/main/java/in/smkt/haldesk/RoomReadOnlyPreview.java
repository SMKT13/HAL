package in.smkt.haldesk;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HashSet;

/** Read-only preview of the Library 5.1.24 Room v2 sidecar; NEVER upgrades or mutates data. */
public final class RoomReadOnlyPreview {
    private RoomReadOnlyPreview() {}

    /** Returns null for legacy v1/new installs. Throws (fail-closed) for corrupt/unexpected v2. */
    public static JSONObject read(Context context) throws Exception {
        File file = context.getDatabasePath("haldesk_book.db");
        if (!file.exists()) return null;
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(),null,SQLiteDatabase.OPEN_READONLY,BookStore.PRESERVE_CORRUPT)) {
            int schema = db.getVersion();
            if (schema == 1) return null;
            if (schema != 2) throw new Exception("unsupported_database_schema");
            if (!table(db,"FoPositionEntity") || !table(db,"TradeLedgerEntity")) {
                throw new Exception("room_v2_missing_tables");
            }
            AtlasCompat.validateSchema(db);
            JSONObject book = null;
            if (table(db,"book")) {
                try(Cursor c=db.rawQuery("SELECT payload,digest FROM book WHERE id=1",null)) {
                    if (c.moveToFirst()) {
                        String raw=c.getString(0),digest=c.getString(1);
                        if (!hash(raw).equals(digest)) throw new Exception("book_corrupted_recovery_available");
                        book=BookValidator.parse(raw);
                    }
                }
            }
            HashSet<String> seen=new HashSet<>(),original=new HashSet<>();
            java.util.HashMap<String,JSONObject> originalById=new java.util.HashMap<>();
            if (book!=null) {
                JSONArray legs=book.getJSONArray("legs");
                for(int i=0;i<legs.length();i++){
                    JSONObject leg=legs.getJSONObject(i);
                    String id=leg.getString("id");
                    original.add(id);originalById.put(id,leg);
                }
            }
            JSONArray visible=new JSONArray();
            int nativeOnly=0, changed=0;
            try(Cursor c=db.rawQuery("SELECT id,payload FROM FoPositionEntity ORDER BY rowid",null)) {
                if(c.getCount()>1000)throw new Exception("room_v2_too_many_contracts");
                while(c.moveToNext()){
                    String id=c.getString(0);
                    JSONObject item=new JSONObject(c.getString(1));
                    if(id==null || id.isEmpty() || !seen.add(id) || !id.equals(item.optString("id",id))){
                        throw new Exception("room_v2_invalid_contract_id");
                    }
                    String type=item.optString("type"),side=item.optString("side","BUY");
                    if(!("FUT".equals(type)||"CE".equals(type)||"PE".equals(type)) ||
                       !("BUY".equals(side)||"SELL".equals(side)))throw new Exception("room_v2_invalid_contract");
                    LocalDate.parse(item.getString("expiry"));
                    double rawLots=item.getDouble("lots"),rawSize=item.getDouble("lotSize");
                    if(rawLots!=Math.rint(rawLots)||rawLots<1||rawLots>10000 ||
                       rawSize!=Math.rint(rawSize)||rawSize<1||rawSize>100000)throw new Exception("room_v2_invalid_contract");
                    int lots=(int)rawLots,size=(int)rawSize;
                    double entry=item.getDouble("entry");
                    if(lots<=0||size<=0||!Double.isFinite(entry)||entry<0 ||
                       ("FUT".equals(type)&&entry==0))throw new Exception("room_v2_invalid_contract");
                    JSONObject summary=new JSONObject()
                        .put("type",type).put("side",side).put("expiry",item.getString("expiry"))
                        .put("lots",lots).put("lotSize",size).put("entry",entry);
                    if(!"FUT".equals(type)){
                        double strike=item.getDouble("strike");
                        if(!Double.isFinite(strike)||strike<=0)throw new Exception("room_v2_invalid_contract");
                        summary.put("strike",strike);
                    }
                    visible.put(summary);
                    if(!original.contains(id))nativeOnly++;
                    else if(!sameContract(originalById.get(id),item))changed++;
                }
            }
            // Ledger is stored bookkeeping, not market-derived unrealised P&L.
            long ledgerCount=0,ledgerGross=0,ledgerFees=0;
            long legacyJournalCount=0,historyCount=0,openingCount=0,nativeLedgerCount=0;
            try(Cursor c=db.rawQuery("SELECT id,payload,gross,fees FROM TradeLedgerEntity",null)){
                if(c.getCount()>50000)throw new Exception("room_v2_ledger_too_large");
                while(c.moveToNext()){
                    String id=c.getString(0),payload=c.getString(1);
                    if(id==null||id.isEmpty()||payload==null || c.isNull(2)||c.isNull(3) ||
                       c.getType(2)!=Cursor.FIELD_TYPE_INTEGER || c.getType(3)!=Cursor.FIELD_TYPE_INTEGER)
                        throw new Exception("room_v2_invalid_ledger");
                    new JSONObject(payload);
                    long gross=c.getLong(2),fee=c.getLong(3);
                    if(fee<0)throw new Exception("room_v2_invalid_ledger_fees");
                    try {
                        ledgerGross=Math.addExact(ledgerGross,gross);
                        ledgerFees=Math.addExact(ledgerFees,fee);
                        ledgerCount=Math.addExact(ledgerCount,1L);
                    }catch(ArithmeticException overflow){throw new Exception("room_v2_ledger_overflow");}
                    if(id.equals("opening"))openingCount++;
                    else if(id.startsWith("journal/"))legacyJournalCount++;
                    else if(id.startsWith("history/"))historyCount++;
                    else nativeLedgerCount++;
                }
            }
            long ledgerNet;
            try{ledgerNet=Math.subtractExact(ledgerGross,ledgerFees);}
            catch(ArithmeticException overflow){throw new Exception("room_v2_ledger_overflow");}
            boolean reconciled=true;
            try {
                AtlasCompat.checkOriginalLedger(db,book);
                AtlasCompat.checkNativeExecutionEvidence(db,book);
            }
            catch (Exception conflict) { reconciled=false; }
            int legacyOnly=0;
            for(String id:original)if(!seen.contains(id))legacyOnly++;
            return new JSONObject().put("schema",2).put("legs",visible)
                .put("ledgerReconciled",reconciled).put("nativeOnly",nativeOnly).put("contractDifferences",changed).put("legacyOnly",legacyOnly)
                .put("ledgerRows",ledgerCount).put("ledgerGrossPaise",ledgerGross)
                .put("ledgerFeesPaise",ledgerFees).put("ledgerNetPaise",ledgerNet)
                .put("journalRows",legacyJournalCount).put("historyRows",historyCount)
                .put("openingRows",openingCount).put("nativeLedgerRows",nativeLedgerCount)
                .put("message",reconciled ? "Saved Room v2 contracts and ledger. Open the native tradebook for portfolio and recovery." : "Original or native execution ledger evidence requires review. Existing records are preserved; editing is withheld.");
        }
    }

    /**
     * Compare economic fields, not JSON key order or optional display metadata.
     * Side defaults to BUY for legacy long-futures and long-put books.
     */
    private static boolean sameContract(JSONObject a,JSONObject b) {
        if(a==null||b==null)return false;
        String type=a.optString("type","");
        if(!type.equals(b.optString("type","")))return false;
        if(!a.optString("expiry","").equals(b.optString("expiry","")))return false;
        if(!a.optString("side","BUY").equals(b.optString("side","BUY")))return false;
        if(a.optInt("lots",-1)!=b.optInt("lots",-2))return false;
        if(a.optInt("lotSize",-1)!=b.optInt("lotSize",-2))return false;
        if(!sameFinite(a,"entry",b))return false;
        return "FUT".equals(type)||sameFinite(a,"strike",b);
    }
    private static boolean sameFinite(JSONObject a,String field,JSONObject b) {
        if(!a.has(field)||!b.has(field))return false;
        double x=a.optDouble(field,Double.NaN), y=b.optDouble(field,Double.NaN);
        return Double.isFinite(x)&&Double.isFinite(y)&&Double.compare(x,y)==0;
    }

    private static boolean table(SQLiteDatabase db,String name) {
        try(Cursor c=db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",new String[]{name})){
            return c.moveToFirst();
        }
    }
    private static String hash(String raw)throws Exception {
        byte[] bytes=MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
        StringBuilder out=new StringBuilder(bytes.length*2);
        for(byte b:bytes)out.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        return out.toString();
    }
}
