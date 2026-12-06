package in.smkt.haldesk;
import org.json.JSONObject;
import java.util.Arrays;
import java.time.Instant;

/** Source-free report; reconstruct only whitelisted fields at the native boundary. */
final class DiagnosticReport {
    private DiagnosticReport() {}
    static JSONObject build(String raw,String version,int versionCode,int sdk,long now)throws Exception {
        if(raw==null||raw.length()>4096)throw new Exception("invalid_diagnostics");
        JSONObject in=new JSONObject(raw),out=new JSONObject();
        out.put("format","HAL Atlas redacted diagnostics").put("schema",1)
           .put("version",version).put("versionCode",versionCode).put("androidSdk",sdk)
           .put("createdAt",Instant.ofEpochMilli(now).toString());
        for(String name:Arrays.asList("cached","loading")){
            Object value=in.opt(name);
            if(!(value instanceof Boolean))throw new Exception("invalid_diagnostics");
            out.put(name,value);
        }
        for(String name:Arrays.asList("feeds","retrieved","needsReview","pending","integrityIncidents")){
            Object value=in.opt(name);
            if(!(value instanceof Number))throw new Exception("invalid_diagnostics");
            double n=((Number)value).doubleValue();
            if(!Double.isFinite(n)||n<0||n!=Math.rint(n)||n>(name.equals("integrityIncidents")?25:100000))
                throw new Exception("invalid_diagnostics");
            out.put(name,(int)n);
        }
        for(String name:Arrays.asList("retrieved","needsReview","pending"))
            if(out.getInt(name)>out.getInt("feeds"))throw new Exception("invalid_diagnostics");
        String failure=in.optString("failure","");
        if(!Arrays.asList("none","other","credential_missing","token_expired_or_unauthorized",
            "upstox_permission_denied","upstox_rate_limited","network_unavailable",
            "market_integrity_review","bad_response","expiry_not_listed","no_hal_option_contracts",
            "redirect_blocked","cancelled").contains(failure))failure="other";
        return out.put("failure",failure);
    }
}
