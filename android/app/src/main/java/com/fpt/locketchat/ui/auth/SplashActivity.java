package com.fpt.locketchat.ui.auth;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import androidx.appcompat.app.AppCompatActivity;
import com.fpt.locketchat.R;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.data.user.SessionManager;
import com.fpt.locketchat.ui.main.MainActivity;
import com.fpt.locketchat.utils.LocaleUtils;

public class SplashActivity extends AppCompatActivity {
    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(LocaleUtils.apply(base)); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_splash);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (isFinishing() || isDestroyed()) return;
            String token = getSharedPreferences("locket_prefs", MODE_PRIVATE).getString("token", null);
            Intent destination;
            if (SessionManager.isTokenValid(token, System.currentTimeMillis())) {
                ApiClient.setAuthToken(token);
                destination = new Intent(this, MainActivity.class);
            } else {
                SessionManager.clear(getSharedPreferences("locket_prefs", MODE_PRIVATE));
                ApiClient.setAuthToken(null);
                destination = new Intent(this, LoginActivity.class);
            }
            startActivity(destination);
            finish();
        }, 250);
    }
}
