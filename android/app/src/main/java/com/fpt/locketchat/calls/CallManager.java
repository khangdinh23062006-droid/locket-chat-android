package com.fpt.locketchat.calls;

import android.app.*;
import android.content.*;
import android.os.*;
import androidx.core.app.NotificationCompat;
import com.fpt.locketchat.data.api.ApiClient;
import io.socket.client.*;
import org.json.*;
import java.util.*;

public class CallManager extends Application implements Application.ActivityLifecycleCallbacks {
    public static Socket socket;
    public static CallActivity active;
    private static java.lang.ref.WeakReference<Activity> foreground = new java.lang.ref.WeakReference<>(null);
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static AlertDialog incomingDialog;
    private static String incomingId;
    private static android.media.Ringtone ringtone;
    private static void dismissIncoming(String id) {
        if (!Objects.equals(id,incomingId)) return;
        if (incomingDialog!=null) incomingDialog.dismiss();
        if (ringtone!=null) ringtone.stop();
        incomingDialog=null; ringtone=null; incomingId=null;
    }
    private static String token;
    private static Application app;
    public void onCreate() { super.onCreate(); app=this; androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(getSharedPreferences("locket_prefs",0).getString("app_lang","vi"))); registerActivityLifecycleCallbacks(this); }
    public static synchronized void connect(Context context) {
        String auth=context.getSharedPreferences("locket_prefs",0).getString("token",null);
        if (Objects.equals(token,auth) && socket!=null) { if(!socket.connected())socket.connect(); return; }
        if(socket!=null){socket.off();socket.disconnect();socket=null;}
        token=auth;
        if(auth==null){context.stopService(new Intent(context,CallWaitingService.class));return;}
        try {
            IO.Options options=new IO.Options(); options.forceNew=true;
            options.auth=Collections.singletonMap("token",auth);
            socket=IO.socket(ApiClient.getBaseHost(),options);
            socket.on("call:incoming",args->{
                JSONObject data=(JSONObject)args[0];
                incoming(context.getApplicationContext(),data.optString("callId"),data.optBoolean("video"));
            });
            socket.on("call:ended",args->{
                JSONObject data=(JSONObject)args[0];
                context.getSystemService(NotificationManager.class).cancel(data.optString("callId"),7);
                ui.post(()->dismissIncoming(data.optString("callId")));
                CallActivity current=active; if(current!=null)current.runOnUiThread(()->current.ended(data.optString("callId")));
            });
            socket.connect();
        }catch(Exception ignored){}
    }
    public static void incoming(Context c,String id,boolean video) {
        if(id==null)return;
        ui.post(()->{
            Activity a=foreground.get();
            if(a==null || a.isFinishing() || a.isDestroyed() || active!=null || incomingDialog!=null)return;
            incomingId=id;
            boolean en="en".equals(a.getResources().getConfiguration().getLocales().get(0).getLanguage());
            incomingDialog=new AlertDialog.Builder(a)
                .setTitle(video?(en?"Incoming video call":"Cuộc gọi video đến"):(en?"Incoming voice call":"Cuộc gọi thoại đến"))
                .setMessage(en?"Someone is calling you on Orbit":"Bạn có cuộc gọi đến trên Orbit")
                .setCancelable(false)
                .setPositiveButton(en?"Answer":"Trả lời",(d,w)->{
                    dismissIncoming(id);
                    c.getSystemService(NotificationManager.class).cancel(id,7);
                    a.startActivity(new Intent(a,CallActivity.class).putExtra("call_id",id).putExtra("video",video));
                })
                .setNegativeButton(en?"Decline":"Từ chối",(d,w)->{
                    dismissIncoming(id);
                    c.getSystemService(NotificationManager.class).cancel(id,7);
                    try{if(socket!=null)socket.emit("call:decline",new JSONObject().put("callId",id));}catch(Exception ignored){}
                }).create();
            incomingDialog.show();
            com.fpt.locketchat.ui.OrbitDialogs.style(incomingDialog,a);
            try{
                ringtone=android.media.RingtoneManager.getRingtone(a,android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE));
                if(ringtone!=null){if(Build.VERSION.SDK_INT>=28)ringtone.setLooping(true);ringtone.play();}
            }catch(Exception ignored){}
            ui.postDelayed(()->dismissIncoming(id),60000);
        });
        if(!id.matches("[a-f0-9-]{36}"))return;
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        NotificationChannel channel=new NotificationChannel("calls","Cuộc gọi đến",NotificationManager.IMPORTANCE_HIGH);
        channel.setSound(android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE),
            new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build());
        channel.enableVibration(true); nm.createNotificationChannel(channel);
        Intent open=new Intent(c,CallActivity.class).putExtra("call_id",id).putExtra("video",video)
            .putExtra("owner",c.getSharedPreferences("locket_prefs",0).getInt("user_id",-1));
        open.setData(android.net.Uri.parse("orbit://call/"+id));
        PendingIntent answer=PendingIntent.getActivity(c,0,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Intent reject=new Intent(c,DeclineReceiver.class).putExtra("call_id",id).setData(android.net.Uri.parse("orbit://decline/"+id));
        PendingIntent decline=PendingIntent.getBroadcast(c,0,reject,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        if(android.os.Build.VERSION.SDK_INT>=33 && c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return;
        Notification notification=new NotificationCompat.Builder(c,"calls")
            .setSmallIcon(android.R.drawable.sym_call_incoming).setContentTitle(video?"Cuộc gọi video đến":"Cuộc gọi thoại đến")
            .setContentText("Chạm để trả lời cuộc gọi Orbit").setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX).setContentIntent(answer)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel,"Từ chối",decline)
            .addAction(android.R.drawable.sym_call_incoming,"Trả lời",answer)
            .setTimeoutAfter(60000).setOnlyAlertOnce(true).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build();
        notification.flags |= Notification.FLAG_INSISTENT; nm.notify(id,7,notification);
    }
    public void onActivityResumed(Activity a){
 foreground=new java.lang.ref.WeakReference<>(a);connect(a);
 if(a.getSharedPreferences("locket_prefs",0).getString("token",null)!=null){
  try{a.startForegroundService(new Intent(a,CallWaitingService.class));}catch(RuntimeException e){android.util.Log.w("OrbitCalls","Call waiting service unavailable",e);}
  if(Build.VERSION.SDK_INT>=33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED
    && !a.getSharedPreferences("locket_prefs",0).getBoolean("call_notification_asked",false)){
   a.getSharedPreferences("locket_prefs",0).edit().putBoolean("call_notification_asked",true).apply();
   a.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},341);
  }
 }
}
    public void onActivityCreated(Activity a,Bundle b){}
    public void onActivityStarted(Activity a){}
    public void onActivityPaused(Activity a){if(foreground.get()==a)foreground.clear(); if(incomingDialog!=null)dismissIncoming(incomingId);}
    public void onActivityStopped(Activity a){}
    public void onActivitySaveInstanceState(Activity a,Bundle b){}
    public void onActivityDestroyed(Activity a){}
}
