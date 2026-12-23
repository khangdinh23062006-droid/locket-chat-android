package com.fpt.locketchat.ui.chat;
import android.app.Activity;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import com.fpt.locketchat.R;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.calls.CallManager;
import com.google.gson.JsonObject;
import retrofit2.*;
import io.socket.emitter.Emitter;
public final class ChatTheme {
 private Activity activity; private int id; private final MessageAdapter adapter;
 private boolean closed;
 private final String[] keys={"forest","ocean","lavender","rose","amber","slate"};
 private final String[] bg={"#F6F5EF","#EEF5FC","#F4EFFA","#FCF0F3","#FCF5E9","#EFF2F4"};
 private final String[] accent={"#205B50","#225E93","#674596","#983E62","#80531F","#415564"};
 private final Emitter.Listener event=args->{org.json.JSONObject data=(org.json.JSONObject)args[0];if(data.optInt("conversationId")==id)activity.runOnUiThread(()->load());};
 private final Emitter.Listener connected=args->activity.runOnUiThread(this::load);
 public ChatTheme(Activity a,int id,MessageAdapter adapter){
  activity=a;this.id=id;this.adapter=adapter;
  ImageButton button=new ImageButton(a);button.setImageResource(android.R.drawable.ic_menu_edit);
  button.setColorFilter(0xFF205B50);button.setBackgroundResource(R.drawable.bg_chat_action);
  int size=Math.round(48*a.getResources().getDisplayMetrics().density);
  button.setLayoutParams(new LinearLayout.LayoutParams(size,size));button.setPadding(size/4,size/4,size/4,size/4);
  boolean en=english();button.setContentDescription(en?"Conversation color":"Màu cuộc trò chuyện");
  button.setTooltipText(button.getContentDescription());button.setOnClickListener(v->choose());
  ViewGroup row=(ViewGroup)a.findViewById(R.id.btnLocation).getParent();row.addView(button,row.indexOfChild(a.findViewById(R.id.btnLocation)));
  CallManager.connect(a);
  if(CallManager.socket!=null){CallManager.socket.on("chat:theme",event);CallManager.socket.on(io.socket.client.Socket.EVENT_CONNECT,connected);}
  load();
 }
 private boolean english(){return "en".equals(activity.getResources().getConfiguration().getLocales().get(0).getLanguage());}
 private void load(){if(!closed)ApiClient.getService().getChatTheme(id).enqueue(callback(false));}
 private Callback<JsonObject> callback(boolean saving){return new Callback<JsonObject>(){
  public void onResponse(Call<JsonObject> c,Response<JsonObject> r){
   if(closed||activity.isDestroyed())return;
   if(r.isSuccessful()&&r.body()!=null&&r.body().has("data"))apply(r.body().getAsJsonObject("data").get("theme").getAsString());
   else if(saving)error();
  }
  public void onFailure(Call<JsonObject> c,Throwable e){if(saving&&!closed)error();}
 };}
 private void error(){Toast.makeText(activity,english()?"Could not save color. Try again.":"Không lưu được màu. Hãy thử lại.",Toast.LENGTH_SHORT).show();}
 private void choose(){
  com.fpt.locketchat.ui.OrbitChoices dialog=new com.fpt.locketchat.ui.OrbitChoices(activity,
    english()?"Conversation color":"Màu cuộc trò chuyện",
    english()?"Changes apply to everyone in this chat":"Màu được đồng bộ cho mọi người trong cuộc trò chuyện");
  String[] names=english()?new String[]{"Forest","Ocean","Lavender","Rose","Amber","Slate"}:new String[]{"Xanh rừng","Đại dương","Oải hương","Hồng","Hổ phách","Xám xanh"};
  String[] dots={"#8FC9AF","#83B6EC","#B7A2DF","#E79DBA","#E6C17F","#AABBC9"};
  for(int i=0;i<keys.length;i++){
   final int index=i;
   dialog.add(names[i],Color.parseColor(dots[i]),()->{
    JsonObject body=new JsonObject();body.addProperty("theme",keys[index]);
    ApiClient.getService().setChatTheme(id,body).enqueue(callback(true));
   });
  }
  dialog.show();
 } private void apply(String key){
  if(closed)return;int index=0;for(int i=0;i<keys.length;i++)if(keys[i].equals(key))index=i;
  int color=Color.parseColor(accent[index]);
  ((View)activity.findViewById(R.id.rvMessages).getParent()).setBackgroundColor(Color.parseColor(bg[index]));
  activity.findViewById(R.id.btnSend).setBackgroundTintList(android.content.res.ColorStateList.valueOf(color));
  adapter.setThemeColor(color);
 }
 public void close(){closed=true;if(CallManager.socket!=null){CallManager.socket.off("chat:theme",event);CallManager.socket.off(io.socket.client.Socket.EVENT_CONNECT,connected);}}
}
