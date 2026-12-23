package com.fpt.locketchat.calls;
import android.app.*;
import android.content.*;
import android.os.*;
import androidx.core.app.NotificationCompat;
public class CallWaitingService extends Service {
 public void onCreate(){
  super.onCreate();
  NotificationManager nm=getSystemService(NotificationManager.class);
  nm.createNotificationChannel(new NotificationChannel("call_waiting","Chờ cuộc gọi Orbit",NotificationManager.IMPORTANCE_LOW));
  Intent open=getPackageManager().getLaunchIntentForPackage(getPackageName());
  PendingIntent tap=PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
  boolean en="en".equals(getSharedPreferences("locket_prefs",0).getString("app_lang","vi"));
  Notification notification=new NotificationCompat.Builder(this,"call_waiting")
   .setSmallIcon(android.R.drawable.sym_call_incoming)
   .setContentTitle(en?"Orbit is waiting for calls":"Orbit đang chờ cuộc gọi")
   .setContentText(en?"Keep connected by USB while testing":"Giữ kết nối USB khi đang test")
   .setContentIntent(tap).setOngoing(true).setSilent(true).build();
  if(Build.VERSION.SDK_INT>=34)startForeground(404,notification,android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING);
  else startForeground(404,notification);
 }
 public int onStartCommand(Intent intent,int flags,int startId){
  if(getSharedPreferences("locket_prefs",0).getString("token",null)==null){stopSelf();return START_NOT_STICKY;}
  CallManager.connect(this);return START_STICKY;
 }
 public IBinder onBind(Intent intent){return null;}
}
