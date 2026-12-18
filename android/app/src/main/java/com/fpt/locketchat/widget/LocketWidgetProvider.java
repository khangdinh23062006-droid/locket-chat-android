package com.fpt.locketchat.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.widget.RemoteViews;
import com.fpt.locketchat.R;
import com.fpt.locketchat.ui.auth.LoginActivity;
import com.google.gson.JsonObject;

public class LocketWidgetProvider extends AppWidgetProvider {
    private static final String REFRESH = "com.fpt.locketchat.widget.REFRESH";
    static final String CACHE = "widget_moment";
    static SharedPreferences session(Context context) {
        return context.getSharedPreferences("locket_prefs", Context.MODE_PRIVATE);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (REFRESH.equals(intent.getAction())) refresh(context);
        else super.onReceive(context, intent);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        refresh(context);
    }

    public static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        ComponentName provider = new ComponentName(context, LocketWidgetProvider.class);
        if (manager.getAppWidgetIds(provider).length == 0) return;
        if (!session(context).contains(CACHE)) render(context, null, null);
        if (session(context).contains("token")) WidgetPhotoJob.enqueue(context);
    }

    static void render(Context context, JsonObject moment, Bitmap bitmap) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_locket_layout);
        Intent open = new Intent(context, LoginActivity.class);
        if (moment != null) {
            int owner = session(context).getInt("user_id", -1);
            int id = moment.get("id").getAsInt();
            open = new Intent(context, WidgetPhotoActivity.class)
                    .setData(Uri.parse("orbit://moment/" + owner + "/" + id))
                    .putExtra("owner", owner).putExtra("moment", moment.toString());
            views.setImageViewBitmap(R.id.widget_image, bitmap);
            views.setViewVisibility(R.id.widget_image, android.view.View.VISIBLE);
            views.setViewVisibility(R.id.widget_placeholder, android.view.View.GONE);
            views.setTextViewText(R.id.widget_sender_name, field(moment, "sender_name"));
            views.setTextViewText(R.id.widget_caption, field(moment, "caption"));
            String date = field(moment, "created_at");
            try {
                date = android.text.format.DateUtils.formatDateTime(context,
                        java.time.Instant.parse(date).toEpochMilli(),
                        android.text.format.DateUtils.FORMAT_SHOW_DATE | android.text.format.DateUtils.FORMAT_SHOW_TIME);
            } catch (java.time.DateTimeException ignored) { }
            views.setTextViewText(R.id.widget_time, date);
        }
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        views.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(context, 0, open, flags));
        Intent refresh = new Intent(context, LocketWidgetProvider.class).setAction(REFRESH);
        views.setOnClickPendingIntent(R.id.widget_refresh, PendingIntent.getBroadcast(context, 1, refresh, flags));
        AppWidgetManager.getInstance(context).updateAppWidget(
                new ComponentName(context, LocketWidgetProvider.class), views);
    }

    static String field(JsonObject json, String name) {
        return json.has(name) && !json.get(name).isJsonNull() ? json.get(name).getAsString() : "";
    }
}
