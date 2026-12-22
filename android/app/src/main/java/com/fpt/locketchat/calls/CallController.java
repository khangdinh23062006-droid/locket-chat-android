package com.fpt.locketchat.calls;

import android.content.*;
import android.media.*;
import android.os.*;
import androidx.lifecycle.MutableLiveData;
import com.fpt.locketchat.data.api.ApiClient;
import io.socket.client.*;
import org.json.*;
import org.webrtc.*;
import java.util.*;

public final class CallController {
    private static CallController instance;
    public static synchronized CallController get(Context context) { if(instance==null) instance=new CallController(context.getApplicationContext()); return instance; }
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    final MutableLiveData<String> state=new MutableLiveData<>("idle");
    private Socket socket;
    private String token, callId;
    String mode="audio", name="", status="";
    boolean incoming, muted, speaker, cameraOn=true;
    private boolean foreground, starting;
    private int requestSerial;
    private RtcPeer rtc;
    private VideoTrack remoteVideo;
    private JSONArray ice;
    private final List<JSONObject> waiting=new ArrayList<>();
    private final AudioManager audio;
    private int previousMode;
    private boolean previousSpeaker, audioChanged;
    private AudioFocusRequest focus;
    private Ringtone ringtone;
    private Runnable requestTimeout;
    boolean group;
    String participants="";
    private GroupAudio groupAudio;
    private final List<JSONObject> groupWaiting=new ArrayList<>();

