package com.fpt.locketchat.ui.meetups;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import com.bumptech.glide.Glide;
import com.bumptech.glide.request.FutureTarget;
import android.widget.RemoteViews;
import androidx.annotation.NonNull;
import androidx.core.app.JobIntentService;
import com.fpt.locketchat.R;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.ui.auth.LoginActivity;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import retrofit2.Response;

public class MeetupWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) { refresh(context); }

    public static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (manager.getAppWidgetIds(new ComponentName(context, MeetupWidget.class)).length == 0) return;
        render(context, null, null);
        if (context.getSharedPreferences("locket_prefs", Context.MODE_PRIVATE).contains("token"))
            JobIntentService.enqueueWork(context, Loader.class, 2049, new Intent());
    }

    private static void render(Context context, JsonObject meetup, Bitmap bitmap) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_meetup);
        if (meetup != null) {
            views.setImageViewBitmap(R.id.widgetMeetupImage, bitmap);
            views.setTextViewText(R.id.widgetMeetupTitle, meetup.get("title").getAsString());
            String time = meetup.get("starts_at").getAsString();
            try { time = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
                    .format(java.util.Date.from(java.time.Instant.parse(time))); }
            catch (java.time.DateTimeException ignored) {}
            views.setTextViewText(R.id.widgetMeetupDetails, meetup.get("place").getAsString() + "\n" + time);
        }
        Intent open = new Intent(context, meetup == null ? LoginActivity.class : MeetupsActivity.class);
        views.setOnClickPendingIntent(R.id.widgetMeetupRoot, PendingIntent.getActivity(context, 41, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        AppWidgetManager.getInstance(context).updateAppWidget(new ComponentName(context, MeetupWidget.class), views);
    }

    public static class Loader extends JobIntentService {
        @Override protected void onHandleWork(@NonNull Intent intent) {
            String token = getSharedPreferences("locket_prefs", MODE_PRIVATE).getString("token", null);
            if (token == null) return;
            try {
                Response<JsonObject> response = ApiClient.getService().getMeetups("Bearer " + token).execute();
                if (response.isSuccessful() && response.body() != null) {
                    JsonArray meetups = response.body().getAsJsonArray("data");
                    JsonObject meetup = null;
                    for (com.google.gson.JsonElement entry : meetups) {
                        JsonObject candidate = entry.getAsJsonObject();
                        try {
                            if (java.time.Instant.parse(candidate.get("starts_at").getAsString()).toEpochMilli() >= System.currentTimeMillis()) {
                                meetup = candidate;
                                break;
                            }
                        } catch (java.time.DateTimeException ignored) {}
                    }
                    final JsonObject selected = meetup;
                    Bitmap bitmap = null;
                    if (meetup != null) {
                        FutureTarget<Bitmap> target = Glide.with(getApplicationContext()).asBitmap()
                                .load(new com.bumptech.glide.load.model.GlideUrl(
                                        ApiClient.resolveUrl(meetup.get("image_url").getAsString()),
                                        new com.bumptech.glide.load.model.LazyHeaders.Builder()
                                                .addHeader("Authorization", "Bearer " + token).build()))
                                .centerCrop().submit(160, 160);
                        try { bitmap = target.get().copy(Bitmap.Config.ARGB_8888, false); }
                        finally { Glide.with(getApplicationContext()).clear(target); }
                    }
                    final Bitmap photo = bitmap;
                    new Handler(Looper.getMainLooper()).post(() -> {
                        if (token.equals(getSharedPreferences("locket_prefs", MODE_PRIVATE).getString("token", null)))
                            render(this, selected, photo);
                    });
                }
            } catch (Exception ignored) {}
        }
    }
}
