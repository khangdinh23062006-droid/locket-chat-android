package com.fpt.locketchat.data.model;

import com.google.gson.annotations.SerializedName;
import java.io.Serializable;

public class Conversation implements Serializable {
    @SerializedName("id")
    private int id;

    @SerializedName("type")
    private String type; // DIRECT or GROUP

    @SerializedName("display_name")
    private String displayName;

    @SerializedName("display_avatar")
    private String displayAvatar;

    @SerializedName("target_phone")
    private String targetPhone;

    @SerializedName("target_user_id")
    private int targetUserId;

    @SerializedName("last_message")
    private String lastMessage;

    @SerializedName("last_message_time")
    private String lastMessageTime;

    @SerializedName("last_message_type")
    private String lastMessageType;
    @SerializedName("unread_count")
    private int unreadCount;

    public String getLastMessageType() { return lastMessageType; }
    public int getUnreadCount() { return unreadCount; }

    public int getId() { return id; }
    public String getType() { return type; }
    public String getDisplayName() { return displayName != null ? displayName : "Phòng chat"; }
    public String getDisplayAvatar() { return displayAvatar; }
    public String getTargetPhone() { return targetPhone; }
    public int getTargetUserId() { return targetUserId; }
    public String getLastMessage() { return lastMessage != null ? lastMessage : ""; }
    public String getLastMessageTime() { return lastMessageTime; }
}
