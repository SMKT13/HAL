package in.smkt.haldesk;

import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.time.LocalDate;

/** Strict structural validation and lossless row comparison. No database writes. */
final class RoomArchiveReview {
 private RoomArchiveReview(){}
 private static final String IDENTITY="f53029bc4c6016b14152a2c56810b12d";
 private static final String[] GROUPS={"positions","ledger","alerts","controls"};
 private static final int[] LIMITS={1000,50000,10000,10000};
 private static void require(boolean condition)throws Exception{
  if(!condition)throw new Exception("room_archive_invalid_document");
 }
 private static String string(JSONObject o,String k)throws Exception{
  Object value=o.get(k);require(value instanceof String);return (String)value;
 }
 private static long integer(JSONObject o,String k)throws Exception{
  String raw=string(o,k);long value=Long.parseLong(raw);require(Long.toString(value).equals(raw));return value;
 }
 private static double number(JSONObject o,String k)throws Exception{
  Object value=o.get(k);require(value instanceof Number);
  double n=((Number)value).doubleValue();require(Double.isFinite(n));return n;
 }
 private static int count(JSONObject o,String k,int maximum)throws Exception{
  double n=number(o,k);require(n>=1&&n<=maximum&&Math.rint(n)==n);return (int)n;
 }
 private static String payload(JSONObject row)throws Exception{
  String raw=string(row,"payload");
  BookValidator.rejectCredentials(new JSONObject(raw),0);
  return raw;
 }
 private static void position(JSONObject row,String id)throws Exception{
  JSONObject p=new JSONObject(payload(row));
  require(!p.has("id")||string(p,"id").equals(id));
  String type=string(p,"type"),side=p.has("side")?string(p,"side"):"BUY";
  require(type.matches("FUT|PE|CE")&&side.matches("BUY|SELL"));
  String expiry=string(p,"expiry");require(LocalDate.parse(expiry).toString().equals(expiry));
  count(p,"lots",10000);count(p,"lotSize",100000);
  double entry=number(p,"entry");require(entry>=0&&(!type.equals("FUT")||entry>0));
  if(!type.equals("FUT"))require(number(p,"strike")>0);
 }
 private static Map<String,JSONObject> rows(JSONObject doc,int group)throws Exception{
  Map<String,JSONObject> rows=new LinkedHashMap<>();
  if(group==3&&number(doc,"schema")==1)return rows;
  JSONArray array=doc.getJSONArray(GROUPS[group]);require(array.length()<=LIMITS[group]);
  for(int i=0;i<array.length();i++){
   JSONObject row=array.getJSONObject(i);String id=string(row,"id");
   require(!id.isEmpty()&&!rows.containsKey(id));
   if(group==0){require(row.length()==2);position(row,id);}
   else if(group==1){require(row.length()==4);payload(row);integer(row,"grossPaise");require(integer(row,"feesPaise")>=0);}
   else if(group==2){require(row.length()==4);string(row,"kind");number(row,"threshold");require(row.get("enabled") instanceof Boolean);}
   else{
    require(row.length()==3&&(id.equals("recovery-goals")||id.matches("closed/NSE_FO\\|[A-Za-z0-9]+")));
    String raw=payload(row);require(integer(row,"at")>=0);
    if(id.equals("recovery-goals")&&new JSONObject(raw).has("goalSchema"))NativeRecoveryGoals.Companion.decode(raw);
   }
   rows.put(id,row);
  }
  return rows;
 }
 private static JSONObject document(String raw)throws Exception{
  require(raw!=null&&raw.length()<=1300000&&raw.getBytes(StandardCharsets.UTF_8).length<=1300000);
  JSONObject doc=new JSONObject(raw);double schema=number(doc,"schema");
  require((schema==1||schema==2||schema==3)&&number(doc,"roomSchema")==2&&IDENTITY.equals(string(doc,"identity")));
  require(schema>=2||!doc.has("controls"));
  require(schema==3||!doc.has("legacySource"));
  if(schema==3)RoomLegacyArchive.validate(doc.getJSONObject("legacySource"));
  BookValidator.rejectCredentials(doc,0);
  return doc;
 }
 static JSONObject validate(String raw)throws Exception{
  JSONObject doc=document(raw);
  for(int group=0;group<GROUPS.length;group++)rows(doc,group);
  if(number(doc,"schema")>=2){
   Map<String,JSONObject> controls=rows(doc,3);
   JSONObject goal=controls.get("recovery-goals");
   if(goal!=null){
    JSONObject p=new JSONObject(string(goal,"payload"));
    if(p.has("goalSchema")){
     java.util.Set<String> ids=rows(doc,1).keySet();
     require(ids.containsAll(NativeRecoveryGoals.Companion.decode(p.toString()).getOpeningRows()));
    }
   }
  }
  return doc;
 }
 private static boolean same(JSONObject a,JSONObject b,int group)throws Exception{
  if(group==2)return string(a,"kind").equals(string(b,"kind"))&&Double.compare(number(a,"threshold"),number(b,"threshold"))==0&&a.getBoolean("enabled")==b.getBoolean("enabled");
  if(!string(a,"payload").equals(string(b,"payload")))return false;
  if(group==1)return integer(a,"grossPaise")==integer(b,"grossPaise")&&integer(a,"feesPaise")==integer(b,"feesPaise");
  if(group==3)return integer(a,"at")==integer(b,"at");
  return true;
 }
 static JSONObject compare(String archive,JSONObject current)throws Exception{
  JSONObject incoming=document(archive),local=document(current.toString());
  JSONObject groups=new JSONObject();long conflicts=0,archiveOnly=0,localOnly=0;
  for(int g=0;g<GROUPS.length;g++){
   Map<String,JSONObject> from=rows(incoming,g),to=rows(local,g);
   int equal=0,different=0,missing=0,extra=0;
   boolean covered=g!=3||number(incoming,"schema")>=2;
   if(covered){
    for(Map.Entry<String,JSONObject> e:from.entrySet()){
     JSONObject existing=to.get(e.getKey());
     if(existing==null)missing++;
     else if(same(e.getValue(),existing,g))equal++;
     else different++;
    }
    for(String id:to.keySet())if(!from.containsKey(id))extra++;
    conflicts+=different;archiveOnly+=missing;localOnly+=extra;
   }
   groups.put(GROUPS[g],new JSONObject().put("covered",covered).put("identical",equal)
    .put("different",different).put("archiveOnly",missing).put("localOnly",extra));
  }
  boolean legacyCovered=number(incoming,"schema")==3;
  boolean legacyExact=legacyCovered&&number(local,"schema")==3&&RoomLegacyArchive.same(incoming.getJSONObject("legacySource"),local.getJSONObject("legacySource"));
  if(legacyCovered&&!legacyExact)conflicts++;
  return new JSONObject().put("ok",true).put("supported",true).put("groups",groups)
   .put("legacyCovered",legacyCovered).put("legacyExact",legacyExact)
   .put("conflicts",conflicts).put("archiveOnly",archiveOnly).put("localOnly",localOnly)
   .put("controlsCovered",number(incoming,"schema")>=2).put("writes",0);
 }
}
