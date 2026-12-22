package com.fpt.locketchat.calls;

import android.content.Context;
import org.json.*;
import org.webrtc.*;
import java.util.*;
import java.util.function.Consumer;

final class RtcPeer {
    private static boolean initialized;
    private static synchronized void initialize(Context context) {
        if(!initialized) { PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions()); initialized=true; }
    }
    interface Events { void signal(JSONObject data); void connected(); void failed(); void remote(VideoTrack track); }
    static final class SharedAudio {
        final EglBase egl = EglBase.create();
        final PeerConnectionFactory factory;
        final AudioSource source;
        final AudioTrack track;
        SharedAudio(Context context) {
            initialize(context);
            org.webrtc.audio.JavaAudioDeviceModule adm = org.webrtc.audio.JavaAudioDeviceModule.builder(context).createAudioDeviceModule();
            try { factory = PeerConnectionFactory.builder().setAudioDeviceModule(adm)
                    .setVideoEncoderFactory(new DefaultVideoEncoderFactory(egl.getEglBaseContext(), true, true))
                    .setVideoDecoderFactory(new DefaultVideoDecoderFactory(egl.getEglBaseContext())).createPeerConnectionFactory(); }
            finally { adm.release(); }
            source=factory.createAudioSource(new MediaConstraints()); track=factory.createAudioTrack("orbit_audio",source);
        }
        void close() { track.dispose(); source.dispose(); factory.dispose(); egl.release(); }
    }
    final EglBase egl;
    private final SharedAudio media;
    private final boolean ownsMedia;
    private final Events events;
    private final PeerConnectionFactory factory;
    private PeerConnection peer;
    private AudioTrack audio;
    private VideoSource videoSource;
    private VideoTrack video;
    private CameraVideoCapturer camera;
    private SurfaceTextureHelper texture;
    private final List<IceCandidate> candidates = new ArrayList<>();
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean remoteReady;
    private volatile boolean closed;

    RtcPeer(Context context, boolean withVideo, JSONArray servers, Events events) throws Exception {
        this(context,withVideo,servers,events,null);
    }
    RtcPeer(Context context, boolean withVideo, JSONArray servers, Events events, SharedAudio shared) throws Exception {
        this.events = events;
        ownsMedia=shared==null; media=ownsMedia?new SharedAudio(context):shared;
        factory=media.factory; egl=media.egl; audio=media.track;
        try {
            List<PeerConnection.IceServer> ice = new ArrayList<>();
            for (int i=0;i<servers.length();i++) {
                JSONObject s=servers.getJSONObject(i); Object urls=s.get("urls"); List<String> list=new ArrayList<>();
                if (urls instanceof JSONArray) for(int j=0;j<((JSONArray)urls).length();j++) list.add(((JSONArray)urls).getString(j));
                else list.add(urls.toString());
                ice.add(PeerConnection.IceServer.builder(list).setUsername(s.optString("username", ""))
                        .setPassword(s.optString("credential", "")).createIceServer());
            }
            PeerConnection.RTCConfiguration config = new PeerConnection.RTCConfiguration(ice);
            config.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
            peer = factory.createPeerConnection(config, new PeerConnection.Observer() {
                public void onSignalingChange(PeerConnection.SignalingState s) {}
                public void onIceConnectionChange(PeerConnection.IceConnectionState s) {
                    if(s==PeerConnection.IceConnectionState.CONNECTED || s==PeerConnection.IceConnectionState.COMPLETED) events.connected();
                    if(s==PeerConnection.IceConnectionState.FAILED) events.failed();
                }
                public void onConnectionChange(PeerConnection.PeerConnectionState s) { if(s==PeerConnection.PeerConnectionState.FAILED) events.failed(); }
                public void onIceConnectionReceivingChange(boolean receiving) {}
                public void onIceGatheringChange(PeerConnection.IceGatheringState s) {}
                public void onIceCandidate(IceCandidate c) { events.signal(json("type","candidate","candidate",c.sdp,"sdpMid",c.sdpMid,"sdpMLineIndex",c.sdpMLineIndex)); }
                public void onIceCandidatesRemoved(IceCandidate[] c) {}
                public void onAddStream(MediaStream s) {}
                public void onRemoveStream(MediaStream s) {}
                public void onDataChannel(DataChannel c) {}
                public void onRenegotiationNeeded() {}
                public void onAddTrack(RtpReceiver receiver, MediaStream[] streams) { if(receiver.track() instanceof VideoTrack) events.remote((VideoTrack)receiver.track()); }
                public void onTrack(RtpTransceiver transceiver) { if(transceiver.getReceiver().track() instanceof VideoTrack) events.remote((VideoTrack)transceiver.getReceiver().track()); }
            });
            if(peer==null) throw new IllegalStateException("Peer connection unavailable");
            peer.addTrack(audio, Collections.singletonList("orbit"));
            if(withVideo) {
                CameraEnumerator enumerator=new Camera2Enumerator(context);
                for(String name:enumerator.getDeviceNames()) if(enumerator.isFrontFacing(name)) { camera=enumerator.createCapturer(name,null); if(camera!=null) break; }
                if(camera==null) for(String name:enumerator.getDeviceNames()) { camera=enumerator.createCapturer(name,null); if(camera!=null) break; }
                if(camera==null) throw new IllegalStateException("Camera unavailable");
                videoSource=factory.createVideoSource(false);
                texture=SurfaceTextureHelper.create("OrbitCamera",egl.getEglBaseContext());
                camera.initialize(texture,context,videoSource.getCapturerObserver()); camera.startCapture(640,480,30);
                video=factory.createVideoTrack("orbit_video",videoSource); peer.addTrack(video,Collections.singletonList("orbit"));
            }
        } catch(Exception e) { close(); throw e; }
    }
    static JSONObject json(Object... pairs) {
        JSONObject o=new JSONObject(); try { for(int i=0;i<pairs.length;i+=2) o.put((String)pairs[i],pairs[i+1]==null?JSONObject.NULL:pairs[i+1]); }
        catch(JSONException e) { throw new IllegalArgumentException(e); } return o;
    }
    private SdpObserver observer(Consumer<SessionDescription> created, Runnable set) {
        return new SdpObserver() {
            public void onCreateSuccess(SessionDescription s) { main.post(()->{ if(!closed) created.accept(s); }); }
            public void onSetSuccess() { main.post(()->{ if(!closed) set.run(); }); }
            public void onCreateFailure(String e) { if(!closed) events.failed(); }
            public void onSetFailure(String e) { if(!closed) events.failed(); }
        };
    }
    void offer() { create(true); }
    private void create(boolean offer) {
        SdpObserver callback=observer(s -> peer.setLocalDescription(observer(ignored->{},()->events.signal(json("type",s.type.canonicalForm(),"sdp",s.description))),s),()->{});
        if(offer) peer.createOffer(callback,new MediaConstraints()); else peer.createAnswer(callback,new MediaConstraints());
    }
    void receive(JSONObject data) throws JSONException {
        String type=data.getString("type");
        if(type.equals("candidate")) {
            IceCandidate c=new IceCandidate(data.isNull("sdpMid")?null:data.getString("sdpMid"),data.getInt("sdpMLineIndex"),data.getString("candidate"));
            synchronized(candidates) { if(remoteReady) peer.addIceCandidate(c); else candidates.add(c); }
        } else {
            SessionDescription s=new SessionDescription(SessionDescription.Type.fromCanonicalForm(type),data.getString("sdp"));
            peer.setRemoteDescription(observer(ignored->{},()->{
                synchronized(candidates) { remoteReady=true; for(IceCandidate c:candidates) peer.addIceCandidate(c); candidates.clear(); }
                if(type.equals("offer")) create(false);
            }),s);
        }
    }
    void mute(boolean muted) { if(audio!=null) audio.setEnabled(!muted); }
    void cameraEnabled(boolean enabled) {
        if(video!=null) video.setEnabled(enabled);
        if(camera!=null) try { if(enabled) camera.startCapture(640,480,30); else camera.stopCapture(); }
        catch(InterruptedException e) { Thread.currentThread().interrupt(); events.failed(); }
        catch(RuntimeException e) { events.failed(); }
    }
    void switchCamera() { if(camera!=null) camera.switchCamera(null); }
    VideoTrack localVideo() { return video; }
    void close() {
        if(closed) return; closed=true;
        if(camera!=null) { try { camera.stopCapture(); } catch(InterruptedException e) { Thread.currentThread().interrupt(); } camera.dispose(); }
        if(peer!=null) { peer.close(); peer.dispose(); }
        if(video!=null) video.dispose();
        if(videoSource!=null) videoSource.dispose();
        if(texture!=null) texture.dispose(); if(ownsMedia) media.close();
    }
}
