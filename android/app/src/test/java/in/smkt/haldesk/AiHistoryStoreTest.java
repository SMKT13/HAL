package in.smkt.haldesk;

import android.content.Context;
import android.content.SharedPreferences;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE)
public class AiHistoryStoreTest {
    private Context context;
    private SharedPreferences preferences;
    private SecretKey key;

    @Before public void setup() throws Exception {
        context = RuntimeEnvironment.getApplication();
        preferences = context.getSharedPreferences("hal_atlas_ai_history_private_v1", Context.MODE_PRIVATE);
        assertTrue(preferences.edit().clear().commit());
        key = KeyGenerator.getInstance("AES").generateKey();
    }

    private AiHistoryStore open() {
        return new AiHistoryStore(context, create -> key);
    }

    private void save(AiHistoryStore store, String id) throws Exception {
        store.save(id, "thread", "Review the position", "copilot",
                new JSONObject().put("reply", "private-answer"), new JSONObject());
    }

    @Test public void encryptedPreferencesSurviveReopenAndPin() throws Exception {
        save(open(), "report1");
        String ciphertext = preferences.getString("history", "");
        assertFalse(ciphertext.isEmpty());
        assertFalse(ciphertext.contains("private-answer"));
        open().pin("report1", true);
        JSONObject item = open().list().getJSONArray("items").getJSONObject(0);
        assertEquals("private-answer", item.getString("reply"));
        assertTrue(item.getBoolean("pinned"));
        open().delete("report1");
        assertEquals(0, open().list().getJSONArray("items").length());
    }

    @Test public void localTurnsAreEncryptedAndNeverSharedAsProviderContext() throws Exception {
        open().saveLocal("local-first","local-thread","Private local question","Private local answer");
        String encrypted=preferences.getString("history","");
        assertFalse(encrypted.contains("Private local"));
        JSONObject item=open().list().getJSONArray("items").getJSONObject(0);
        assertEquals("local",item.getString("mode"));
        assertEquals("Private local answer",item.getString("reply"));
        assertTrue(item.getBoolean("portfolioIncluded"));
        assertEquals(0,open().context("local-thread","",true).getJSONArray("conversation").length());
        assertEquals(0,open().context("local-thread","",false).getJSONArray("conversation").length());
        assertThrows(Exception.class,()->open().saveLocal("remote-id","local-thread","q","a"));
        assertEquals(1,open().list().getJSONArray("items").length());
    }

    @Test public void wrongKeyCannotOverwriteUnreadableHistory() throws Exception {
        save(open(), "report1");
        String original = preferences.getString("history", "");
        SecretKey other = KeyGenerator.getInstance("AES").generateKey();
        AiHistoryStore unreadable = new AiHistoryStore(context, create -> other);
        assertThrows(java.security.GeneralSecurityException.class, () -> save(unreadable, "report2"));
        assertEquals(original, preferences.getString("history", ""));
        assertEquals(1, open().list().getJSONArray("items").length());
    }

    @Test public void archiveMergeIsBoundToReviewAndPreservesExistingIds() throws Exception {
        save(open(),"existing");
        JSONObject imported=open().list();
        JSONObject incoming=new JSONObject(imported.getJSONArray("items").getJSONObject(0).toString())
            .put("id","imported").put("reply","archived-private-answer");
        imported.getJSONArray("items").put(incoming);
        String raw=imported.toString();
        JSONObject review=open().reviewArchive(raw);
        assertEquals(1,review.getInt("added"));
        assertEquals(1,review.getInt("duplicates"));
        assertEquals(1,open().list().getJSONArray("items").length());
        save(open(),"changed");
        assertThrows(Exception.class,()->open().mergeArchive(raw,review.getString("ticket")));
        JSONObject fresh=open().reviewArchive(raw);
        assertEquals(1,open().mergeArchive(raw,fresh.getString("ticket")).getInt("added"));
        org.json.JSONArray items=open().list().getJSONArray("items");
        assertEquals(3,items.length());
        JSONObject restored=null;
        for(int j=0;j<items.length();j++)if("imported".equals(items.getJSONObject(j).getString("id")))restored=items.getJSONObject(j);
        assertNotNull(restored);
        assertTrue(restored.getBoolean("archiveOnly"));
        assertEquals("archived-private-answer",restored.getString("reply"));
        assertEquals(0,open().context(restored.getString("conversationId"),"",true).getJSONArray("conversation").length());
        assertFalse(preferences.getString("history","").contains("archived-private-answer"));
        assertEquals(0,open().reviewArchive(raw).getInt("added"));
    }
    @Test public void malformedArchiveFailsWithoutChangingEncryptedHistory() throws Exception {
        save(open(),"original");
        String stored=preferences.getString("history","");
        JSONObject raw=open().list();
        raw.getJSONArray("items").getJSONObject(0).put("mode","invalid");
        assertThrows(Exception.class,()->open().reviewArchive(raw.toString()));
        assertEquals(stored,preferences.getString("history",""));
    }

    @Test public void conversationTitleIsEncryptedInheritedAndExcludedFromProviderContext() throws Exception {
        save(open(),"first");
        save(open(),"second");
        String originalTime=open().list().getJSONArray("items").getJSONObject(0).getString("updatedAt");
        open().rename("thread","PRIVATE_THREAD_TITLE");
        org.json.JSONArray items=open().list().getJSONArray("items");
        assertEquals(2,items.length());
        assertEquals(originalTime,items.getJSONObject(0).getString("updatedAt"));
        for(int i=0;i<items.length();i++)assertEquals("PRIVATE_THREAD_TITLE",items.getJSONObject(i).getString("threadTitle"));
        save(open(),"third");
        items=open().list().getJSONArray("items");
        assertEquals(3,items.length());
        for(int i=0;i<items.length();i++)assertEquals("PRIVATE_THREAD_TITLE",items.getJSONObject(i).getString("threadTitle"));
        assertFalse(preferences.getString("history","").contains("PRIVATE_THREAD_TITLE"));
        assertFalse(open().context("thread","",true).toString().contains("PRIVATE_THREAD_TITLE"));
        String ciphertext=preferences.getString("history","");
        assertThrows(Exception.class,()->open().rename("thread","bad\nname"));
        assertEquals(ciphertext,preferences.getString("history",""));
        open().rename("thread","");
        items=open().list().getJSONArray("items");
        for(int i=0;i<items.length();i++)assertFalse(items.getJSONObject(i).has("threadTitle"));
    }
}
