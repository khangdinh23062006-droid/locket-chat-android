package com.fpt.locketchat.push;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.util.Log;
import androidx.core.app.NotificationCompat;
import com.fpt.locketchat.R;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.ui.chat.ChatActivity;
import com.fpt.locketchat.widget.LocketWidgetProvider;
import com.fpt.locketchat.widget.WidgetPhotoActivity;
import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import com.google.gson.JsonObject;
import java.util.Map;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class OrbitMessaging extends FirebaseMessagingService {
    private static SharedPreferences session(Context context) {
        return context.getSharedPreferences("locket_prefs", MODE_PRIVATE);
    }

    private static void channels(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("photo", context.getString(R.string.push_photos), NotificationManager.IMPORTANCE_DEFAULT));
        manager.createNotificationChannel(new NotificationChannel("chat", context.getString(R.string.push_chats), NotificationManager.IMPORTANCE_DEFAULT));
    }

    public static void onSignedIn(Activity activity) {
        if (FirebaseApp.getApps(activity).isEmpty()) return;
        channels(activity);
        if (Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !session(activity).getBoolean("push_permission_asked", false)) {
            session(activity).edit().putBoolean("push_permission_asked", true).apply();
            activity.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 340);
        }
        FirebaseMessaging.getInstance().getToken().addOnSuccessListener(token -> register(activity, token));
    }

    @Override public void onNewToken(String token) { register(this, token); }

    private static void register(Context context, String token) {
        String auth = session(context).getString("token", null);
        if (auth == null) return;
        session(context).edit().putString("push_token", token).apply();
        JsonObject body = new JsonObject();
        body.addProperty("token", token);
        send(ApiClient.getService().registerDevice("Bearer " + auth, body));
    }

    private static void send(Call<Void> request) {
        request.enqueue(new Callback<Void>() {
            public void onResponse(Call<Void> call, Response<Void> response) {
                if (!response.isSuccessful()) Log.w("OrbitPush", "Device update HTTP " + response.code());
            }
            public void onFailure(Call<Void> call, Throwable error) { Log.w("OrbitPush", "Device update unavailable"); }
        });
    }

    public static void onSignedOut(Context context) {
        context.getSystemService(NotificationManager.class).cancelAll();
        String token = session(context).getString("push_token", null);
        String auth = session(context).getString("token", null);
        if (token == null || auth == null) return;
        JsonObject body = new JsonObject();
        body.addProperty("token", token);
        send(ApiClient.getService().removeDevice("Bearer " + auth, body));
    }

    @Override public void onMessageReceived(RemoteMessage message) {
        Map<String,String> data = message.getData();
        int owner = session(this).getInt("user_id", -1);
        if (owner <= 0 || !String.valueOf(owner).equals(data.get("owner")) || !session(this).contains("token")) return;
        String type = data.get("type");
        if ("call".equals(type)) {
            try { if (Long.parseLong(data.get("expires")) < System.currentTimeMillis()) return; }
            catch (Exception e) { return; }
            com.fpt.locketchat.calls.CallManager.incoming(this,data.getOrDefault("callId",""),"true".equals(data.get("video")));
            return;
        }
        if ("call_end".equals(type)) {
            getSystemService(NotificationManager.class).cancel(data.getOrDefault("callId",""),7);
            return;
        }
        String id = data.get("id");
        if (id == null || !id.matches("[1-9][0-9]*")) return;
        String sender = data.get("sender");
        Intent open;
        int title;
        if ("photo".equals(type)) {
            LocketWidgetProvider.refresh(this);
            if (data.get("image") == null) return;
            JsonObject moment = new JsonObject();
            moment.addProperty("id", id);
            moment.addProperty("image_url", data.get("image"));
            moment.addProperty("sender_name", sender);
            moment.addProperty("caption", data.get("caption"));
            open = new Intent(this, WidgetPhotoActivity.class).putExtra("owner", owner).putExtra("moment", moment.toString());
            title = R.string.push_photos;
        } else if ("chat".equals(type)) {
            com.fpt.locketchat.ui.meetups.MeetupWidget.refresh(this);
            int conversation;
            try { conversation = Integer.parseInt(data.get("conversation")); }
            catch (NumberFormatException e) { return; }
            if (conversation <= 0) return;
            open = new Intent(this, ChatActivity.class).putExtra("push_owner", owner)
                    .putExtra("conversation_id", conversation).putExtra("display_name", getString(R.string.push_chats));
            title = R.string.push_chats;
        } else return;
        channels(this);
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) return;
        String key = owner + "/" + type + "/" + id;
        open.setData(Uri.parse("orbit://push/" + key));
        PendingIntent tap = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        manager.notify(key, 0, new NotificationCompat.Builder(this, type)
                .setSmallIcon(android.R.drawable.ic_dialog_email).setContentTitle(getString(title))
                .setContentText(sender).setContentIntent(tap).setAutoCancel(true).setOnlyAlertOnce(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build());
    }
}
