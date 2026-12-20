package com.fpt.locketchat.data.api;

import com.fpt.locketchat.data.model.Conversation;
import com.fpt.locketchat.data.model.Message;
import com.fpt.locketchat.data.model.Moment;
import com.fpt.locketchat.data.model.User;
import com.google.gson.JsonObject;
import java.util.List;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.http.*;

public interface ApiService {

    @PUT("push/device")
    Call<Void> registerDevice(@Header("Authorization") String auth, @Body JsonObject body);

    @HTTP(method = "DELETE", path = "push/device", hasBody = true)
    Call<Void> removeDevice(@Header("Authorization") String auth, @Body JsonObject body);

    @POST("location/conversations/{id}")
    Call<JsonObject> startLocation(@Path("id") int conversationId, @Body JsonObject location);

    @PUT("location/{id}")
    Call<Void> updateLocation(@Path("id") long shareId, @Body JsonObject location);

    @GET("location/conversations/{id}")
    Call<JsonObject> getLocations(@Path("id") int conversationId);

    @DELETE("location/{id}")
    Call<Void> stopLocation(@Path("id") long shareId);

    @GET("meetups")
    Call<JsonObject> getMeetups();

    @GET("meetups")
    Call<JsonObject> getMeetups(@Header("Authorization") String authorization);

    @Multipart
    @POST("meetups")
    Call<JsonObject> createMeetup(@Part MultipartBody.Part image, @Part("conversationId") RequestBody conversationId,
            @Part("title") RequestBody title, @Part("place") RequestBody place, @Part("startsAt") RequestBody startsAt,
            @Part("clientRequestId") RequestBody clientRequestId);

    @PUT("meetups/{id}/response")
    Call<Void> respondMeetup(@Path("id") int id, @Body JsonObject response);

    // Auth
    @POST("auth/login")
    Call<JsonObject> login(@Body JsonObject body);

    @POST("auth/register")
    Call<JsonObject> register(@Body JsonObject body);

    @GET("auth/me")
    Call<JsonObject> getMe();

    // User & Friends
    @GET("users/search")
    Call<JsonObject> searchByPhone(@Query("phone") String phone);

    @GET("users/friends")
    Call<JsonObject> getFriends();

    @POST("users/friends")
    Call<JsonObject> addFriend(@Body JsonObject body);

    @GET("users/friends/requests")
    Call<JsonObject> getFriendRequests();

    @POST("users/friends/requests")
    Call<JsonObject> sendFriendRequest(@Body JsonObject body);

    @POST("users/friends/requests/{userId}/{action}")
    Call<JsonObject> respondFriendRequest(@Path("userId") int userId, @Path("action") String action);

    @PUT("users/profile")
    Call<JsonObject> updateProfile(@Body JsonObject body);

    @Multipart
    @PUT("users/profile")
    Call<JsonObject> updateProfile(
            @Part MultipartBody.Part avatar,
            @Part("bio") RequestBody bio,
            @Part("fullName") RequestBody fullName
    );

    // Chat
    @GET("chat/conversations")
    Call<JsonObject> getConversations();

    @POST("chat/direct")
    Call<JsonObject> getOrCreateDirectChat(@Body JsonObject body);

    @POST("chat/group")
    Call<JsonObject> createGroupChat(@Body JsonObject body);

    @GET("chat/conversations/{id}/messages")
    Call<JsonObject> getMessages(@Path("id") int conversationId);

    @POST("chat/conversations/{id}/read")
    Call<JsonObject> markConversationRead(@Path("id") int conversationId, @Body JsonObject body);

    @Multipart
    @POST("chat/messages")
    Call<JsonObject> sendMessage(
            @Part("conversationId") RequestBody conversationId,
            @Part("content") RequestBody content,
            @Part("messageType") RequestBody messageType,
            @Part("clientMessageId") RequestBody clientMessageId,
            @Part MultipartBody.Part file
    );

    @POST("chat/messages")
    Call<JsonObject> sendMessageJson(@Body JsonObject body);

    // Locket Moments & Widget
    @Multipart
    @POST("locket/moment")
    Call<JsonObject> postMoment(
            @Part MultipartBody.Part image,
            @Part("caption") RequestBody caption
    );

    @GET("locket/widget-latest")
    Call<JsonObject> getLatestWidgetMoment();

    @GET("locket/widget-latest?friendsOnly=true")
    Call<JsonObject> getFriendWidgetMoment(@Header("Authorization") String authorization);

    @GET("locket/feed")
    Call<JsonObject> getFeedMoments();

    @GET("locket/feed")
    Call<JsonObject> getFeedMoments(@Query("userId") Integer userId);

    @POST("locket/react")
    Call<JsonObject> reactMoment(@Body JsonObject body);
}
