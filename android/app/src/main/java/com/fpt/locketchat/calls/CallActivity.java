package com.fpt.locketchat.calls;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import org.webrtc.*;

public class CallActivity extends AppCompatActivity {
    private CallController calls;
    private TextView title,status,participants;
    private Button accept,end,mute,speaker,camera,flip;
    private LinearLayout videos;
    private SurfaceViewRenderer local,remote;
    private VideoTrack localTrack,remoteTrack;
    private boolean outgoingStarted;
    private final ActivityResultLauncher<String[]> permissions=registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),result->{
        if(hasPermissions()) proceed(); else { calls.hangup(); Toast.makeText(this,"Cần quyền micro/camera để gọi",Toast.LENGTH_LONG).show(); finish(); }
    });
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state); calls=CallController.get(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setVolumeControlStream(android.media.AudioManager.STREAM_VOICE_CALL);
        LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setPadding(20,30,20,24); root.setGravity(Gravity.CENTER_HORIZONTAL);
        title=new TextView(this); title.setTextSize(24); root.addView(title);
        status=new TextView(this); status.setTextSize(18); root.addView(status);
        participants=new TextView(this); participants.setTextSize(16); root.addView(participants);
        videos=new LinearLayout(this); videos.setOrientation(LinearLayout.VERTICAL); root.addView(videos,new LinearLayout.LayoutParams(-1,0,1));
        accept=button(root,"Trả lời",()->request());
        mute=button(root,"Tắt micro",()->calls.toggleMute()); speaker=button(root,"Loa ngoài",()->calls.toggleSpeaker());
        camera=button(root,"Tắt camera",()->calls.toggleCamera()); flip=button(root,"Đổi camera",()->calls.switchCamera());
        end=button(root,"Kết thúc",()->{calls.hangup();finish();}); setContentView(root);
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true) { @Override public void handleOnBackPressed() { calls.hangup(); finish(); } });
        calls.state.observe(this,this::render);
        if(getIntent().hasExtra("conversation_id") && !calls.active()) {
            outgoingStarted=true; calls.group=getIntent().getBooleanExtra("is_group",false); calls.mode=getIntent().getBooleanExtra("video",false)&&!calls.group?"video":"audio"; request();
        } else if(!calls.active()) finish();
    }
    private Button button(LinearLayout parent,String text,Runnable action) { Button b=new Button(this); b.setText(text); b.setAllCaps(false); parent.addView(b,new LinearLayout.LayoutParams(-1,-2)); b.setOnClickListener(v->action.run()); return b; }
    private boolean hasPermissions() { return ContextCompat.checkSelfPermission(this,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED &&
            (!calls.mode.equals("video") || ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED); }
    private void request() { if(hasPermissions()) proceed(); else permissions.launch(calls.mode.equals("video")?new String[]{Manifest.permission.RECORD_AUDIO,Manifest.permission.CAMERA}:new String[]{Manifest.permission.RECORD_AUDIO}); }
    private void proceed() {
        if(outgoingStarted) { outgoingStarted=false; calls.start(getIntent().getIntExtra("conversation_id",0),getIntent().getStringExtra("display_name"),getIntent().getBooleanExtra("video",false),getIntent().getBooleanExtra("is_group",false)); }
        else calls.accept();
    }
    private void render(String value) {
        title.setText((calls.group?"Gọi nhóm · ":calls.mode.equals("video")?"Gọi video · ":"Gọi thoại · ")+calls.name); status.setText(calls.status);
        participants.setText(value.equals("ended")?"":calls.participants); participants.setVisibility(calls.group?View.VISIBLE:View.GONE);
        boolean ringing=calls.incoming && value.equals("ringing"), live=value.equals("active") || value.equals("connecting");
        accept.setVisibility(ringing?View.VISIBLE:View.GONE); end.setText(ringing?"Từ chối":value.equals("ended")?"Đóng":"Kết thúc");
        mute.setVisibility(live?View.VISIBLE:View.GONE); speaker.setVisibility(live?View.VISIBLE:View.GONE);
        mute.setText(calls.muted?"Bật micro":"Tắt micro"); speaker.setText(calls.speaker?"Dùng loa trong":"Dùng loa ngoài");
        boolean video=live && calls.mode.equals("video"); camera.setVisibility(video?View.VISIBLE:View.GONE); flip.setVisibility(video?View.VISIBLE:View.GONE);
        camera.setText(calls.cameraOn?"Tắt camera":"Bật camera");
        if(value.equals("ended")) { releaseVideo(); return; }
        RtcPeer peer=calls.peer(); if(!video || peer==null) return;
        if(local==null) {
            remote=new SurfaceViewRenderer(this); local=new SurfaceViewRenderer(this);
            remote.init(peer.egl.getEglBaseContext(),null); local.init(peer.egl.getEglBaseContext(),null); local.setMirror(true);
            videos.addView(remote,new LinearLayout.LayoutParams(-1,0,2)); videos.addView(local,new LinearLayout.LayoutParams(-1,0,1));
            localTrack=peer.localVideo(); if(localTrack!=null) localTrack.addSink(local);
        }
        if(remoteTrack!=calls.remoteVideo()) { if(remoteTrack!=null) remoteTrack.removeSink(remote); remoteTrack=calls.remoteVideo(); if(remoteTrack!=null) remoteTrack.addSink(remote); }
    }
    private void releaseVideo() {
        if(localTrack!=null) localTrack.removeSink(local); if(remoteTrack!=null) remoteTrack.removeSink(remote);
        localTrack=null; remoteTrack=null;
        if(local!=null) { local.release(); local=null; } if(remote!=null) { remote.release(); remote=null; } videos.removeAllViews();
    }
    @Override protected void onResume() { super.onResume(); render(calls.state.getValue()); }
    @Override protected void onStop() { releaseVideo(); super.onStop(); }
    @Override protected void onDestroy() { releaseVideo(); super.onDestroy(); }
}
