package in.smkt.haldesk;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.view.WindowInsets;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONObject;
import org.json.JSONArray;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

public final class MainActivity extends Activity {
    private WebView web;
    private SecretStore secrets;
    private AiHistoryStore aiHistory;
    private AiDailyBudget aiBudget;
    private BookStore books;
    private volatile boolean foreground;
    private long backgroundAt=-1;
    private AlertDialog consentDialog;
    private SharedPreferences prefs;
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private final ExecutorService researchExecutor=Executors.newFixedThreadPool(2);
    private final ExecutorService nseExecutor=Executors.newSingleThreadExecutor();
    private final AtomicBoolean nseWorking=new AtomicBoolean(false);
    private volatile long lastNseRequest=0;
    private final ExecutorService aiExecutor=Executors.newSingleThreadExecutor();
    private final ExecutorService offlineExecutor=Executors.newSingleThreadExecutor();
    private FinbertClassifier offlineFinbert;
    private volatile AiClient activeAi;
    private volatile String activeAiId="";
    private final AtomicReference<Object> aiWorking=new AtomicReference<>();
    private final AtomicInteger aiGeneration=new AtomicInteger();
    private final AtomicInteger streamGeneration=new AtomicInteger();
    private final AtomicInteger offlineGeneration=new AtomicInteger();
    private final ConcurrentHashMap<String,Long> researchRequests=new ConcurrentHashMap<>();
    private byte[] pendingExport;
    private final AtomicBoolean working=new AtomicBoolean(false);
    private volatile MarketClient client=new MarketClient();
    private MarketStream stream;
    private final AtomicInteger generation=new AtomicInteger();
    private volatile long lastRequest=0;
    private static final String ORIGIN="https://appassets.androidplatform.net/";
    private boolean pageReady=false;
    private boolean settingsShowing=false;
    private boolean aiSettingsShowing=false;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        books=new BookStore(this);secrets=new SecretStore(this);aiHistory=new AiHistoryStore(this);aiBudget=new AiDailyBudget(this);prefs=getSharedPreferences("connection",MODE_PRIVATE);
        offlineFinbert=new FinbertClassifier(getNoBackupFilesDir());
        stream=new MarketStream(data->{final int ticket=streamGeneration.get();sendIf("stream",data,()->ticket==streamGeneration.get()&&(foreground||"stopped".equals(data.optString("state"))));});
        FrameLayout root=new FrameLayout(this);root.setBackgroundColor(Color.rgb(11,16,32));
        root.setOnApplyWindowInsetsListener((view,insets)->{
            if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime()|WindowInsets.Type.displayCutout());
                view.setPadding(bars.left,bars.top,bars.right,bars.bottom);
                return WindowInsets.CONSUMED;
            }
            view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        try {
            web = new WebView(this);
        } catch (RuntimeException unavailable) {
            setContentView(root);
            new AlertDialog.Builder(this)
                .setTitle("Android WebView unavailable")
                .setMessage("Enable or update Android System WebView or Chrome in Android settings, then reopen HAL Atlas. Your saved book stays on this device.")
                .setPositiveButton("Retry", (dialog, which) -> recreate())
                .setNegativeButton("Close", (dialog, which) -> finish())
                .setCancelable(false)
                .show();
            return;
        }
        web.setBackgroundColor(Color.rgb(11,16,32));
        WebView.setWebContentsDebuggingEnabled(false);
        WebSettings settings=web.getSettings();settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setAllowFileAccessFromFileURLs(false);settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);settings.setSupportMultipleWindows(false);
        settings.setSafeBrowsingEnabled(true);settings.setSaveFormData(false);settings.setJavaScriptCanOpenWindowsAutomatically(false);settings.setMediaPlaybackRequiresUserGesture(true);
        web.addJavascriptInterface(new Bridge(),"HALNative");
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){return true;}
            @Override public boolean shouldOverrideUrlLoading(WebView view,String url){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                String url=request.getUrl().toString();String asset="";String mime="text/plain";
                for(String name:new String[]{"index.html","desk4.js","nse4.js","style4.css"})if(url.equals(ORIGIN+name)){asset=name;mime=name.endsWith(".html")?"text/html":name.endsWith(".css")?"text/css":"application/javascript";break;}
                try { if(!asset.isEmpty())return new WebResourceResponse(mime,"UTF-8",getAssets().open(asset)); }
                catch(Exception ignored) { }
                return new WebResourceResponse("text/plain","UTF-8",404,"Not Found",java.util.Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
            }
        });
        root.addView(web,new FrameLayout.LayoutParams(-1,-1));setContentView(root);web.loadUrl(ORIGIN+"index.html");
    }
    private void send(String event,JSONObject data) { sendIf(event,data,()->true); }
    private void sendMarket(String event,JSONObject data,int expected){sendIf(event,data,()->foreground&&expected==generation.get());}
    private void sendAi(String event,JSONObject data,int expected){sendIf(event,data,()->foreground&&expected==aiGeneration.get());}
    private void sendIf(String event,JSONObject data,BooleanSupplier allowed) {
        final String script="window.HALApp && window.HALApp.receive("+JSONObject.quote(event)+","+data.toString().replace("\u2028","\\u2028").replace("\u2029","\\u2029")+");";
        runOnUiThread(()->{if(!isFinishing() && !isDestroyed() && pageReady && allowed.getAsBoolean())web.evaluateJavascript(script,null);});
    }
    /** Navigate to the existing consent-protected AI workspace from the native gateway. */
    private void openRequestedAiDesk(){
        if(!pageReady||web==null||!foreground)return;
        Intent intent=getIntent();
        if(intent==null)return;
        String page=intent.getStringExtra("open_ai_desk");
        if(page==null)return;
        intent.removeExtra("open_ai_desk");
        if(!"brief".equals(page)&&!"assistant".equals(page)&&!"deep".equals(page))return;
        final String action="window.HALApp && window.HALApp.openAiDesk && window.HALApp.openAiDesk("
            +JSONObject.quote(page)+");";
        web.evaluateJavascript(action,null);
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        setIntent(intent);
        runOnUiThread(this::openRequestedAiDesk);
    }
    private JSONObject object(String key,Object value) {
        JSONObject obj=new JSONObject();try{obj.put(key,value);}catch(Exception ignored){}return obj;
    }
    private String mode(){return "direct";}
    private void status() {
        JSONObject obj=new JSONObject();try{obj.put("mode",mode());obj.put("configured",secrets.has(mode()));obj.put("version","5.5.1");}catch(Exception ignored){}
        send("connection",obj);
        aiStatus();
    }
    private void aiStatus() {
        JSONObject data=object("configured",secrets.has("gemini"));
        try{data.put("direct",true);data.put("model",prefs.getString("ai_model",AiPolicy.DEFAULT_MODEL));data.put("revision",aiGeneration.get());}catch(Exception ignored){}
        send("ai_connection",data);
    }
    private void aiRequest(String request,boolean config){
        if(request==null||request.length()>65536)return;final JSONObject args;try{args=new JSONObject(request);}catch(Exception e){return;}
        final String id=args.optString("id");if(!id.matches("[A-Za-z0-9_-]{1,80}"))return;
        try{final String model=AiPolicy.model(prefs.getString("ai_model",AiPolicy.DEFAULT_MODEL));
            if(config){JSONObject info=object("aiEnabled",secrets.has("gemini"));info.put("model",model);info.put("direct",true);info.put("researchEnabled",true);send("ai_config",withId(id,"data",info));return;}
            if(!foreground)throw new Exception("Open HAL Atlas before requesting an AI review.");
            if(!Boolean.TRUE.equals(args.opt("consent")))throw new Exception("Confirm sharing the selected evidence with Gemini.");
            if(!secrets.has("gemini"))throw new Exception("Enter your Gemini API key in AI settings first.");
            final String mode=args.optString("mode"),question=args.optString("message");
            if(AiPolicy.isAgentMode(mode))throw new Exception("Start Deep Research to request a specialist review.");
            final String conversationId=args.optString("conversationId",id);
            if(!conversationId.matches("[A-Za-z0-9_-]{1,80}"))throw new Exception("Invalid AI conversation.");
            final boolean includeConversation=args.optBoolean("includeConversation",false);
            final JSONObject evidence=AiPolicy.sanitizeEvidence(args.optJSONObject("evidence"),mode);
            if(includeConversation){
                if("deliberate".equals(mode))throw new Exception("Deep research cannot include prior chat text.");
                JSONObject expected=aiHistory.context(conversationId,evidence.optString("bookRevision",""),
                    evidence.optBoolean("portfolioIncluded",false));
                JSONArray accepted=expected.getJSONArray("conversation"),shown=evidence.optJSONArray("conversation");
                if(shown==null||!AiPolicy.evidenceDigest(new JSONObject().put("items",accepted)).equals(
                        AiPolicy.evidenceDigest(new JSONObject().put("items",shown))))
                    throw new Exception("Conversation context changed. Reopen the context preview.");
            }else if(evidence.has("conversation"))throw new Exception("Conversation context requires explicit sharing approval.");
            AiPolicy.prompt(mode,question,evidence.toString());final int current=aiGeneration.get();
            if(aiWorking.get()!=null)throw new Exception("The previous API request is still finishing.");
            if(consentDialog!=null&&consentDialog.isShowing())throw new Exception("Review or cancel the open sharing request first.");
            JSONObject quota=aiBudget.status();
            ScrollView scroll=new ScrollView(this);TextView contents=text("Model: "+model+("deliberate".equals(mode)?" · 6 sequential AI requests":" · 1 AI request")+"\nLocal AI requests reserved today (IST): "+quota.optInt("reserved")+" / "+quota.optInt("limit")+" (not a Google billing cap)\nQuestion: "+question+"\n\nExact evidence sent to Google:\n"+evidence.toString(2));contents.setTextIsSelectable(true);contents.setPadding(dp(20),dp(8),dp(20),dp(16));scroll.addView(contents);
            activeAiId=id;consentDialog=new AlertDialog.Builder(this).setTitle("Send this evidence to Gemini?").setView(scroll).setPositiveButton("Send to Gemini",(d,w)->runAi(id,conversationId,model,mode,question,evidence,current)).setNegativeButton("Cancel",(d,w)->send("ai_error",withId(id,"message","Review cancelled before any API call."))).setOnCancelListener(d->send("ai_error",withId(id,"message","Review cancelled before any API call."))).create();consentDialog.show();consentDialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }catch(Exception e){send(config?"ai_config_error":"ai_error",withId(id,"message",e.getMessage()));}
    }
    private JSONObject withId(String id,String key,Object value){JSONObject out=object("id",id);try{out.put(key,value);}catch(Exception ignored){}return out;}
    private void runAi(String id,String conversationId,String model,String mode,String question,JSONObject evidence,int current){
        try{if(current!=aiGeneration.get()||!foreground)throw new Exception("Evidence changed or the app paused. Review the current book and retry.");
            final String key;try{key=secrets.get("gemini");}catch(Exception e){throw new Exception("Secure key storage unavailable. Unlock the phone and retry.");}if(!AiPolicy.validKey(key))throw new Exception("Enter a valid Gemini API key in AI settings.");
            final Object ticket=new Object();if(!aiWorking.compareAndSet(null,ticket))throw new Exception("The previous API request is still finishing.");
            try{aiBudget.reserve("deliberate".equals(mode)?6:1);}
            catch(Exception limitError){aiWorking.compareAndSet(ticket,null);throw limitError;}
            final AiClient client=new AiClient();activeAi=client;activeAiId=id;
            aiExecutor.execute(()->{try{if(current!=aiGeneration.get()||!foreground)return;JSONObject result;
                    if("deliberate".equals(mode)){
                        result=AgentDesk.run(client,key,model,question,evidence,(stage,label)->{
                            JSONObject progress=object("stage",stage);
                            try{progress.put("label",label);}catch(Exception ignored){}
                            sendAi("ai_progress",withId(id,"data",progress),current);
                        });
                    }else result=client.generate(key,model,mode,question,evidence);if(current==aiGeneration.get()&&foreground){
                            try{aiHistory.save(id,conversationId,question,mode,result,evidence);result.put("historySaved",true);}
                            catch(Exception historyError){result.put("historySaved",false);}
                            sendAi("ai_result",withId(id,"data",result),current);
                        }}catch(Exception e){if(current==aiGeneration.get())sendAi("ai_error",withId(id,"message",e instanceof AiClient.Failure?e.getMessage():"The Gemini request could not finish. Check quota or connectivity and retry."),current);}finally{if(aiWorking.compareAndSet(ticket,null)){activeAiId="";activeAi=null;}}});
        }catch(Exception e){send("ai_error",withId(id,"message",e.getMessage()));}
    }
    private void cancelAi(){AiClient client=activeAi;if(client!=null)client.cancel();}
    private void invalidateAi(String reason){
        aiGeneration.incrementAndGet();final String id=activeAiId;activeAiId="";cancelAi();
        if(!id.isEmpty())send("ai_error",withId(id,"message",reason));
        runOnUiThread(()->{if(consentDialog!=null&&consentDialog.isShowing())consentDialog.dismiss();});
    }
    private void stopStream(){streamGeneration.incrementAndGet();if(stream!=null)stream.stop();}
    private void cancelOffline(){offlineGeneration.incrementAndGet();if(offlineFinbert!=null)offlineFinbert.cancel();}
    private void shareAiHistory(String id) {
        if(id==null||!id.matches("[A-Za-z0-9_-]{1,80}"))return;
        try{
            JSONObject selected=null;
            JSONArray records=aiHistory.list().getJSONArray("items");
            for(int i=0;i<records.length();i++){
                JSONObject item=records.optJSONObject(i);
                if(item!=null&&id.equals(item.optString("id"))){selected=item;break;}
            }
            if(selected==null)throw new Exception("Saved AI report no longer exists.");
            String question=selected.optString("question","");
            String answer=selected.optString("reply","");
            if(answer.isEmpty())throw new Exception("This report has no completed answer to share.");
            String report="HAL Atlas · Historical AI analysis\n"
                +"Generated: "+selected.optString("generatedAt","unavailable")+"\n"
                +"Model: "+selected.optString("source","unavailable")+"\n"
                +"Question: "+question+"\n\n"+answer
                +"\n\nHistorical AI interpretation only. Verify any current prices, positions and risk calculations in HAL Atlas.";
            JSONObject structured=selected.optJSONObject("structured");
            if(structured!=null){
                JSONArray links=structured.optJSONArray("sourceIds");
                if(links!=null)for(int i=0;i<Math.min(12,links.length());i++){
                    String url=links.optString(i,"");
                    try{
                        Uri parsed=Uri.parse(url);
                        if("https".equalsIgnoreCase(parsed.getScheme())&&parsed.getHost()!=null&&parsed.getUserInfo()==null&&url.length()<=2000)
                            report+="\nSource: "+url;
                    }catch(Exception ignored){}
                }
            }
            if(report.length()>36000)throw new Exception("The selected report is too large to share.");
            final String payload=report;
            ScrollView scroll=new ScrollView(this);
            TextView preview=text("Review the exact report below. This may disclose your financial positions and recovery information to another application.\n\n"+payload);
            preview.setTextIsSelectable(true);preview.setPadding(dp(18),dp(8),dp(18),dp(16));scroll.addView(preview);
            AlertDialog dialog=new AlertDialog.Builder(this)
                .setTitle("Share this AI report?")
                .setView(scroll)
                .setPositiveButton("Share selected report",(d,w)->{
                    Intent send=new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_SUBJECT,"HAL Atlas AI analysis");
                    send.putExtra(Intent.EXTRA_TEXT,payload);
                    try { startActivity(Intent.createChooser(send,"Share historical AI analysis")); }
                    catch(android.content.ActivityNotFoundException unavailable){send("file_error",object("message","No application can share this report."));}
                })
                .setNeutralButton("Save text file",(d,w)->saveDocument(payload,"text/plain","HAL-Atlas-report-"+id+".txt"))
                .setNegativeButton("Cancel",null).create();
            dialog.show();
            if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }catch(Exception error){
            android.widget.Toast.makeText(this,"Saved AI report unavailable; no financial records were changed.",android.widget.Toast.LENGTH_LONG).show();
        }
    }
    private void showAiSettings(){
        if(aiSettingsShowing)return;aiSettingsShowing=true;
        LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(24),dp(8),dp(24),dp(16));
        form.addView(text("Android calls Google's Gemini API directly. No HAL server or website is needed. Internet and your Google AI quota are required."));
        form.addView(text("Gemini API key"));
        EditText credential=new EditText(this);credential.setSingleLine(true);credential.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        credential.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        // Do not silently truncate long authorization keys when pasting.
        credential.setHint(secrets.has("gemini")?"Saved securely — leave blank to keep":"Paste your Gemini API key");form.addView(credential);
        form.addView(text("Paste the complete key from Google AI Studio. Pasted whitespace is removed automatically. Key formats containing dots and long authorization keys are supported; Google verifies the key when you run a review."));
        form.addView(text("Model ID"));EditText model=new EditText(this);model.setSingleLine(true);model.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        model.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(81)});model.setText(prefs.getString("ai_model",AiPolicy.DEFAULT_MODEL));form.addView(model);
        form.addView(text("Local AI request allowance per IST day (1–60). Six-agent research reserves up to six requests. This is not a Google billing limit."));
        EditText dailyLimit=new EditText(this);
        dailyLimit.setSingleLine(true);
        dailyLimit.setInputType(InputType.TYPE_CLASS_NUMBER);
        dailyLimit.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(2)});
        dailyLimit.setText(String.valueOf(aiBudget.limit()));
        form.addView(dailyLimit);
        form.addView(text("The key is encrypted with Android Keystore and is never sent to the web page or included in backups. Selected questions and evidence go to Google only when you run a review. Broker tokens and private notes are excluded. API usage may incur Google charges. Research uses news and indicators already fetched by this app; no AI web search."));
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Gemini API settings").setView(scroll).setPositiveButton("Save",null).setNegativeButton("Cancel",null).setNeutralButton("Forget API key",null).create();
        dialog.setOnDismissListener(d->{aiSettingsShowing=false;credential.setText("");});
        dialog.setOnShowListener(d->{
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                final String value;String selected=model.getText().toString().trim();
                try{value=AiPolicy.pastedKey(credential.getText().toString());}catch(Exception error){credential.setError(error.getMessage());return;}
                try{AiPolicy.model(selected);}catch(Exception error){model.setError(error.getMessage());return;}
                final int nextAllowance;
                try{nextAllowance=Integer.parseInt(dailyLimit.getText().toString().trim());
                    if(nextAllowance<1||nextAllowance>60)throw new NumberFormatException();
                }catch(Exception error){dailyLimit.setError("Choose a number between 1 and 60.");return;}
                if(value.isEmpty()&&!secrets.has("gemini")){credential.setError("Enter your Gemini API key.");return;}
                try {
                    if(!value.isEmpty())secrets.set("gemini",value);
                    if(!prefs.edit().putString("ai_model",selected).commit())throw new Exception();
                    aiBudget.setLimit(nextAllowance);
                    invalidateAi("AI settings or the saved book changed. Review updated evidence before retrying.");dialog.dismiss();aiStatus();
                }catch(Exception error){credential.setError("Could not save securely. Unlock your phone and try again.");}
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
                try{secrets.remove("gemini");invalidateAi("AI settings or the saved book changed. Review updated evidence before retrying.");dialog.dismiss();aiStatus();}
                catch(Exception error){credential.setError("Could not remove the saved API key.");}
            });
        });dialog.show();
    }
    private void startStream() {
        if(!foreground||!secrets.has("direct")){
            send("stream",object("state","direct_connection_required"));return;
        }
        if(stream.isEnabled())return;
        final MarketClient active=client;final int ticket=streamGeneration.incrementAndGet();
        executor.execute(()->{
            try{if(!foreground||ticket!=streamGeneration.get())return;String token=secrets.get("direct");stream.start(active,token,()->foreground&&ticket==streamGeneration.get());}
            catch(Exception error){sendIf("stream",object("state","stream_connection_failed"),()->foreground&&ticket==streamGeneration.get());}
        });
    }
    private void refresh(String expiry) {
        if(!foreground)return;
        if(expiry==null || expiry.length()>10 || (!expiry.isEmpty() && !expiry.matches("\\d{4}-\\d{2}-\\d{2}"))) {send("error",object("code","invalid_expiry"));return;}
        if(!working.compareAndSet(false,true))return;
        if(System.currentTimeMillis()-lastRequest<10000){working.set(false);send("error",object("code","refresh_too_soon"));return;}
        lastRequest=System.currentTimeMillis();final int current=generation.get();final String selectedMode=mode();final MarketClient activeClient=client;
        sendMarket("loading",new JSONObject(),current);
        executor.execute(()->{
            try {
                if(current!=generation.get()||!foreground)return;String secret;
                try{secret=secrets.get(selectedMode);}catch(Exception error){throw new MarketClient.Failure("secure_storage_unavailable");}
                if(secret.isEmpty())throw new MarketClient.Failure("credential_missing");
                JSONObject data=activeClient.load(selectedMode,secret,expiry);
                sendMarket("snapshot",data,current);
                // Reuse a validated HAL cash quote; never poll separately.
                if(foreground && current==generation.get()){
                    JSONObject event=LocalPriceAlerts.onSpot(this,data.optJSONObject("spot"),System.currentTimeMillis());
                    if(event!=null)sendMarket("local_alert",event,current);
                }
            }catch(Exception error){
                String code=error instanceof MarketClient.Failure?((MarketClient.Failure)error).code:"network_unavailable";
                sendMarket("error",object("code",code),current);
            }finally{working.set(false);sendMarket("idle",new JSONObject(),current);}
        });
    }
    // NSE cash-market research is independent of the Upstox token and never
    // enters the holdings, Greeks, mark-to-market or order-flow calculations.
    private void refreshNse(){
        if(!foreground)return;
        if(!nseWorking.compareAndSet(false,true)){send("nse_error",object("code","nse_busy"));return;}
        long now=android.os.SystemClock.elapsedRealtime();
        if(now-lastNseRequest<60000&&lastNseRequest!=0){
            nseWorking.set(false);send("nse_error",object("code","refresh_too_soon"));return;
        }
        lastNseRequest=now;
        final int ticket=generation.get();
        sendMarket("nse_loading",new JSONObject(),ticket);
        nseExecutor.execute(()->{
            try{
                if(!foreground||ticket!=generation.get())return;
                JSONObject result=new NseMcpClient().load();
                sendMarket("nse_snapshot",result,ticket);
            }catch(Exception e){
                String code=e instanceof NseMcpClient.Failure?((NseMcpClient.Failure)e).code:"nse_unavailable";
                sendMarket("nse_error",object("code",code),ticket);
            }finally{nseWorking.set(false);}
        });
    }
    private int dp(int size){return Math.round(size*getResources().getDisplayMetrics().density);}
    private void research(String request){
        if(!foreground)return;
        if(request==null||request.length()>20000)return;
        final JSONObject args;try{args=new JSONObject(request);}catch(Exception e){return;}
        final String section=args.optString("section"),frame=args.optString("frame","D"),type=args.optString("type","consolidated"),id=section+":"+frame+":"+type;
        final JSONArray strikeHints=args.optJSONArray("contracts".equals(section)?"legs":"strikes");
        final int current=generation.get();final String selectedMode=mode();final MarketClient active=client;
        Long previous=researchRequests.put(id,System.currentTimeMillis());
        if(previous!=null&&System.currentTimeMillis()-previous<15000){JSONObject result=object("key",id);try{result.put("code","refresh_too_soon");}catch(Exception ignored){}send("research_error",result);return;}
        researchExecutor.execute(()->{
            try{if(current!=generation.get()||!foreground)return;String token=secrets.get(selectedMode);JSONObject result=new ResearchClient(active).load(selectedMode,token,section,frame,type,strikeHints);result.put("key",id);sendMarket("research",result,current);}
            catch(Exception e){JSONObject result=object("key",id);try{result.put("code",e instanceof MarketClient.Failure?((MarketClient.Failure)e).code:"network_unavailable");}catch(Exception ignored){}sendMarket("research_error",result,current);}
        });
    }
    private void exportDocument(String data,boolean csv){
        if(data==null||data.length()>2000000||data.getBytes(StandardCharsets.UTF_8).length>2000000){send("file_error",object("message","Export exceeds the 2 MB file limit."));return;}
        try{if(!csv)BookValidator.rejectCredentials(new JSONObject(data),0);}catch(Exception e){send("file_error",object("message","Backup contains invalid or credential fields."));return;}
        saveDocument(data,csv?"text/csv":"application/json","HAL-Atlas-"+(csv?"Journal":"Backup")+"-"+java.time.LocalDate.now()+(csv?".csv":".json"));
    }
    private void saveDocument(String data,String mime,String name){
        if(pendingExport!=null){send("file_error",object("message","Finish the current export first."));return;}
        pendingExport=data.getBytes(StandardCharsets.UTF_8);
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType(mime);
        intent.putExtra(Intent.EXTRA_TITLE,name);
        try{startActivityForResult(intent,41);}catch(Exception e){pendingExport=null;send("file_error",object("message","A document picker is not available."));}
    }
    private void openLink(String address){
        try{Uri uri=Uri.parse(address);String host=uri.getHost();if(!"https".equals(uri.getScheme())||uri.getUserInfo()!=null||host==null||!host.contains(".")||address.length()>4000)throw new Exception();
            startActivity(new Intent(Intent.ACTION_VIEW,uri));
        }catch(Exception e){send("file_error",object("message","Could not open this HTTPS source link."));}
    }
    private static final int NATIVE_TERMINAL_REQUEST = 530;
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==NATIVE_TERMINAL_REQUEST){if(!books.requiresReopen(this) && web!=null)web.reload();return;}
        if(result!=RESULT_OK||data==null||data.getData()==null){if(request==41)pendingExport=null;return;}
        if(request==41){try{if(pendingExport==null)throw new Exception();try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null)throw new Exception();out.write(pendingExport);}send("file_saved",new JSONObject());}catch(Exception e){send("file_error",object("message","The file could not be saved."));}finally{pendingExport=null;}}
        if (request == 43) {
            final Uri uri = data.getData();
            executor.execute(() -> previewHistory(uri));
            return;
        }
        if(request==42){final Uri uri=data.getData();executor.execute(()->{try{ByteArrayOutputStream bytes=new ByteArrayOutputStream();try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new Exception();byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(bytes.size()+n>2000000)throw new Exception();bytes.write(buf,0,n);}}JSONObject imported=new JSONObject(new String(bytes.toByteArray(),StandardCharsets.UTF_8));BookValidator.rejectCredentials(imported,0);send("import_preview",imported);}catch(Exception e){send("file_error",object("message","Choose a valid HAL Atlas or legacy HAL Desk JSON backup under 2 MB."));}});}
    }
    private void previewHistory(Uri uri) {
        if (!"content".equals(uri.getScheme())) {
            send("file_error", object("message", "Choose a document from the Android file picker."));
            return;
        }
        String name = "HAL statement";
        try (android.database.Cursor c = getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (RuntimeException ignored) { /* Display name is optional. */ }
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            send("history_preview", HistoryDocument.read(in, name));
        } catch (java.io.IOException e) {
            send("file_error", object("message", "History import failed. " +
                    (e.getMessage() != null && e.getMessage().length() < 160 ? e.getMessage() : "Check document access and size.")));
        } catch (Exception e) {
            send("file_error", object("message", "Choose a valid single-sheet HAL XLSX, UTF-8 CSV or HAL history JSON under 2 MB."));
        }
    }
    private TextView text(String value){TextView view=new TextView(this);view.setText(value);view.setTextSize(15);view.setPadding(0,dp(8),0,dp(8));return view;}
    private void showSettings(){
        if(settingsShowing)return;settingsShowing=true;
        LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(24),dp(8),dp(24),dp(16));
        form.addView(text("Use a read-only Upstox Analytics Token. Market requests go directly to api.upstox.com over HTTPS. No HAL server is required. Permissions and quotas determine feed availability."));
        EditText credential=new EditText(this);credential.setSingleLine(false);credential.setMaxLines(4);credential.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);credential.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);credential.setHint(secrets.has("direct")?"Saved securely — leave blank to keep":"Paste Upstox Analytics Token");form.addView(credential);
        form.addView(text("Encrypted with Android Keystore. Credentials never enter the page, backups or APK. No broker holdings, funds, orders or trade history are accessed."));
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Read-only Upstox connection").setView(scroll).setPositiveButton("Save",null).setNegativeButton("Cancel",null).setNeutralButton("Forget token",null).create();
        dialog.setOnDismissListener(d->{settingsShowing=false;credential.setText("");});
        dialog.setOnShowListener(d->{dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String value=credential.getText().toString().trim();if(value.regionMatches(true,0,"Bearer ",0,7))value=value.substring(7).trim();
                if(value.length()>16384||value.matches("(?s).*\\p{Cntrl}.*")||value.contains(" ")){credential.setError("Paste only the token without spaces or line breaks.");return;}
                if(value.isEmpty()&&!secrets.has("direct")){credential.setError("Enter a token to connect.");return;}
                try{if(!value.isEmpty())secrets.set("direct",value);generation.incrementAndGet();client.cancel();client=new MarketClient();lastRequest=0;researchRequests.clear();stopStream();dialog.dismiss();status();send("reset",new JSONObject());}catch(Exception error){credential.setError("Secure storage unavailable. Unlock the phone and retry.");}});
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{try{generation.incrementAndGet();client.cancel();secrets.remove("direct");client=new MarketClient();lastRequest=0;stopStream();dialog.dismiss();status();send("reset",new JSONObject());}catch(Exception error){credential.setError("Could not remove the saved token.");}});
        });dialog.show();
    }
    private void offlineStatus() {
        JSONObject info = new JSONObject();
        try { info.put("state", offlineFinbert.ready() ? "ready" : offlineFinbert.isInstalling() ? "downloading" : "not_installed");
              info.put("model", FinbertClassifier.MODEL_NAME);info.put("downloadBytes",FinbertClassifier.MODEL_BYTES+FinbertClassifier.VOCAB_BYTES);info.put("license",FinbertClassifier.LICENSE); } catch (Exception ignored) {}
        send("finbert_status", info);
    }
    private void installOfflineFinbert() {
        if(!foreground)return;
        if (offlineFinbert.ready()) { offlineStatus(); return; }
        final int uiTicket=offlineGeneration.incrementAndGet();final long operation=offlineFinbert.newOperation();
        offlineExecutor.execute(() -> {
            try {
                if(!foreground||uiTicket!=offlineGeneration.get())return;
                offlineFinbert.install(percent -> {
                    JSONObject data = object("progress", percent);
                    try { data.put("state", "downloading"); } catch (Exception ignored) {}
                    sendIf("finbert_status", data,()->foreground&&uiTicket==offlineGeneration.get());
                },operation);
                if(foreground&&uiTicket==offlineGeneration.get())offlineStatus();
            } catch (Exception error) {
                sendIf("finbert_status", object("state", "error"),()->foreground&&uiTicket==offlineGeneration.get());
                sendIf("finbert_error", object("message", "Model download failed: " + error.getMessage()),()->foreground&&uiTicket==offlineGeneration.get());
            }
        });
    }
    private void classifyOffline(String json) {
        if (!foreground||json == null || json.length() > 15000) return;
        final int uiTicket=offlineGeneration.incrementAndGet();final long operation=offlineFinbert.newOperation();
        offlineExecutor.execute(() -> {
            try {
                if(!foreground||uiTicket!=offlineGeneration.get())return;
                if (!offlineFinbert.ready()) { offlineStatus(); return; }
                JSONArray items = new JSONArray(json);
                JSONArray results = offlineFinbert.score(items,operation);
                sendIf("finbert_results", object("items", results),()->foreground&&uiTicket==offlineGeneration.get());
            } catch (Exception error) {
                sendIf("finbert_error", object("message", "Offline classification unavailable: " + error.getMessage()),()->foreground&&uiTicket==offlineGeneration.get());
            }
        });
    }
    private String storeFailure(Exception e){JSONObject out=object("ok",false);try{String code=e.getMessage();if(code==null||!code.matches("[a-z][a-z0-9_]{0,79}"))code="storage_unavailable";out.put("code",code);out.put("revision",books.currentRevision());out.put("message",code!=null && code.startsWith("room_v2_")?"The installed Room tradebook needs a compatibility review. Your recorded positions, history and native ledger were not replaced. Review the read-only native terminal before editing.":"database_unreadable_or_unsupported".equals(code)?"The saved database version is unsupported or the file is unreadable. It was not changed. Keep your original backup and do not uninstall the app.":"Records were not replaced. Reload the book or review recovery.");}catch(Exception ignored){}return out.toString();}
    private final class Bridge {
        @JavascriptInterface public String loadBook(){try{return books.load(false).toString();}catch(Exception e){return storeFailure(e);}}
        @JavascriptInterface public String restorePreviousBook(long revision){try{JSONObject out=books.restorePrevious(revision);invalidateAi("AI settings or the saved book changed. Review updated evidence before retrying.");return out.toString();}catch(Exception e){return storeFailure(e);}}
        @JavascriptInterface public String previousBook(){try{return books.load(true).toString();}catch(Exception e){return storeFailure(e);}}
        @JavascriptInterface public String roomNativeArchive(){
            try{if(!foreground)throw new Exception("storage_unavailable");return books.nativeArchive().toString();}
            catch(Exception e){return storeFailure(e);}
        }
        @JavascriptInterface public String roomArchiveReview(String raw){
            try{if(!foreground)throw new Exception("storage_unavailable");return books.reviewNativeArchive(raw).toString();}
            catch(Exception e){return storeFailure(e);}
        }
        @JavascriptInterface public void cancelRoomRestoreReview(){books.clearRestoreReview();}
        @JavascriptInterface public String restoreEmptyRoom(String ticket){
            try{if(!foreground)throw new Exception("storage_unavailable");JSONObject out=books.restoreEmptyRoom(ticket);invalidateAi("The saved book changed. Review updated evidence before retrying.");return out.toString();}
            catch(Exception e){return storeFailure(e);}
        }
        @JavascriptInterface public String restorePopulatedRoom(String ticket,String confirmation){
            try{if(!foreground)throw new Exception("storage_unavailable");JSONObject out=books.restorePopulatedRoom(ticket,confirmation);invalidateAi("The saved book changed. Review updated evidence before retrying.");return out.toString();}
            catch(Exception e){return storeFailure(e);}
        }
        @JavascriptInterface public String roomAutoCopies(){
            try{if(!foreground)throw new Exception("storage_unavailable");return books.roomAutoCopies().toString();}catch(Exception e){return storeFailure(e);}
        }
        @JavascriptInterface public String configureRoomAutoCopies(boolean enabled){
            try{if(!foreground)throw new Exception("storage_unavailable");return books.configureRoomAutoCopies(enabled).toString();}catch(Exception e){return storeFailure(e);}
        }
        @JavascriptInterface public String reviewRoomAutoCopy(String id){
            try{if(!foreground)throw new Exception("storage_unavailable");return books.reviewRoomAutoCopy(id).toString();}catch(Exception e){return storeFailure(e);}
        }
        @JavascriptInterface public String roomEncryptedCopies(){
            try{if(!foreground)throw new Exception("storage_unavailable");return books.roomEncryptedCopies().toString();}catch(Exception e){return storeFailure(e);}
        }
        @JavascriptInterface public String saveRoomEncryptedCopy(String raw){
            try{if(!foreground)throw new Exception("storage_unavailable");return books.saveRoomEncryptedCopy(raw).toString();}catch(Exception e){return storeFailure(e);}
        }
        @JavascriptInterface public String readRoomEncryptedCopy(String id){
            try{if(!foreground)throw new Exception("storage_unavailable");return books.readRoomEncryptedCopy(id).toString();}catch(Exception e){return storeFailure(e);}
        }
        @JavascriptInterface public String recoveryCopies(){try{return books.recoveryCopies().toString();}catch(Exception e){return storeFailure(e);}}
        @JavascriptInterface public String recoveryCopy(long selected,long expected){try{return books.recoveryCopy(selected,expected).toString();}catch(Exception e){return storeFailure(e);}}
        @JavascriptInterface public String restoreRecoveryCopy(long selected,String digest,long expected){
            try{JSONObject out=books.restoreCopy(selected,digest,expected);invalidateAi("AI settings or the saved book changed. Review updated evidence before retrying.");return out.toString();}
            catch(Exception e){return storeFailure(e);}
        }
        @JavascriptInterface public String saveBook(String json,long revision){try{JSONObject out=books.save(json,revision);invalidateAi("AI settings or the saved book changed. Review updated evidence before retrying.");return out.toString();}catch(Exception e){return storeFailure(e);}}
        @JavascriptInterface public String cacheGet(String key){try{return books.cacheGet(key).toString();}catch(Exception e){return storeFailure(e);}}
        @JavascriptInterface public String cachePut(String key,String json){try{books.cachePut(key,json);return object("ok",true).toString();}catch(Exception e){return storeFailure(e);}}

        @JavascriptInterface public void streamStart(){MainActivity.this.startStream();}
        @JavascriptInterface public void streamStop(){stopStream();}
        @JavascriptInterface public void minimize(){runOnUiThread(()->moveTaskToBack(true));}
        @JavascriptInterface public void ready(){runOnUiThread(()->{pageReady=true;status();openRequestedAiDesk();});}
        @JavascriptInterface public void settings(){runOnUiThread(()->showSettings());}
        @JavascriptInterface public void terminal(){terminalSection("review");}
        @JavascriptInterface public void terminalSection(String section){
            if(!"review".equals(section)&&!"portfolio".equals(section)&&!"alerts".equals(section))return;
            runOnUiThread(()->startActivityForResult(new Intent(MainActivity.this,NativeTerminalActivity.class).putExtra("section",section), NATIVE_TERMINAL_REQUEST));
        }
        @JavascriptInterface public void refresh(String expiry){MainActivity.this.refresh(expiry);}
        @JavascriptInterface public void nseRefresh(){MainActivity.this.refreshNse();}
        @JavascriptInterface public void research(String request){MainActivity.this.research(request);}
        @JavascriptInterface public void aiConfig(String request){runOnUiThread(()->MainActivity.this.aiRequest(request,true));}
        @JavascriptInterface public void ai(String request){runOnUiThread(()->MainActivity.this.aiRequest(request,false));}
        @JavascriptInterface public void aiSettings(){runOnUiThread(()->showAiSettings());}
        @JavascriptInterface public void aiModelCheck(){
            if(!foreground)return;
            aiExecutor.execute(()->{
                try{
                    if(!foreground)return;
                    String model=AiPolicy.model(prefs.getString("ai_model",AiPolicy.DEFAULT_MODEL));
                    String key=secrets.get("gemini");
                    JSONObject result=AiModelProbe.verify(key,model);
                    send("ai_model_status",result);
                }catch(Exception error){
                    JSONObject result=object("available",false);
                    try{result.put("details",error.getMessage()==null?"Gemini model verification failed.":error.getMessage());}
                    catch(Exception ignored){}
                    send("ai_model_status",result);
                }
            });
        }

        @JavascriptInterface public String aiHistoryContext(String conversationId,String bookRevision,boolean shareFinancial){
            try{return aiHistory.context(conversationId,bookRevision,shareFinancial).toString();}
            catch(Exception error){return object("error","Selected conversation history cannot be shared. Check your saved reports.").toString();}
        }
        @JavascriptInterface public void aiHistoryShare(String id){
            runOnUiThread(()->shareAiHistory(id));
        }
        @JavascriptInterface public String aiSaveLocal(String id,String threadId,String question,String reply){
            try {
                if(!foreground)throw new Exception("App not in foreground.");
                aiHistory.saveLocal(id,threadId,question,reply);
                return object("ok",true).toString();
            } catch(Exception error){
                return object("error","Local conversation could not be saved securely. Existing history is preserved.").toString();
            }
        }
        @JavascriptInterface public String aiArchiveReview(String json){
            try{if(!foreground)throw new Exception();return aiHistory.reviewArchive(json).toString();}
            catch(Exception error){return object("error","AI archive is invalid, too large, or history is unavailable. Existing records preserved.").toString();}
        }
        @JavascriptInterface public String aiArchiveMerge(String json,String ticket){
            try{if(!foreground)throw new Exception();return aiHistory.mergeArchive(json,ticket).toString();}
            catch(Exception error){return object("error","AI archive could not be merged. Review again; existing records preserved.").toString();}
        }
        @JavascriptInterface public String aiHistoryList(){
            try{return aiHistory.list().toString();}
            catch(Exception error){return object("error","Encrypted AI history is unavailable; existing records have not been deleted.").toString();}
        }
        @JavascriptInterface public String aiHistoryRename(String thread,String title){
            try{if(!foreground)throw new Exception();return aiHistory.rename(thread,title).toString();}
            catch(Exception error){return object("error","Conversation could not be renamed. Check the title and saved history.").toString();}
        }
        @JavascriptInterface public String aiHistoryPin(String id,boolean pinned){
            try{return aiHistory.pin(id,pinned).toString();}
            catch(Exception error){return object("error","Could not update the selected AI history record.").toString();}
        }
        @JavascriptInterface public String aiHistoryDelete(String id){
            try{return aiHistory.delete(id).toString();}
            catch(Exception error){return object("error","Could not delete the selected AI history record.").toString();}
        }
        @JavascriptInterface public String aiHistoryClear(){
            try{return aiHistory.clear().toString();}
            catch(Exception error){return object("error","Could not clear AI history.").toString();}
        }

        @JavascriptInterface public void finbertStatus(){offlineStatus();}
        @JavascriptInterface public void finbertInstall(){runOnUiThread(()->{if(!foreground)return;if(offlineFinbert.ready()){offlineStatus();return;}new AlertDialog.Builder(MainActivity.this).setTitle("Download offline FinBERT?").setMessage("Download approximately 111 MB of model/tokenizer data. Mobile-data charges may apply. Pinned files are checksum verified. English headline classification runs locally and does not predict prices. Models are excluded from backups. Model license: CC BY-NC-SA 4.0 for personal noncommercial use.").setPositiveButton("Download",(d,w)->installOfflineFinbert()).setNegativeButton("Cancel",null).show();});}
        @JavascriptInterface public void finbertScore(String json){classifyOffline(json);}
        @JavascriptInterface public void finbertCancel(){cancelOffline();offlineStatus();}
        @JavascriptInterface public void finbertRemove(){cancelOffline();offlineExecutor.execute(()->{try{offlineFinbert.remove();offlineStatus();}catch(Exception e){send("finbert_error",object("message","Could not remove offline model."));}});}
        @JavascriptInterface public void aiCancel(String id){runOnUiThread(()->{if(id!=null&&id.equals(activeAiId)){invalidateAi("AI settings or the saved book changed. Review updated evidence before retrying.");if(consentDialog!=null)consentDialog.dismiss();activeAiId="";}});}
        @JavascriptInterface public void openLink(String url){runOnUiThread(()->MainActivity.this.openLink(url));}
        @JavascriptInterface public void exportBackup(String json){runOnUiThread(()->exportDocument(json,false));}
        @JavascriptInterface public void printReview() {
            runOnUiThread(() -> {
                if (!foreground || isFinishing() || web == null) return;
                try {
                    android.print.PrintManager printer = (android.print.PrintManager) getSystemService(PRINT_SERVICE);
                    String name = "HAL Atlas review " + java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
                    printer.print(name, web.createPrintDocumentAdapter(name), null);
                } catch (RuntimeException error) {
                    send("file_error", object("message", "Android printing is unavailable."));
                }
            });
        }
        @JavascriptInterface public void exportCSV(String csv){runOnUiThread(()->exportDocument(csv,true));}
        @JavascriptInterface public void exportDiagnostics(String json){
            runOnUiThread(()->{
                if(!foreground || isFinishing())return;
                try {
                    android.content.pm.PackageInfo info=getPackageManager().getPackageInfo(getPackageName(),0);
                    JSONObject report=DiagnosticReport.build(json,info.versionName,info.versionCode,
                        android.os.Build.VERSION.SDK_INT,System.currentTimeMillis());
                    saveDocument(report.toString(2),"application/json","HAL-Atlas-diagnostics-"+java.time.LocalDate.now()+".json");
                } catch(Exception error) {
                    send("file_error",object("message","Redacted diagnostics could not be prepared."));
                }
            });
        }
        @JavascriptInterface public void importHistory() {
            runOnUiThread(() -> {
                if (!foreground) return;
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("*/*");
                pick.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/csv",
                        "text/comma-separated-values", "application/vnd.ms-excel", "text/plain",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"});
                try { startActivityForResult(pick, 43); } catch (RuntimeException e) {
                    send("file_error", object("message", "The Android document picker is unavailable."));
                }
            });
        }
        @JavascriptInterface public void importBackup(){runOnUiThread(()->{try{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/json");startActivityForResult(i,42);}catch(Exception e){send("file_error",object("message","A document picker is not available."));}});}
        @JavascriptInterface public void openTokenPage(){runOnUiThread(()->{
            try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://account.upstox.com/developer/apps")));}
            catch(Exception error){send("error",object("code","browser_unavailable"));}
        });}
    }
    @Override protected void onPause(){backgroundAt=android.os.SystemClock.elapsedRealtime();foreground=false;if(books!=null)books.clearRestoreReview();generation.incrementAndGet();invalidateAi("AI review cancelled when the app left the foreground.");client.cancel();cancelOffline();stopStream();super.onPause();if(web!=null){web.onPause();web.pauseTimers();}}
    @Override protected void onResume(){super.onResume();if(books!=null && books.requiresReopen(this)){recreate();return;}long awayMs=backgroundAt<0?0:Math.max(0,android.os.SystemClock.elapsedRealtime()-backgroundAt);backgroundAt=-1;foreground=true;lastRequest=0;lastNseRequest=0;researchRequests.clear();if(web!=null){web.onResume();web.resumeTimers();if(pageReady){openRequestedAiDesk();JSONObject resumed=object("state","resumed");try{resumed.put("awayMs",awayMs);}catch(Exception ignored){}send("lifecycle",resumed);offlineStatus();}}}
    @Override protected void onDestroy(){foreground=false;client.cancel();cancelOffline();streamGeneration.incrementAndGet();stream.shutdown();generation.incrementAndGet();invalidateAi("AI settings or the saved book changed. Review updated evidence before retrying.");executor.shutdownNow();researchExecutor.shutdownNow();nseExecutor.shutdownNow();aiExecutor.shutdownNow();offlineExecutor.shutdownNow();if (offlineFinbert!=null)offlineFinbert.close();if(web!=null){web.removeJavascriptInterface("HALNative");web.destroy();}if(books!=null)books.close();super.onDestroy();}
    @Override public void onBackPressed(){if(pageReady&&web!=null)web.evaluateJavascript("window.HALApp && window.HALApp.back()",null);else super.onBackPressed();}
}


