package com.fpt.locketchat.data.user;

import android.content.SharedPreferences;
import com.fpt.locketchat.utils.ValidationUtils;

public final class SessionManager {
    private SessionManager() {}

    public static boolean isTokenValid(String token, long nowMillis) {
        return token != null && ValidationUtils.tokenExpiryMillis(token) > nowMillis;
    }

    public static void clear(SharedPreferences preferences) {
        preferences.edit().remove("token").remove("user_id").remove("user_name").remove("user_phone").apply();
    }
}
