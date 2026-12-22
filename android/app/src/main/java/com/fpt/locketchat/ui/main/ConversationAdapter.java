package com.fpt.locketchat.ui.main;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.fpt.locketchat.R;
import com.bumptech.glide.Glide;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.utils.MessageFormat;
import com.fpt.locketchat.data.model.Conversation;
import com.fpt.locketchat.ui.chat.ChatActivity;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class ConversationAdapter extends RecyclerView.Adapter<ConversationAdapter.ViewHolder> {

    private final Context context;
    private List<Conversation> list = new ArrayList<>();

    public ConversationAdapter(Context context) {
        this.context = context;
    }

    public void setData(List<Conversation> newList) {
        this.list = newList != null ? newList : new ArrayList<>();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_conversation, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Conversation conv = list.get(position);
        holder.tvName.setText(conv.getDisplayName());
        holder.tvLastMessage.setText(conv.getId() <= 0 ? "Chưa có tin nhắn • chạm để bắt đầu" : MessageFormat.preview(conv.getLastMessageType(), conv.getLastMessage()));
        holder.tvTime.setText(MessageFormat.time(conv.getLastMessageTime()));
        Glide.with(context).load(ApiClient.resolveUrl(conv.getDisplayAvatar()))
                .placeholder(R.drawable.ic_orbit).error(R.drawable.ic_orbit)
                .circleCrop().into(holder.ivAvatar);
        holder.tvUnread.setVisibility(conv.getUnreadCount() > 0 ? View.VISIBLE : View.GONE);
        holder.tvUnread.setText(conv.getUnreadCount() > 99 ? "99+" : String.valueOf(conv.getUnreadCount()));

        // Bấm vào item -> Mở phòng Chat trực tiếp
        holder.itemView.setOnClickListener(v -> {
            if (conv.getId() <= 0) {
                JsonObject body = new JsonObject();
                body.addProperty("targetUserId", conv.getTargetUserId());
                ApiClient.getService().getOrCreateDirectChat(body).enqueue(new Callback<JsonObject>() {
                    @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                        if (!response.isSuccessful() || response.body() == null || !response.body().has("data")) {
                            Toast.makeText(context, "Không mở được cuộc trò chuyện", Toast.LENGTH_SHORT).show(); return;
                        }
                        int id = response.body().getAsJsonObject("data").get("conversationId").getAsInt();
                        openChat(id, conv.getDisplayName());
                    }
                    @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                        Toast.makeText(context, "Không kết nối được máy chủ", Toast.LENGTH_SHORT).show();
                    }
                });
                return;
            }
            openChat(conv.getId(), conv.getDisplayName(), "GROUP".equals(conv.getType()));
        });

        // Nút Gọi Điện Nhanh (Chức năng sáng tạo Rubric)
        if (conv.getTargetPhone() != null && !conv.getTargetPhone().isEmpty()) {
            holder.btnQuickCall.setVisibility(View.VISIBLE);
            holder.btnQuickCall.setOnClickListener(v -> {
                Intent dialIntent = new Intent(Intent.ACTION_DIAL);
                dialIntent.setData(Uri.parse("tel:" + conv.getTargetPhone()));
                context.startActivity(dialIntent);
            });
        } else {
            holder.btnQuickCall.setVisibility(View.GONE);
        }
    }

    private void openChat(int id, String title) {
            openChat(id, title, false);
    }
    private void openChat(int id, String title, boolean group) {
            Intent intent = new Intent(context, ChatActivity.class);
            intent.putExtra("conversation_id", id);
            intent.putExtra("display_name", title);
            intent.putExtra("is_group", group);
            context.startActivity(intent);
    }

    @Override
    public int getItemCount() {
        return list.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        ImageView ivAvatar;
        TextView tvName, tvLastMessage, tvTime, tvUnread;
        Button btnQuickCall;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            ivAvatar = itemView.findViewById(R.id.ivAvatar);
            tvTime = itemView.findViewById(R.id.tvConversationTime);
            tvUnread = itemView.findViewById(R.id.tvUnread);
            tvName = itemView.findViewById(R.id.tvName);
            tvLastMessage = itemView.findViewById(R.id.tvLastMessage);
            btnQuickCall = itemView.findViewById(R.id.btnQuickCall);
        }
    }
}