    private CallController(Context context) { this.context=context; audio=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE); }
    private void publish(String value) { state.setValue(value); }
    boolean active() { return starting || callId!=null; }
    void foreground(boolean value) {
        foreground=value;
        String next=context.getSharedPreferences("locket_prefs",Context.MODE_PRIVATE).getString("token",null);
        if(!Objects.equals(token,next)) {
            hangup(); if(socket!=null) { socket.off(); socket.disconnect(); socket=null; } token=next;
        }
        if(token==null) return;
        if(socket==null && value) {
            try {
                IO.Options options=new IO.Options(); options.auth=Collections.singletonMap("token",token); options.forceNew=true;
                socket=IO.socket(ApiClient.getBaseHost(),options);
                Socket connection=socket;
                socket.on(Socket.EVENT_CONNECT,args->main.post(()->{ if(socket==connection) presence(); }));
                socket.on(Socket.EVENT_DISCONNECT,args->main.post(()->{ if(socket==connection && active()) finish("Mất kết nối cuộc gọi"); }));
                socket.on("call:incoming",args->main.post(()->{
                    if(socket!=connection) return;
                    JSONObject body=(JSONObject)args[0];
                    if(!foreground || active()) { socket.emit("call:end",RtcPeer.json("callId",body.optString("callId"))); return; }
                    group=false; participants="";
                    callId=body.optString("callId"); mode=body.optString("mode"); name=body.optString("callerName"); incoming=true;
                    muted=false; cameraOn=true; speaker=mode.equals("video"); status="Cuộc gọi đến"; publish("ringing");
                    try { ringtone=RingtoneManager.getRingtone(context,RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)); if(ringtone!=null) ringtone.play(); } catch(RuntimeException ignored) {}
                    context.startActivity(new Intent(context,CallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }));
                socket.on("call:accepted",args->main.post(()->{
                    if(socket==connection && matches(args) && !incoming) { stopRing(); status="Đang kết nối…"; publish("connecting"); setup(true); }
                }));
                socket.on("call:signal",args->main.post(()->{
                    if(socket!=connection || !matches(args)) return;
                    JSONObject data=((JSONObject)args[0]).optJSONObject("data");
                    if(data==null) return;
                    if(rtc==null) { if(waiting.size()<260) waiting.add(data); }
                    else receive(data);
                }));
                socket.on("call:ended",args->main.post(()->{ if(socket==connection && matches(args)) finish(reason(((JSONObject)args[0]).optString("reason"))); }));
                socket.on("groupcall:incoming",args->main.post(()->{
                    if(socket!=connection) return;
                    JSONObject body=(JSONObject)args[0];
                    if(!foreground || active()) { connection.emit("groupcall:end",RtcPeer.json("callId",body.optString("callId"))); return; }
                    group=true; participants=""; callId=body.optString("callId"); mode="audio"; name=body.optString("callerName"); incoming=true;
                    muted=false; speaker=true; status="Cuộc gọi nhóm đến"; publish("ringing");
                    try { ringtone=RingtoneManager.getRingtone(context,RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)); if(ringtone!=null) ringtone.play(); } catch(RuntimeException ignored) {}
                    context.startActivity(new Intent(context,CallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }));
                socket.on("groupcall:peers",args->main.post(()->{
                    if(socket==connection && group && matches(args) && groupAudio!=null) updateGroup(((JSONObject)args[0]).optJSONArray("participants"));
                }));
                socket.on("groupcall:signal",args->main.post(()->{
                    if(socket!=connection || !group || !matches(args)) return;
                    JSONObject body=(JSONObject)args[0];
                    if(groupAudio==null) { if(groupWaiting.size()<1600) groupWaiting.add(body); } else receiveGroup(body);
                }));
                socket.on("groupcall:ended",args->main.post(()->{ if(socket==connection && group && matches(args)) finish(reason(((JSONObject)args[0]).optString("reason"))); }));
                socket.connect();
            } catch(Exception e) { status="Không thể kết nối máy chủ cuộc gọi"; publish("ended"); }
        }
        presence();
        if(!value && active()) hangup();
    }
    private boolean matches(Object[] args) { return args.length>0 && args[0] instanceof JSONObject && callId!=null && callId.equals(((JSONObject)args[0]).optString("callId")); }
    private void presence() { if(socket!=null && socket.connected()) socket.emit("call:presence",RtcPeer.json("available",foreground)); }
    void start(int conversationId,String displayName,boolean video,boolean isGroup) {
        if(active()) return;
        group=isGroup; participants="";
        incoming=false; muted=false; cameraOn=true; speaker=video||group; mode=video&&!group?"video":"audio"; name=displayName;
        if(socket==null || !socket.connected()) { status="Chưa kết nối máy chủ. Hãy thử lại."; publish("ended"); return; }
        int serial=++requestSerial;
        Socket requestSocket=socket;
        starting=true; status="Đang gọi…"; publish("dialing");
        requestTimeout=()->{ if(starting) { finish("Máy chủ không phản hồi"); socket.disconnect(); socket.connect(); } };
        main.postDelayed(requestTimeout,12000);
        String prefix=group?"groupcall:":"call:";
        socket.emit(prefix+"start",RtcPeer.json("conversationId",conversationId,"mode",mode),(Ack)args->main.post(()->{
            JSONObject reply=args.length>0 && args[0] instanceof JSONObject?(JSONObject)args[0]:new JSONObject();
            if(!starting || serial!=requestSerial) { if(reply.optBoolean("ok")) requestSocket.emit(prefix+"end",RtcPeer.json("callId",reply.optString("callId"))); return; }
            main.removeCallbacks(requestTimeout); starting=false;
            if(!reply.optBoolean("ok")) { finish(reason(reply.optString("code"))); return; }
            callId=reply.optString("callId"); ice=reply.optJSONArray("iceServers");
            if(group) setupGroup(reply);
        }));
    }
    void accept() {
        if(callId==null || !incoming || !"ringing".equals(state.getValue())) return;
        stopRing(); status="Đang kết nối…"; publish("connecting"); String id=callId;
        socket.emit((group?"groupcall:":"call:")+"accept",RtcPeer.json("callId",id),(Ack)args->main.post(()->{
            if(!id.equals(callId)) return;
            JSONObject reply=args.length>0 && args[0] instanceof JSONObject?(JSONObject)args[0]:new JSONObject();
            if(!reply.optBoolean("ok")) { finish(reason(reply.optString("code"))); return; }
            ice=reply.optJSONArray("iceServers"); if(group) setupGroup(reply); else setup(false);
        }));
    }
    private void prepareAudio() {
            previousMode=audio.getMode(); previousSpeaker=audio.isSpeakerphoneOn(); audioChanged=true;
            focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setOnAudioFocusChangeListener(change->{ if(change==AudioManager.AUDIOFOCUS_LOSS || change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) main.post(()->hangup()); }).build();
            if(audio.requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED) throw new IllegalStateException("Audio focus unavailable");
            audio.setMode(AudioManager.MODE_IN_COMMUNICATION); audio.setSpeakerphoneOn(speaker);
    }
    private void setup(boolean offer) {
        if(rtc!=null || callId==null) return;
        String id=callId;
        try {
            prepareAudio();
            rtc=new RtcPeer(context,mode.equals("video"),ice,new RtcPeer.Events() {
                public void signal(JSONObject data) { main.post(()->{ if(id.equals(callId)) signalData(data); }); }
                public void connected() { main.post(()->{ if(id.equals(callId)) { status="Đã kết nối"; publish("active"); signalData(RtcPeer.json("type","connected")); } }); }
                public void failed() { main.post(()->{ if(id.equals(callId)) { sendEnd(); finish("Không kết nối được âm thanh/hình ảnh. Hãy kiểm tra mạng hoặc TURN."); } }); }
                public void remote(VideoTrack track) { main.post(()->{ if(id.equals(callId)) { remoteVideo=track; publish(state.getValue()); } }); }
            });
            rtc.mute(muted);
            if(!cameraOn) rtc.cameraEnabled(false);
            publish("connecting");
            for(JSONObject data:waiting) receive(data); waiting.clear();
            if(offer && rtc!=null) rtc.offer();
        } catch(Exception e) { sendEnd(); finish("Không mở được micro/camera hoặc cấu hình kết nối."); }
    }
    private void receive(JSONObject data) { try { rtc.receive(data); } catch(Exception e) { sendEnd(); finish("Tín hiệu cuộc gọi không hợp lệ"); } }
    private void signalData(JSONObject data) {
        if(socket==null || callId==null) return;
        String id=callId;
        socket.emit("call:signal",RtcPeer.json("callId",id,"data",data),(Ack)args->main.post(()->{
            if(id.equals(callId) && args.length>0 && args[0] instanceof JSONObject && !((JSONObject)args[0]).optBoolean("ok")) { sendEnd(); finish("Cuộc gọi không còn khả dụng"); }
        }));
    }
    private void setupGroup(JSONObject reply) {
        String id=callId;
        try {
            prepareAudio();
            groupAudio=new GroupAudio(context,reply.getInt("selfId"),ice,new GroupAudio.Events() {
                public void signal(int user,JSONObject data) {
                    if(!id.equals(callId)) return;
                    socket.emit("groupcall:signal",RtcPeer.json("callId",id,"toUserId",user,"data",data),(Ack)args->main.post(()->{
                        if(id.equals(callId) && args.length>0 && args[0] instanceof JSONObject && "FORBIDDEN".equals(((JSONObject)args[0]).optString("code"))) { sendEnd(); finish("Quyền tham gia cuộc gọi đã thay đổi"); }
                    }));
                }
                public void connected() { if(id.equals(callId)) { status="Đã kết nối cuộc gọi nhóm"; publish("active"); } }
                public void failed() { if(id.equals(callId)) { sendEnd(); finish("Không thể kết nối âm thanh nhóm. Hãy kiểm tra mạng/TURN."); } }
            });
            groupAudio.mute(muted); status="Đang kết nối / chờ thành viên…"; publish("connecting");
            updateGroup(reply.getJSONArray("participants"));
            for(JSONObject body:new ArrayList<>(groupWaiting)) if(groupAudio!=null) receiveGroup(body); groupWaiting.clear();
        } catch(Exception e) { sendEnd(); finish("Không mở được âm thanh cuộc gọi nhóm"); }
    }
    private void updateGroup(JSONArray list) {
        try {
            groupAudio.roster(list);
            List<String> names=new ArrayList<>(); for(int i=0;i<list.length();i++) names.add(list.getJSONObject(i).getString("name"));
            participants="Đang tham gia ("+names.size()+"/6):\n"+android.text.TextUtils.join("\n",names); publish(state.getValue());
        } catch(Exception e) { sendEnd(); finish("Không cập nhật được thành viên cuộc gọi"); }
    }
    private void receiveGroup(JSONObject body) { try { groupAudio.receive(body.getInt("fromUserId"),body.getJSONObject("data")); } catch(Exception e) { sendEnd(); finish("Tín hiệu nhóm không hợp lệ"); } }
    void toggleMute() { muted=!muted; if(rtc!=null) rtc.mute(muted); if(groupAudio!=null) groupAudio.mute(muted); publish(state.getValue()); }
    void toggleSpeaker() { speaker=!speaker; if(audioChanged) audio.setSpeakerphoneOn(speaker); publish(state.getValue()); }
    void toggleCamera() { cameraOn=!cameraOn; if(rtc!=null) rtc.cameraEnabled(cameraOn); publish(state.getValue()); }
    void switchCamera() { if(rtc!=null) rtc.switchCamera(); }
    RtcPeer peer() { return rtc; }
    VideoTrack remoteVideo() { return remoteVideo; }
    void hangup() { sendEnd(); if(active()) finish("Cuộc gọi đã kết thúc"); }
    private void sendEnd() { if(callId!=null && socket!=null) socket.emit((group?"groupcall:":"call:")+"end",RtcPeer.json("callId",callId)); }
    private void stopRing() { if(ringtone!=null) { ringtone.stop(); ringtone=null; } }
    private void finish(String message) {
        callId=null; starting=false; requestSerial++; if(requestTimeout!=null) main.removeCallbacks(requestTimeout);
        stopRing(); waiting.clear(); status=message; publish("ended");
        if(rtc!=null) { rtc.close(); rtc=null; } remoteVideo=null;
        groupWaiting.clear(); if(groupAudio!=null) { groupAudio.close(); groupAudio=null; }
        if(audioChanged) { audio.setSpeakerphoneOn(previousSpeaker); audio.setMode(previousMode); if(focus!=null) audio.abandonAudioFocusRequest(focus); audioChanged=false; }
    }
    private static String reason(String code) {
        switch(code) {
            case "OFFLINE": return "Người nhận chưa mở ứng dụng";
            case "BUSY": return "Người dùng đang có cuộc gọi khác";
            case "DECLINED": return "Người nhận từ chối cuộc gọi";
            case "NO_ANSWER": return "Không có trả lời";
            case "CANCELLED": return "Người gọi đã hủy";
            case "DISCONNECTED": return "Mất kết nối cuộc gọi";
            case "CONNECTION_TIMEOUT": return "Kết nối quá hạn. Hãy kiểm tra mạng hoặc TURN.";
            case "ANSWERED_ELSEWHERE": return "Đã trả lời trên thiết bị khác";
            case "FORBIDDEN": return "Bạn không có quyền tham gia cuộc gọi này";
            case "FULL": return "Cuộc gọi nhóm đã đủ 6 người";
            case "HANGUP": return "Cuộc gọi đã kết thúc";
            default: return "Không thể thực hiện cuộc gọi";
        }
    }
}
