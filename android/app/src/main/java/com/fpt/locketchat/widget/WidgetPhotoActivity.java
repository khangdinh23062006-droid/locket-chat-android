package com.fpt.locketchat.widget;

import android.os.Bundle;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.fpt.locketchat.R;
import com.fpt.locketchat.data.api.ApiClient;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public class WidgetPhotoActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!hasSession()) { finish(); return; }
        String snapshot = getIntent().getStringExtra("moment");
        if (snapshot == null) { finish(); return; }
        JsonObject moment = new JsonParser().parse(snapshot).getAsJsonObject();
        setContentView(R.layout.activity_widget_photo);
        findViewById(R.id.close_photo).setOnClickListener(v -> finish());
        ((TextView) findViewById(R.id.photo_sender)).setText(LocketWidgetProvider.field(moment, "sender_name"));
        String caption = LocketWidgetProvider.field(moment, "caption");
        ((TextView) findViewById(R.id.photo_caption)).setText(caption);
        if (caption.trim().isEmpty()) findViewById(R.id.photo_caption_scroll).setVisibility(android.view.View.GONE);
        String createdAt = LocketWidgetProvider.field(moment, "created_at");
        TextView time = findViewById(R.id.photo_time);
        try {
            long timestamp = java.time.Instant.parse(createdAt).toEpochMilli();
            time.setText(android.text.format.DateUtils.formatDateTime(this, timestamp,
                    android.text.format.DateUtils.FORMAT_SHOW_DATE | android.text.format.DateUtils.FORMAT_SHOW_TIME));
        } catch (java.time.DateTimeException ignored) {
            time.setVisibility(android.view.View.GONE);
        }
        ImageView image = findViewById(R.id.photo);
        Glide.with(this).load(ApiClient.resolveUrl(moment.get("image_url").getAsString()))
                .diskCacheStrategy(DiskCacheStrategy.DATA).fitCenter().error(R.drawable.ic_orbit).into(image);
    }

    private boolean hasSession() {
        return LocketWidgetProvider.session(this).contains("token")
                && LocketWidgetProvider.session(this).getInt("user_id", -1) == getIntent().getIntExtra("owner", -2);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!hasSession()) finish();
    }
}
