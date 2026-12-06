package in.smkt.haldesk;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk=28,manifest=org.robolectric.annotation.Config.NONE)
public class DiagnosticReportTest {
    private JSONObject fixture()throws Exception {
        return new JSONObject().put("cached",true).put("loading",false).put("feeds",2)
          .put("retrieved",1).put("needsReview",1).put("pending",0).put("integrityIncidents",1)
          .put("failure","PRIVATE_MESSAGE").put("credentials","PRIVATE_TOKEN")
          .put("position","PRIVATE_POSITION");
    }
    @Test public void reconstructsOnlyApprovedFields()throws Exception {
        JSONObject r=DiagnosticReport.build(fixture().toString(),"5.5.0",61,35,0);
        assertEquals("other",r.getString("failure"));
        assertEquals(2,r.getInt("feeds"));
        assertEquals(61,r.getInt("versionCode"));
        assertFalse(r.toString().contains("PRIVATE"));
        assertFalse(r.has("credentials"));
        assertFalse(r.has("position"));
    }
    @Test public void rejectsInvalidAggregateCounts()throws Exception {
        JSONObject bad=fixture().put("retrieved",3);
        try {DiagnosticReport.build(bad.toString(),"5.5.0",61,35,0);fail("invalid aggregate accepted");}
        catch(Exception expected){assertEquals("invalid_diagnostics",expected.getMessage());}
    }
}
