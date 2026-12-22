package com.fpt.locketchat.calls;

import android.Manifest;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.filters.SdkSuppress;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.webrtc.VideoTrack;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

@SdkSuppress(minSdkVersion = 28)
public class RtcPeerTest {
    @Test public void audioPeersConnectAndRelease() throws Exception { loopback(false); }
    @Test public void videoPeersExchangeFramesAndRelease() throws Exception { loopback(true); }
    @Test public void threeAudioMembersConnectUsingOneMicrophonePerMember() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        InstrumentationRegistry.getInstrumentation().getUiAutomation().grantRuntimePermission(context.getPackageName(),Manifest.permission.RECORD_AUDIO);
        Handler main=new Handler(Looper.getMainLooper()); GroupAudio[] mesh=new GroupAudio[3];
        CountDownLatch ready=new CountDownLatch(1), connected=new CountDownLatch(6), closed=new CountDownLatch(1);
        AtomicReference<Throwable> error=new AtomicReference<>();
        main.post(()->{
            try {
                JSONArray roster=new JSONArray(); for(int i=1;i<=3;i++) roster.put(RtcPeer.json("userId",i,"name","Member "+i));
                for(int i=0;i<3;i++) {
                    final int self=i+1;
                    mesh[i]=new GroupAudio(context,self,new JSONArray(),new GroupAudio.Events() {
                        public void signal(int to,JSONObject data) { if(!"connected".equals(data.optString("type"))) main.post(()->{ try { mesh[to-1].receive(self,data); } catch(Exception e) { error.set(e); } }); }
                        public void connected() { connected.countDown(); }
                        public void failed() { error.set(new AssertionError("Group peer failed")); }
                    });
                }
                for(GroupAudio group:mesh) group.roster(roster);
            } catch(Throwable e) { error.set(e); } finally { ready.countDown(); }
        });
        try {
            assertTrue(ready.await(20,TimeUnit.SECONDS)); assertNull(error.get());
            assertTrue("Group links did not connect",connected.await(30,TimeUnit.SECONDS)); assertNull(error.get());
        } finally {
            main.post(()->{ try { for(GroupAudio group:mesh) if(group!=null) { group.mute(true); group.mute(false); group.close(); group.close(); } } finally { closed.countDown(); } });
            assertTrue(closed.await(15,TimeUnit.SECONDS));
        }
    }

    private void loopback(boolean video) throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        InstrumentationRegistry.getInstrumentation().getUiAutomation().grantRuntimePermission(context.getPackageName(),Manifest.permission.RECORD_AUDIO);
        InstrumentationRegistry.getInstrumentation().getUiAutomation().grantRuntimePermission(context.getPackageName(),Manifest.permission.CAMERA);
        Handler main=new Handler(Looper.getMainLooper());
        RtcPeer[] peers=new RtcPeer[2];
        CountDownLatch ready=new CountDownLatch(1), connected=new CountDownLatch(2), frames=new CountDownLatch(video?2:0), closed=new CountDownLatch(1);
        AtomicReference<Throwable> error=new AtomicReference<>();
        AtomicBoolean[] firstFrame={new AtomicBoolean(),new AtomicBoolean()}, firstConnection={new AtomicBoolean(),new AtomicBoolean()};
        main.post(()->{
            try {
                for(int i=0;i<2;i++) {
                    final int side=i;
                    peers[i]=new RtcPeer(context,video,new JSONArray(),new RtcPeer.Events() {
                        public void signal(JSONObject data) { main.post(()->{ try { if(peers[1-side]!=null) peers[1-side].receive(data); } catch(Exception e) { error.set(e); } }); }
                        public void connected() { if(firstConnection[side].compareAndSet(false,true)) connected.countDown(); }
                        public void failed() { error.compareAndSet(null,new AssertionError("Native peer failed")); }
                        public void remote(VideoTrack track) { track.addSink(frame->{ if(firstFrame[side].compareAndSet(false,true)) frames.countDown(); }); }
                    });
                }
                peers[0].offer();
            } catch(Throwable e) { error.set(e); }
            finally { ready.countDown(); }
        });
        try {
            assertTrue("Native setup timed out",ready.await(20,TimeUnit.SECONDS));
            assertNull("Native setup failed",error.get());
            assertTrue("ICE did not connect",connected.await(25,TimeUnit.SECONDS));
            assertTrue("Remote video frames were not received",frames.await(15,TimeUnit.SECONDS));
            assertNull("Negotiation failed",error.get());
        } finally {
            main.post(()->{ try {
                for(RtcPeer peer:peers) if(peer!=null) { peer.mute(true); peer.mute(false); peer.cameraEnabled(false); peer.close(); peer.close(); }
            } finally { closed.countDown(); } });
            assertTrue("Peer cleanup timed out",closed.await(15,TimeUnit.SECONDS));
        }
    }
}
