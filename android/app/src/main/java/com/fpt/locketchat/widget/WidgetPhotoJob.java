package com.fpt.locketchat.widget;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.util.Log;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.FutureTask;
import androidx.annotation.NonNull;
import androidx.core.app.JobIntentService;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.request.FutureTarget;
import com.fpt.locketchat.data.api.ApiClient;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import retrofit2.Response;

public class WidgetPhotoJob extends JobIntentService {
    static void enqueue(Context context) {
        enqueueWork(context, WidgetPhotoJob.class, 2048, new Intent());
    }

    @Override
    protected void onHandleWork(@NonNull Intent intent) {
        SharedPreferences prefs = LocketWidgetProvider.session(this);
        String token = prefs.getString("token", null);
        if (token == null) return;
        String previous = prefs.getString(LocketWidgetProvider.CACHE, null);
        try {
            if (previous != null) display(new JsonParser().parse(previous).getAsJsonObject(), token, true);
            Response<JsonObject> result = ApiClient.getService().getFriendWidgetMoment("Bearer " + token).execute();
            if (!result.isSuccessful() || result.body() == null) return;
            JsonObject body = result.body();
            if (!body.has("data")) return;
            if (body.get("data").isJsonNull()) {
                publish(token, null, null);
            } else {
                display(body.getAsJsonObject("data"), token, false);
            }
        } catch (Exception e) {
            Log.w("OrbitWidget", "Widget refresh unavailable", e);
        }
    }

    private void display(JsonObject moment, String token, boolean cached) throws Exception {
        FutureTarget<Bitmap> target = Glide.with(getApplicationContext()).asBitmap()
                .load(ApiClient.imageModel(moment.get("image_url").getAsString(), token))
                .diskCacheStrategy(DiskCacheStrategy.DATA).onlyRetrieveFromCache(cached)
                .centerCrop().submit(320, 320);
        try {
            Bitmap bitmap = target.get();
            publish(token, moment, bitmap);
        } catch (java.util.concurrent.ExecutionException e) {
            if (!cached) throw e;
        } finally {
            Glide.with(getApplicationContext()).clear(target);
        }
    }

    // Serialize publication with sign-in/sign-out on the main thread.
    private void publish(String token, JsonObject moment, Bitmap bitmap) throws Exception {
        FutureTask<Void> update = new FutureTask<>(() -> {
            SharedPreferences prefs = LocketWidgetProvider.session(this);
            if (token.equals(prefs.getString("token", null))) {
                SharedPreferences.Editor editor = prefs.edit();
                if (moment == null) editor.remove(LocketWidgetProvider.CACHE);
                else editor.putString(LocketWidgetProvider.CACHE, moment.toString());
                editor.apply();
                LocketWidgetProvider.render(this, moment, bitmap);
            }
            return null;
        });
        new Handler(Looper.getMainLooper()).post(update);
        update.get();
    }
}
