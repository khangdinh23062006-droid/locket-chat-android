package com.fpt.locketchat.calls;
import android.Manifest;
import android.app.*;
import android.os.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.webkit.*;
import android.media.AudioManager;
import org.json.*;
import io.socket.client.*;
import io.socket.emitter.Emitter;
import java.util.*;

public class CallActivity extends Activity {
 private WebView web;
 private String callId;
 private boolean video,joined,closed;
 private AudioManager audio;
 private int oldMode; private boolean oldSpeaker;
 private final Handler handler=new Handler(Looper.getMainLooper());
 private final Runnable timeout=()->{if(!joined){android.widget.Toast.makeText(this,"Không kết nối được máy chủ cuộc gọi",1).show();finish();}};
 private final Emitter.Listener signal=args->runOnUiThread(()->{
  JSONObject d=(JSONObject)args[0]; js("signal("+d.optInt("from")+","+d.optJSONObject("payload")+")");
 });
 private final Emitter.Listener left=args->runOnUiThread(()->js("left("+((JSONObject)args[0]).optInt("userId")+")"));
 private final Emitter.Listener disconnected=args->runOnUiThread(()->{android.widget.Toast.makeText(this,"Cuộc gọi bị ngắt kết nối",1).show();finish();});
 public void onCreate(Bundle b){
  super.onCreate(b);
  int owner=getSharedPreferences("locket_prefs",0).getInt("user_id",-1);
  if(owner<=0 || getIntent().getIntExtra("owner",owner)!=owner){finish();return;}
  if(CallManager.active!=null && CallManager.active!=this){finish();return;}
  CallManager.active=this;
  callId=getIntent().getStringExtra("call_id");video=getIntent().getBooleanExtra("video",false);
  if(callId!=null)getSystemService(NotificationManager.class).cancel(callId,7);
  audio=getSystemService(AudioManager.class);oldMode=audio.getMode();oldSpeaker=audio.isSpeakerphoneOn();
  getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  setVolumeControlStream(AudioManager.STREAM_VOICE_CALL);
  ArrayList<String> permissions=new ArrayList<>();
  if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)permissions.add(Manifest.permission.RECORD_AUDIO);
  if(video && checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)permissions.add(Manifest.permission.CAMERA);
  if(!permissions.isEmpty())requestPermissions(permissions.toArray(new String[0]),88);else init();
 }
 public void onRequestPermissionsResult(int r,String[] p,int[] result){
  super.onRequestPermissionsResult(r,p,result);
  if(r==88){for(int x:result)if(x!=PackageManager.PERMISSION_GRANTED){finish();return;}init();}
 }
 @android.annotation.SuppressLint({"SetJavaScriptEnabled","JavascriptInterface"})
 private void init(){
  CallManager.connect(this);if(CallManager.socket==null){finish();return;}
  audio.setMode(AudioManager.MODE_IN_COMMUNICATION);audio.setSpeakerphoneOn(video);
  web=new WebView(this);setContentView(web);
  web.getSettings().setJavaScriptEnabled(true);web.getSettings().setMediaPlaybackRequiresUserGesture(false);
  web.getSettings().setAllowFileAccess(false);web.getSettings().setAllowContentAccess(false);
  web.addJavascriptInterface(new Object(){
   @JavascriptInterface public void ready(){runOnUiThread(()->join());}
   @JavascriptInterface public void hangup(){runOnUiThread(()->finish());}
   @JavascriptInterface public void signal(String raw){
    try{JSONObject d=new JSONObject(raw);d.put("callId",callId);CallManager.socket.emit("call:signal",d);}catch(Exception ignored){}
   }
  },"Native");
  web.setWebChromeClient(new WebChromeClient(){
   public void onPermissionRequest(PermissionRequest request){
    if(!("https".equals(request.getOrigin().getScheme()) && "appassets.androidplatform.net".equals(request.getOrigin().getHost()))){request.deny();return;}
    ArrayList<String> allowed=new ArrayList<>();
    for(String r:request.getResources()){
     if(r.equals(PermissionRequest.RESOURCE_AUDIO_CAPTURE)&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)allowed.add(r);
     if(r.equals(PermissionRequest.RESOURCE_VIDEO_CAPTURE)&&video&&checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)allowed.add(r);
    }
    request.grant(allowed.toArray(new String[0]));
   }
  });
  web.setWebViewClient(new WebViewClient(){
   public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
    if(r.getUrl().toString().equals("https://appassets.androidplatform.net/call.html")){
     try{return new WebResourceResponse("text/html","UTF-8",getAssets().open("call.html"));}catch(Exception ignored){}
    }
    if("appassets.androidplatform.net".equals(r.getUrl().getHost()) && "/avatar".equals(r.getUrl().getPath())){
     String path=r.getUrl().getQueryParameter("path");
     if(path!=null && path.matches("/uploads/[a-zA-Z0-9_.-]+")){
      try{
       okhttp3.Response response=new okhttp3.OkHttpClient().newCall(new okhttp3.Request.Builder().url(com.fpt.locketchat.data.api.ApiClient.resolveUrl(path)).build()).execute();
       if(response.isSuccessful()&&response.body()!=null){
        byte[] bytes=response.body().bytes();String mime=response.header("Content-Type","image/jpeg");response.close();
        return new WebResourceResponse(mime,"UTF-8",new java.io.ByteArrayInputStream(bytes));
       }response.close();
      }catch(Exception ignored){}
     }
    }
    return new WebResourceResponse("text/plain","UTF-8",new java.io.ByteArrayInputStream(new byte[0]));
   }
   public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}
   public void onPageFinished(WebView v,String url){js("start("+video+")");}
  });
  CallManager.socket.on("call:signal",signal);CallManager.socket.on("call:left",left);
  CallManager.socket.on(Socket.EVENT_DISCONNECT,disconnected);
  web.loadUrl("https://appassets.androidplatform.net/call.html");
  handler.postDelayed(timeout,60000);
 }
 private void join(){
  if(closed)return;
  if(!CallManager.socket.connected()){CallManager.socket.once(Socket.EVENT_CONNECT,args->runOnUiThread(this::join));return;}
  try{
   if(callId==null){
    JSONObject data=new JSONObject().put("conversationId",getIntent().getIntExtra("conversation_id",0)).put("video",video);
    CallManager.socket.emit("call:start",data,(Ack)args->runOnUiThread(()->{
     JSONObject d=(JSONObject)args[0];if(closed){try{if(d.has("callId"))CallManager.socket.emit("call:leave",new JSONObject().put("callId",d.optString("callId")));}catch(Exception ignored){}return;}if(d.has("error")){fail(d.optString("error"));return;}callId=d.optString("callId");join();
    }));
   }else{
    CallManager.socket.emit("call:join",new JSONObject().put("callId",callId),(Ack)args->runOnUiThread(()->{
     if(closed)return;JSONObject d=(JSONObject)args[0];if(closed){try{if(d.has("callId"))CallManager.socket.emit("call:leave",new JSONObject().put("callId",d.optString("callId")));}catch(Exception ignored){}return;}if(d.has("error")){fail("Cuộc gọi đã kết thúc hoặc đã đủ 6 người");return;}
     joined=true;handler.removeCallbacks(timeout);js("profiles("+d.optJSONArray("profiles")+"); configure("+d.optJSONArray("iceServers")+","+d.optBoolean("relayOnly")+"); joined("+d.optJSONArray("peers")+")");
    }));
   }
  }catch(Exception e){fail("Không thể kết nối cuộc gọi");}
 }
 private void fail(String s){android.widget.Toast.makeText(this,s,1).show();finish();}
 private void js(String s){if(web!=null&&!closed)web.evaluateJavascript(s,null);}
 public void ended(String id){if(id.equals(callId))finish();}
 protected void onStop(){super.onStop();if(web!=null)finish();}
 protected void onDestroy(){
  handler.removeCallbacksAndMessages(null);
  if(web!=null){web.evaluateJavascript("stop()",null);web.removeJavascriptInterface("Native");web.destroy();web=null;}
  closed=true;
  if(CallManager.socket!=null){
   CallManager.socket.off("call:signal",signal);CallManager.socket.off("call:left",left);
   CallManager.socket.off(Socket.EVENT_DISCONNECT,disconnected);
   try{if(callId!=null)CallManager.socket.emit("call:leave",new JSONObject().put("callId",callId));}catch(Exception ignored){}
  }
  if(audio!=null){audio.setSpeakerphoneOn(oldSpeaker);audio.setMode(oldMode);}
  if(CallManager.active==this)CallManager.active=null;super.onDestroy();
 }
}
