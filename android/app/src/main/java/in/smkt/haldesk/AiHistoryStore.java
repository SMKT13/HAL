package in.smkt.haldesk;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.time.Instant;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONArray;
import org.json.JSONObject;

/** Separate encrypted, no-plaintext AI history. Never touches the Room/legacy tradebook. */
final class AiHistoryStore {
    private static final String PREFS="hal_atlas_ai_history_private_v1";
    private static final String ALIAS="hal-atlas-ai-history-v1";
    private static final String DATA="history";
    // Both MainActivity and the Compose gateway instantiate this store.
    // Serialise read-prune-write transactions across those instances.
    private static final Object HISTORY_LOCK=new Object();
    interface KeySource {
        SecretKey get(boolean create) throws Exception;
    }
    private final KeySource keys;
    private final SharedPreferences preferences;
    AiHistoryStore(Context context) {
        this(context, AiHistoryStore::androidKey);
    }
    AiHistoryStore(Context context, KeySource keys) {
        this.preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.keys = keys;
    }
    private static SecretKey androidKey(boolean create)throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(store.containsAlias(ALIAS))return (SecretKey)store.getKey(ALIAS,null);
        if(!create)throw new Exception("History encryption key unavailable. Existing records were not erased.");
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }
    private JSONObject loadRaw()throws Exception {
        String raw=preferences.getString(DATA,"");
        if(raw.isEmpty())return AiHistoryRetention.empty();
        String[] parts=raw.split(":",2);if(parts.length!=2)throw new Exception("AI history ciphertext is damaged; no records were erased.");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,keys.get(false),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));
        cipher.updateAAD(DATA.getBytes(StandardCharsets.UTF_8));
        byte[] plain=cipher.doFinal(Base64.decode(parts[1],Base64.NO_WRAP));
        if(plain.length>524288)throw new Exception("AI history exceeds supported size; no records were erased.");
        return new JSONObject(new String(plain,StandardCharsets.UTF_8));
    }
    private void write(JSONObject doc)throws Exception {
        byte[] plain=doc.toString().getBytes(StandardCharsets.UTF_8);
        if(plain.length>524288)throw new Exception("AI history storage is full. Unpin or delete older reports.");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,keys.get(true));
        cipher.updateAAD(DATA.getBytes(StandardCharsets.UTF_8));
        String encoded=Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)+":"+
                Base64.encodeToString(cipher.doFinal(plain),Base64.NO_WRAP);
        if(!preferences.edit().putString(DATA,encoded).commit())throw new Exception("AI history could not be saved.");
    }
    synchronized JSONObject list()throws Exception { synchronized(HISTORY_LOCK){
        JSONObject original=loadRaw(),current=AiHistoryRetention.prune(original,System.currentTimeMillis());
        if(current.getJSONArray("items").length()!=original.getJSONArray("items").length())write(current);
        return current;
    }}
    synchronized JSONObject context(String threadId,String currentRevision,boolean allowPortfolio)throws Exception { synchronized(HISTORY_LOCK){
        JSONObject valid=AiHistoryRetention.prune(loadRaw(),System.currentTimeMillis());
        return AiConversationContext.select(valid,threadId,currentRevision,allowPortfolio);
    }}
    synchronized void save(String id,String threadId,String question,String mode,JSONObject result,JSONObject evidence)throws Exception { synchronized(HISTORY_LOCK){
        if(threadId==null||!threadId.matches("[A-Za-z0-9_-]{1,80}"))
            throw new Exception("Invalid AI conversation identifier.");
        if(id==null||!id.matches("[A-Za-z0-9_-]{1,80}")||question==null||question.length()>2000)
            throw new Exception("Invalid AI history item.");
        String reply=result.optString("reply","");
        if(reply.length()>24000)throw new Exception("AI history answer exceeds the storage limit.");
        String now=Instant.now().toString();
        JSONObject item=new JSONObject().put("id",id).put("conversationId",threadId).put("createdAt",now).put("updatedAt",now)
            .put("question",question).put("mode",mode).put("reply",reply)
            .put("source",result.optString("source","")).put("generatedAt",result.opt("generatedAt"))
            .put("bookRevision",evidence.opt("bookRevision")).put("portfolioIncluded",evidence.optBoolean("portfolioIncluded",false))
            .put("evidenceDigest",AiPolicy.evidenceDigest(evidence)).put("dataAsOf",evidence.opt("quoteAsOf"))
            .put("pinned",false);
        JSONObject structured=result.optJSONObject("structured");
        if(structured!=null && structured.toString().length()<=16000)
            item.put("structured",structured);
        JSONObject usage=result.optJSONObject("usage");
        if(usage!=null)item.put("usage",AiUsageMetrics.fromProvider(usage));
        JSONArray agents=result.optJSONArray("agents");if(agents!=null){
            JSONArray safe=new JSONArray();
            for(int i=0;i<Math.min(6,agents.length());i++){
                JSONObject agent=agents.optJSONObject(i);if(agent!=null)
                    safe.put(new JSONObject().put("role",agent.optString("role","")).put("reply",agent.optString("reply","").substring(0,Math.min(1600,agent.optString("reply","").length()))));
            }
            item.put("agents",safe);
        }
        write(AiHistoryRetention.upsert(loadRaw(),item,System.currentTimeMillis()));
    }}
    /** Local deterministic answers share encrypted retention, never provider context. */
    synchronized void saveLocal(String id,String threadId,String question,String reply)throws Exception {
        if(id==null||!id.startsWith("local-")||threadId==null||!threadId.startsWith("local-")
                ||question==null||question.trim().isEmpty()||reply==null||reply.trim().isEmpty())
            throw new Exception("Invalid local conversation.");
        save(id,threadId,question,"local",new JSONObject().put("reply",reply)
            .put("source","On device").put("generatedAt",Instant.now().toString()),
            new JSONObject().put("portfolioIncluded",true));
    }
    // Explicit archive review and merge. Existing IDs are never overwritten.
    // Bind both the archive bytes and existing encrypted state to the review.
    private String archiveTicket(String raw)throws Exception {
        java.security.MessageDigest md=java.security.MessageDigest.getInstance("SHA-256");
        md.update(preferences.getString(DATA,"").getBytes(StandardCharsets.UTF_8));
        md.update((byte)0);
        byte[] bytes=md.digest(raw.getBytes(StandardCharsets.UTF_8));
        StringBuilder out=new StringBuilder();
        for(byte b:bytes)out.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        return out.toString();
    }
    private JSONObject archivePlan(String raw)throws Exception {
        if(raw==null||raw.getBytes(StandardCharsets.UTF_8).length>524288)throw new Exception("Invalid or oversized AI archive.");
        JSONObject imported=new JSONObject(raw);
        if(imported.optInt("schema")!=1)throw new Exception("Unsupported AI archive schema.");
        JSONArray items=imported.getJSONArray("items");
        if(items.length()>AiHistoryRetention.MAX_RECORDS)throw new Exception("Too many AI archive items.");
        BookValidator.rejectCredentials(imported,0);
        long now=System.currentTimeMillis();
        JSONObject current=AiHistoryRetention.prune(loadRaw(),now);
        JSONArray merged=current.getJSONArray("items");
        java.util.Set<String> existing=new java.util.HashSet<>(),seen=new java.util.HashSet<>();
        for(int i=0;i<merged.length();i++)existing.add(merged.getJSONObject(i).getString("id"));
        for(int i=0;i<items.length();i++){
            JSONObject item=items.getJSONObject(i);
            String id=item.getString("id"),thread=item.optString("conversationId",id);
            if(!id.matches("[A-Za-z0-9_-]{1,80}")||!thread.matches("[A-Za-z0-9_-]{1,80}")||!seen.add(id)
                ||!(item.opt("question") instanceof String)||item.getString("question").length()>2000
                ||!(item.opt("reply") instanceof String)||item.getString("reply").length()>24000
                ||!(item.opt("pinned") instanceof Boolean)
                ||AiHistoryRetention.time(item)<0||AiHistoryRetention.time(item)>now+86400000L
                ||(!java.util.Arrays.asList("local","copilot","research","deliberate","skills").contains(item.optString("mode"))&&!AiPolicy.isAgentMode(item.optString("mode"))))
                throw new Exception("Invalid AI archive record.");
            Instant.parse(item.getString("createdAt"));
            if(item.has("threadTitle")){
                if(!(item.opt("threadTitle") instanceof String))throw new Exception("Invalid conversation title.");
                String title=AiHistoryRetention.validatedTitle(item.getString("threadTitle"));
                if(title.isEmpty())item.remove("threadTitle");else item.put("threadTitle",title);
            }
            if(item.has("structured")&&!item.isNull("structured")&&(item.optJSONObject("structured")==null||item.getJSONObject("structured").toString().length()>16000))
                throw new Exception("Invalid structured archive record.");
            // Separate imported threads from live conversations; archive content
            // is read-only context and is never sent to a remote model.
            if(!item.optBoolean("archiveOnly",false)){
                byte[] hashed=java.security.MessageDigest.getInstance("SHA-256").digest(thread.getBytes(StandardCharsets.UTF_8));
                StringBuilder key=new StringBuilder("archive-");
                for(byte v:hashed)key.append(String.format(java.util.Locale.ROOT,"%02x",v&255));
                item.put("conversationId",key.toString());
            }else if(!thread.matches("archive-[a-f0-9]{64}"))throw new Exception("Invalid archived thread.");
            item.put("archiveOnly",true);
        }
        JSONArray retained=AiHistoryRetention.prune(imported,now).getJSONArray("items");
        int duplicates=0,added=0;
        for(int i=0;i<retained.length();i++){
            JSONObject item=retained.getJSONObject(i);
            if(existing.contains(item.getString("id"))){duplicates++;continue;}
            merged.put(item);added++;
        }
        JSONObject next=AiHistoryRetention.prune(current,now);
        if(next.getJSONArray("items").length()>AiHistoryRetention.MAX_RECORDS||next.toString().getBytes(StandardCharsets.UTF_8).length>524288)
            throw new Exception("AI history capacity exceeded. Existing records were preserved.");
        return new JSONObject().put("ticket",archiveTicket(raw+"\n"+added+":"+duplicates+":"+(items.length()-retained.length())+":"+next.getJSONArray("items").length())).put("added",added).put("duplicates",duplicates)
            .put("expired",items.length()-retained.length()).put("next",next);
    }
    synchronized JSONObject reviewArchive(String raw)throws Exception { synchronized(HISTORY_LOCK){
        JSONObject plan=archivePlan(raw);plan.remove("next");return plan;
    }}
    synchronized JSONObject mergeArchive(String raw,String ticket)throws Exception { synchronized(HISTORY_LOCK){
        JSONObject plan=archivePlan(raw);
        if(!plan.getString("ticket").equals(ticket))throw new Exception("AI history changed. Review the archive again.");
        if(plan.getInt("added")>0)write(plan.getJSONObject("next"));
        plan.remove("next");return plan;
    }}
    synchronized JSONObject rename(String thread,String title)throws Exception { synchronized(HISTORY_LOCK){
        JSONObject next=AiHistoryRetention.renameThread(loadRaw(),thread,title,System.currentTimeMillis());
        write(next);return next;
    }}
    synchronized JSONObject pin(String id,boolean pinned)throws Exception { synchronized(HISTORY_LOCK){
        JSONObject next=AiHistoryRetention.setPinned(loadRaw(),id,pinned,System.currentTimeMillis());write(next);return next;
    }}
    synchronized JSONObject delete(String id)throws Exception { synchronized(HISTORY_LOCK){
        JSONObject next=AiHistoryRetention.remove(loadRaw(),id,System.currentTimeMillis());write(next);return next;
    }}
    synchronized JSONObject clear()throws Exception { synchronized(HISTORY_LOCK){
        JSONObject empty=AiHistoryRetention.empty();write(empty);return empty;
    }}
}
