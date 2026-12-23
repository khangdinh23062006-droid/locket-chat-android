package com.fpt.locketchat.calls;
import android.content.*;
import android.app.NotificationManager;
import org.json.JSONObject;
public class DeclineReceiver extends BroadcastReceiver {
 public void onReceive(Context context,Intent intent){
  String id=intent.getStringExtra("call_id");
  if(id==null)return;
  context.getSystemService(NotificationManager.class).cancel(id,7);
  CallManager.connect(context);
  if(CallManager.socket==null)return;
  PendingResult pending=goAsync();
  android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
  final boolean[] finished={false};
  Runnable done=()->{if(!finished[0]){finished[0]=true;pending.finish();}};
  handler.postDelayed(done,8000);
  Runnable send=()->{try{CallManager.socket.emit("call:decline",new JSONObject().put("callId",id),(io.socket.client.Ack)args->handler.post(done));}catch(Exception e){handler.post(done);}};
  if(CallManager.socket.connected())send.run();else CallManager.socket.once(io.socket.client.Socket.EVENT_CONNECT,args->send.run());
 }
}
