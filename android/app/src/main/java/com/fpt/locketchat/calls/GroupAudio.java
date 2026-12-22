package com.fpt.locketchat.calls;

import android.content.Context;
import android.os.*;
import org.json.*;
import org.webrtc.VideoTrack;
import java.util.*;

final class GroupAudio {
    interface Events { void signal(int userId, JSONObject data); void connected(); void failed(); }
    private final Context context;
    private final int selfId;
    private final JSONArray ice;
    private final Events events;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final RtcPeer.SharedAudio media;
    private final Map<Integer,RtcPeer> peers=new HashMap<>();
    private boolean closed;
    GroupAudio(Context context,int selfId,JSONArray ice,Events events) {
        this.context=context; this.selfId=selfId; this.ice=ice; this.events=events; media=new RtcPeer.SharedAudio(context);
    }
    void roster(JSONArray list) throws Exception {
        Set<Integer> ids=new HashSet<>(); for(int i=0;i<list.length();i++) ids.add(list.getJSONObject(i).getInt("userId"));
        for(Integer id:new ArrayList<>(peers.keySet())) if(!ids.contains(id)) peers.remove(id).close();
        for(int id:ids) if(id!=selfId && !peers.containsKey(id)) {
            RtcPeer[] holder=new RtcPeer[1];
            RtcPeer peer=new RtcPeer(context,false,ice,new RtcPeer.Events() {
                private boolean connected;
                private void post(Runnable r) { main.post(()->{ if(!closed && peers.get(id)==holder[0]) r.run(); }); }
                public void signal(JSONObject data) { post(()->events.signal(id,data)); }
                public void connected() { post(()->{ if(!connected) { connected=true; events.connected(); events.signal(id,RtcPeer.json("type","connected")); } }); }
                public void failed() { post(()->events.failed()); }
                public void remote(VideoTrack track) {}
            },media);
            holder[0]=peer; peers.put(id,peer); if(selfId<id) peer.offer();
        }
    }
    void receive(int from,JSONObject data) throws Exception { RtcPeer peer=peers.get(from); if(peer!=null) peer.receive(data); }
    void mute(boolean muted) { media.track.setEnabled(!muted); }
    void close() { if(closed) return; closed=true; for(RtcPeer p:peers.values()) p.close(); peers.clear(); media.close(); }
}
