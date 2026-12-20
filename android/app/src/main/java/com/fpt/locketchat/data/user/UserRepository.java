package com.fpt.locketchat.data.user;

import com.fpt.locketchat.data.api.ApiService;
import com.google.gson.JsonObject;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Call;

/** Single access point for account, profile, and friendship API operations. */
public class UserRepository {
    private final ApiService api;

    public UserRepository(ApiService api) { this.api = api; }

    public Call<JsonObject> login(JsonObject body) { return api.login(body); }
    public Call<JsonObject> register(JsonObject body) { return api.register(body); }
    public Call<JsonObject> getProfile() { return api.getMe(); }
    public Call<JsonObject> updateProfile(JsonObject body) { return api.updateProfile(body); }
    public Call<JsonObject> updateProfile(MultipartBody.Part avatar, RequestBody bio, RequestBody fullName) {
        return api.updateProfile(avatar, bio, fullName);
    }
    public Call<JsonObject> searchByPhone(String phone) { return api.searchByPhone(phone); }
    public Call<JsonObject> getFriends() { return api.getFriends(); }
    public Call<JsonObject> getFriendRequests() { return api.getFriendRequests(); }
    public Call<JsonObject> sendFriendRequest(JsonObject body) { return api.sendFriendRequest(body); }
    public Call<JsonObject> respondFriendRequest(int userId, String action) {
        return api.respondFriendRequest(userId, action);
    }
}
