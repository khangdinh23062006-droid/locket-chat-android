package com.fpt.locketchat.ui.main;

import android.content.Intent;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.annotation.*;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.*;
import com.fpt.locketchat.R;
import com.bumptech.glide.Glide;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.data.local.ChatStore;
import com.fpt.locketchat.data.model.*;
import com.fpt.locketchat.ui.chat.ChatActivity;
import com.google.gson.*;
import io.socket.client.IO;
import io.socket.client.Socket;
import java.util.*;
import java.util.concurrent.*;
import retrofit2.*;

public class RecentChatsFragment extends Fragment {
    private ConversationAdapter adapter;
    private TextView status;
    private ChatStore store;
    private ExecutorService disk;
    private Socket socket;
    private Call<JsonObject> request;
    private boolean loaded, reload;
    private int generation;
    private final Gson gson = new Gson();

    public RecentChatsFragment() { super(R.layout.fragment_recent_chats); }
    @Override public void onViewCreated(@NonNull View view, Bundle savedState) {
        adapter = new ConversationAdapter(requireContext());
        RecyclerView list = view.findViewById(R.id.rvConversations);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setAdapter(adapter);
        status = view.findViewById(R.id.tvRecentStatus);
        int userId = requireContext().getSharedPreferences("locket_prefs", 0).getInt("user_id", 0);
        store = new ChatStore(requireContext(), userId);
        disk = Executors.newSingleThreadExecutor();
        int version = ++generation;
        disk.execute(() -> {
            try {
                List<Conversation> cached = store.conversations();
                view.post(() -> {
                    if (getView() != null && generation == version && !loaded) {
                        adapter.setData(cached);
                        updateBadge(cached);
                        status.setText("Tin đã lưu • đang đồng bộ");
                    }
                });
            } catch (RuntimeException ignored) {}
        });
        view.findViewById(R.id.btnNewGroup).setOnClickListener(v -> chooseFriends(true));
        view.findViewById(R.id.btnNewDirect).setOnClickListener(v -> chooseFriends(false));
        view.findViewById(R.id.btnRefreshChats).setOnClickListener(v -> refresh());
    }
    @Override public void onStart() {
        super.onStart();
        try {
            IO.Options options = new IO.Options();
            options.auth = Collections.singletonMap("token", ApiClient.getAuthToken());
            socket = IO.socket(ApiClient.getBaseHost(), options);
            socket.on(Socket.EVENT_CONNECT, args -> onMain(this::refresh));
            socket.on("conversation_changed", args -> onMain(this::refresh));
            socket.on(Socket.EVENT_DISCONNECT, args -> onMain(() -> status.setText("Offline • tin đã lưu")));
            socket.connect();
        } catch (Exception ignored) {}
        refresh();
    }
    private void onMain(Runnable action) {
        View view = getView();
        int version = generation;
        if (view != null) view.post(() -> { if (getView() != null && generation == version) action.run(); });
    }
    public void refresh() {
        if (getView() == null) return;
        if (request != null) { reload = true; return; }
        int version = generation;
        request = ApiClient.getService().getConversations();
        request.enqueue(new Callback<JsonObject>() {
            @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (getView() == null || version != generation) return;
                request = null;
                if (response.isSuccessful() && response.body() != null) {
                    List<Conversation> data = Arrays.asList(gson.fromJson(response.body().get("data"), Conversation[].class));
                    loaded = true;
                    adapter.setData(data);
                    updateBadge(data);
                    status.setText(data.isEmpty() ? "Chưa có hội thoại. Chọn Nhắn tin hoặc Tạo nhóm." : "Đã cập nhật");
                    disk.execute(() -> { try { store.saveConversations(data); } catch (RuntimeException ignored) {} });
                } else status.setText("Không tải được hội thoại (" + response.code() + ")");
                if (reload) { reload = false; refresh(); }
            }
            @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                if (getView() == null || version != generation) return;
                request = null; reload = false;
                status.setText("Offline • đang xem hội thoại đã lưu");
            }
        });
    }
    private void updateBadge(List<Conversation> conversations) {
        int unread = 0;
        for (Conversation c : conversations) unread += c.getUnreadCount();
        TextView badge = requireActivity().findViewById(R.id.tvChatBadge);
        if (badge != null) {
            badge.setText(unread > 99 ? "99+" : String.valueOf(unread));
            badge.setVisibility(unread == 0 ? View.GONE : View.VISIBLE);
        }
    }
    private void chooseFriends(boolean group) {
        ApiClient.getService().getFriends().enqueue(new Callback<JsonObject>() {
            @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (getView() == null || !isAdded()) return;
                if (!response.isSuccessful() || response.body() == null) { toast("Không tải được danh bạ"); return; }
                User[] friends = gson.fromJson(response.body().get("data"), User[].class);
                if (friends.length < (group ? 2 : 1)) { toast(group ? "Cần ít nhất 2 bạn để tạo nhóm" : "Hãy thêm bạn trước"); return; }
                String[] names = new String[friends.length];
                for (int i = 0; i < names.length; i++) names[i] = friends[i].getFullName();
                if (!group) {
                    ArrayAdapter<User> friendAdapter = new ArrayAdapter<User>(requireContext(), R.layout.item_friend_picker, friends) {
                        @NonNull @Override public View getView(int position, View convertView, @NonNull ViewGroup parent) {
                            View row = convertView != null ? convertView : LayoutInflater.from(getContext()).inflate(R.layout.item_friend_picker, parent, false);
                            User friend = getItem(position);
                            ((TextView) row.findViewById(R.id.tvFriendPickerName)).setText(friend.getFullName());
                            Glide.with(row).load(ApiClient.resolveUrl(friend.getAvatarUrl()))
                                    .placeholder(R.drawable.ic_orbit).error(R.drawable.ic_orbit)
                                    .circleCrop().into((ImageView) row.findViewById(R.id.ivFriendPickerAvatar));
                            return row;
                        }
                    };
                    new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                            .setTitle(R.string.chat_choose_one)
                            .setAdapter(friendAdapter, (dialog, index) -> {
                                JsonObject body = new JsonObject(); body.addProperty("targetUserId", friends[index].getId());
                                openRequest(ApiClient.getService().getOrCreateDirectChat(body), friends[index].getFullName());
                            }).setNegativeButton(R.string.chat_cancel, null).show();
                    return;
                }
                boolean[] selected = new boolean[friends.length];
                View content = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_group_friends, null);
                LinearLayout list = content.findViewById(R.id.groupFriendsList);
                AlertDialog dialog = new AlertDialog.Builder(requireContext()).setView(content).create();
                for (int i = 0; i < friends.length; i++) {
                    final int index = i;
                    View row = LayoutInflater.from(requireContext()).inflate(R.layout.item_friend_picker, list, false);
                    row.setBackgroundResource(R.drawable.bg_friend_row);
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    params.bottomMargin = (int) (10 * getResources().getDisplayMetrics().density);
                    list.addView(row, params);
                    TextView name = row.findViewById(R.id.tvFriendPickerName);
                    name.setText(friends[i].getFullName()); name.setTextColor(0xFFFFFFFF);
                    Glide.with(row).load(ApiClient.resolveUrl(friends[i].getAvatarUrl()))
                            .placeholder(R.drawable.ic_orbit).error(R.drawable.ic_orbit)
                            .circleCrop().into((ImageView) row.findViewById(R.id.ivFriendPickerAvatar));
                    CheckBox check = new CheckBox(requireContext());
                    check.setButtonTintList(android.content.res.ColorStateList.valueOf(0xFFD9BD88));
                    check.setClickable(false);
                    ((LinearLayout) row).addView(check);
                    row.setOnClickListener(v -> { selected[index] = !selected[index]; check.setChecked(selected[index]); });
                }
                content.findViewById(R.id.btnGroupCancel).setOnClickListener(v -> dialog.dismiss());
                content.findViewById(R.id.btnGroupContinue).setOnClickListener(v -> {
                    JsonArray ids = new JsonArray();
                    for (int i = 0; i < friends.length; i++) if (selected[i]) ids.add(friends[i].getId());
                    if (ids.size() < 2) { toast("Chọn ít nhất 2 bạn"); return; }
                    dialog.dismiss();
                    nameGroup(ids);
                });
                dialog.show();
                dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
                dialog.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.9f),
                        android.view.WindowManager.LayoutParams.WRAP_CONTENT);
            }
            @Override public void onFailure(Call<JsonObject> call, Throwable error) { if (isAdded()) toast("Không có kết nối để tải danh bạ"); }
        });
    }
    private void nameGroup(JsonArray ids) {
        View content = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_group_name, null);
        EditText name = content.findViewById(R.id.etGroupName);
        AlertDialog dialog = new AlertDialog.Builder(requireContext()).setView(content).create();
        content.findViewById(R.id.btnGroupNameCancel).setOnClickListener(v -> dialog.dismiss());
        content.findViewById(R.id.btnGroupCreate).setOnClickListener(v -> {
            String title = name.getText().toString().trim();
            if (title.isEmpty()) { name.setError("Nhập tên nhóm"); return; }
            JsonObject body = new JsonObject(); body.addProperty("title", title); body.add("memberIds", ids);
            dialog.dismiss();
                    openRequest(ApiClient.getService().createGroupChat(body), title, true);
        });
        dialog.show();
        dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        dialog.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.9f),
                android.view.WindowManager.LayoutParams.WRAP_CONTENT);
    }
    private void openRequest(Call<JsonObject> call, String title) {
        openRequest(call, title, false);
    }
    private void openRequest(Call<JsonObject> call, String title, boolean group) {
        call.enqueue(new Callback<JsonObject>() {
            @Override public void onResponse(Call<JsonObject> c, Response<JsonObject> response) {
                if (!isAdded() || getView() == null) return;
                if (!response.isSuccessful() || response.body() == null) { toast("Không tạo được phòng (" + response.code() + ")"); return; }
                int id = response.body().getAsJsonObject("data").get("conversationId").getAsInt();
                startActivity(new Intent(requireContext(), ChatActivity.class).putExtra("conversation_id", id)
                        .putExtra("display_name", title).putExtra("is_group", group));
                refresh();
            }
            @Override public void onFailure(Call<JsonObject> c, Throwable e) { if (isAdded()) toast("Không kết nối được máy chủ"); }
        });
    }
    private void toast(String text) { Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show(); }
    @Override public void onStop() {
        if (socket != null) { socket.off(); socket.disconnect(); socket = null; }
        super.onStop();
    }
    @Override public void onDestroyView() {
        generation++;
        if (request != null) { request.cancel(); request = null; }
        ChatStore oldStore = store;
        disk.execute(oldStore::close); disk.shutdown();
        loaded = false; reload = false;
        super.onDestroyView();
    }
}
