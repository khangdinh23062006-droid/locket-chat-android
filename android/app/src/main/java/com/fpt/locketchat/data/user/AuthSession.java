package com.fpt.locketchat.data.user;

import com.fpt.locketchat.utils.ValidationUtils;
import com.google.gson.JsonObject;

/** Validated session returned by login or registration. */
public final class AuthSession {
    public final String token, name, phone;
    public final int userId;

    private AuthSession(String token, int userId, String name, String phone) {
        this.token = token;
        this.userId = userId;
        this.name = name;
        this.phone = phone;
    }

    public static AuthSession parse(JsonObject response, long now) {
        try {
            if (response == null || !response.has("success") || !response.get("success").getAsBoolean()
                    || !response.has("data") || !response.get("data").isJsonObject()) return null;
            JsonObject data = response.getAsJsonObject("data");
            if (!data.has("token") || data.get("token").isJsonNull()
                    || !data.has("user") || !data.get("user").isJsonObject()) return null;
            String token = data.get("token").getAsString();
            JsonObject user = data.getAsJsonObject("user");
            if (ValidationUtils.tokenExpiryMillis(token) <= now
                    || !user.has("id") || user.get("id").isJsonNull()
                    || !user.has("fullName") || user.get("fullName").isJsonNull()
                    || !user.has("phoneNumber") || user.get("phoneNumber").isJsonNull()) return null;
            int id = user.get("id").getAsInt();
            if (id <= 0) return null;
            return new AuthSession(token, id, user.get("fullName").getAsString(), user.get("phoneNumber").getAsString());
        } catch (RuntimeException malformed) {
            return null;
        }
    }
}
