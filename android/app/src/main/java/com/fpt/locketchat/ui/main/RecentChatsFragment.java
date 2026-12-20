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
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.data.local.ChatStore;
import com.fpt.locketchat.data.model.*;
import com.fpt.locketchat.ui.chat.ChatActivity;
import com.google.gson.*;
import io.socket.client.IO;
import io.socket.client.Socket;
import java.util.*;
import java.util.concurrent.*;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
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
    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingSearch;
    private FriendViewModel friendsModel;
    private int searchVersion;

    public RecentChatsFragment() { super(R.layout.fragment_recent_chats); }
    @Override public void onViewCreated(@NonNull View view, Bundle savedState) {
        friendsModel = new androidx.lifecycle.ViewModelProvider(this).get(FriendViewModel.class);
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
                        status.setText(R.string.chat_saved_syncing);
                    }
                });
            } catch (RuntimeException ignored) {}
        });
        view.findViewById(R.id.btnNewGroup).setOnClickListener(v -> chooseFriends(true));
        view.findViewById(R.id.btnNewDirect).setOnClickListener(v -> chooseFriends(false));
        view.findViewById(R.id.btnSearchFriends).setOnClickListener(v -> showFriendSearch());
        view.findViewById(R.id.btnFriendRequests).setOnClickListener(v -> showFriendRequests());
        view.findViewById(R.id.btnRefreshChats).setOnClickListener(v -> refresh());
    }
    private void showFriendSearch() {
        LinearLayout content = new LinearLayout(requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (16 * getResources().getDisplayMetrics().density);
        content.setPadding(padding, padding / 2, padding, 0);
        EditText query = new EditText(requireContext());
        query.setSingleLine(true);
        query.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        query.setHint(R.string.search_phone_hint);
        ProgressBar progress = new ProgressBar(requireContext());
        progress.setVisibility(View.GONE);
        TextView hint = new TextView(requireContext()); hint.setText(R.string.search_empty);
        LinearLayout results = new LinearLayout(requireContext()); results.setOrientation(LinearLayout.VERTICAL);
        ScrollView resultsScroll = new ScrollView(requireContext()); resultsScroll.addView(results);
        content.addView(query); content.addView(progress); content.addView(hint);
        content.addView(resultsScroll, new LinearLayout.LayoutParams(-1, (int) (320 * getResources().getDisplayMetrics().density)));
        AlertDialog dialog = new AlertDialog.Builder(requireContext()).setTitle(R.string.search_add_friend)
                .setView(content).setNegativeButton(R.string.dialog_cancel, null).create();
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchVersion++;
                if (pendingSearch != null) searchHandler.removeCallbacks(pendingSearch);
                results.removeAllViews();
                String phone = s.toString().trim();
                hint.setText(phone.isEmpty() ? R.string.search_empty : R.string.searching);
                if (phone.isEmpty()) { progress.setVisibility(View.GONE); return; }
                pendingSearch = () -> searchFriend(phone, results, hint, progress);
                searchHandler.postDelayed(pendingSearch, 350);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        dialog.setOnDismissListener(d -> { searchVersion++; if (pendingSearch != null) searchHandler.removeCallbacks(pendingSearch); });
        dialog.show();
    }

    private void searchFriend(String phone, LinearLayout results, TextView hint, ProgressBar progress) {
        if (!isAdded() || getView() == null) return;
        int version = searchVersion;
        progress.setVisibility(View.VISIBLE);
        friendsModel.search(phone).observe(getViewLifecycleOwner(), response -> {
            if (version != searchVersion || !isAdded()) return;

                if (!isAdded() || getView() == null) return;
                progress.setVisibility(View.GONE); results.removeAllViews();
                if (!response.success || response.body == null || !response.body.has("data")) {
                    hint.setText(R.string.search_error); return;
                }
                JsonArray users = response.body.getAsJsonArray("data");
                if (users == null || users.size() == 0) { hint.setText(R.string.search_no_results); return; }
                hint.setText("");
                for (JsonElement element : users) {
                    JsonObject user = element.getAsJsonObject();
                    int id = user.get("id").getAsInt();
                    String name = user.has("full_name") && !user.get("full_name").isJsonNull() ? user.get("full_name").getAsString() : "";
                    String number = user.has("phone_number") ? user.get("phone_number").getAsString() : "";
                    String friendship = user.has("friendship_status") ? user.get("friendship_status").getAsString() : "NONE";
                    LinearLayout row = new LinearLayout(requireContext()); row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(0, padding(), 0, padding());
                    TextView label = new TextView(requireContext()); label.setText(name + "\n" + number); label.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
                    row.addView(label);
                    Button action = new Button(requireContext());
                    boolean isFriend = "ACCEPTED".equalsIgnoreCase(friendship);
                    boolean incoming = "RECEIVED".equalsIgnoreCase(friendship);
                    boolean sent = "SENT".equalsIgnoreCase(friendship);
                    action.setText(isFriend ? R.string.friend_already : incoming ? R.string.friend_request_accept : sent ? R.string.friend_pending : R.string.friend_add_action);
                    action.setEnabled(!isFriend && !sent);
                    action.setOnClickListener(v -> { if (incoming) respondFriendRequest(id, "accept", action); else addFriend(id, action); });
                    row.addView(action); results.addView(row);
                }

        });
    }

    private int padding() { return (int) (8 * getResources().getDisplayMetrics().density); }

    private void addFriend(int id, Button action) {
        action.setEnabled(false);
        friendsModel.send(id).observe(getViewLifecycleOwner(), response -> {

                if (!isAdded()) return;
                if (response.success) {
                    String status = response.body != null && response.body.has("status") ? response.body.get("status").getAsString() : "SENT";
                    boolean accepted = "ACCEPTED".equals(status);
                    action.setText(accepted ? R.string.friend_already : R.string.friend_pending);
                    toast(getString(accepted ? R.string.friend_added : R.string.friend_request_sent));
                    refreshFriendData();
                } else { action.setEnabled(true); toast(getString(R.string.search_error)); }

        });
    }

    private void showFriendRequests() {
        friendsModel.requests().observe(getViewLifecycleOwner(), response -> {

                if (!isAdded()) return;
                if (!response.success || response.body == null || !response.body.has("data")) { toast(getString(R.string.friend_request_failed)); return; }
                JsonArray requests = response.body.getAsJsonArray("data");
                if (requests == null || requests.size() == 0) {
                    new AlertDialog.Builder(requireContext()).setTitle(R.string.friend_requests).setMessage(R.string.friend_request_none).setPositiveButton(R.string.dialog_close, null).show();
                    return;
                }
                LinearLayout rows = new LinearLayout(requireContext()); rows.setOrientation(LinearLayout.VERTICAL);
                int pad = padding(); rows.setPadding(pad, 0, pad, 0);
                ScrollView requestsScroll = new ScrollView(requireContext()); requestsScroll.addView(rows);
                AlertDialog dialog = new AlertDialog.Builder(requireContext()).setTitle(R.string.friend_requests).setView(requestsScroll)
                        .setPositiveButton(R.string.dialog_close, null).create();
                for (JsonElement element : requests) {
                    JsonObject user = element.getAsJsonObject(); int id = user.get("id").getAsInt();
                    String name = user.has("full_name") ? user.get("full_name").getAsString() : "";
                    String phone = user.has("phone_number") ? user.get("phone_number").getAsString() : "";
                    LinearLayout row = new LinearLayout(requireContext()); row.setGravity(Gravity.CENTER_VERTICAL);
                    TextView label = new TextView(requireContext()); label.setText(name + "\n" + phone); label.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
                    Button accept = new Button(requireContext()); accept.setText(R.string.friend_request_accept);
                    Button reject = new Button(requireContext()); reject.setText(R.string.friend_request_reject);
                    accept.setOnClickListener(v -> respondFriendRequest(id, "accept", accept));
                    reject.setOnClickListener(v -> respondFriendRequest(id, "reject", reject));
                    row.addView(label); row.addView(accept); row.addView(reject); rows.addView(row);
                }
                dialog.show();

        });
    }

    private void respondFriendRequest(int userId, String action, Button button) {
        button.setEnabled(false);
        friendsModel.respond(userId, action).observe(getViewLifecycleOwner(), response -> {

                if (!isAdded()) return;
                if (response.success) {
                    toast(getString(action.equals("accept") ? R.string.friend_added : R.string.friend_request_rejected));
                    if ("accept".equals(action)) actionButtonAccepted(button);
                    else if (button.getParent() instanceof LinearLayout) {
                        View row = (View) button.getParent();
                        if (row.getParent() instanceof LinearLayout) ((LinearLayout) row.getParent()).removeView(row);
                    }
                    refreshFriendData();
                }
                else { button.setEnabled(true); toast(getString(R.string.friend_request_failed)); }

        });
    }

    private void actionButtonAccepted(Button button) {
        button.setText(R.string.friend_already);
        button.setEnabled(false);
        if (button.getParent() instanceof LinearLayout) {
            LinearLayout row = (LinearLayout) button.getParent();
            for (int i = row.getChildCount() - 1; i >= 0; i--) {
                View child = row.getChildAt(i);
                if (child instanceof Button && child != button) row.removeViewAt(i);
            }
        }
    }

    private void refreshFriendData() {
        refresh();
        if (getActivity() instanceof MainActivity) ((MainActivity) getActivity()).refreshFriendsCount();
    }
    @Override public void onStart() {
        super.onStart();
        try {
            IO.Options options = new IO.Options();
            options.auth = Collections.singletonMap("token", ApiClient.getAuthToken());
            socket = IO.socket(ApiClient.getBaseHost(), options);
            socket.on(Socket.EVENT_CONNECT, args -> onMain(this::refresh));
            socket.on("conversation_changed", args -> onMain(this::refresh));
            socket.on(Socket.EVENT_DISCONNECT, args -> onMain(() -> status.setText(R.string.chat_offline_saved)));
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
                    status.setText(data.isEmpty() ? R.string.chat_empty_state : R.string.chat_updated);
                    disk.execute(() -> { try { store.saveConversations(data); } catch (RuntimeException ignored) {} });
                } else status.setText(getString(R.string.chat_load_error, response.code()));
                if (reload) { reload = false; refresh(); }
            }
            @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                if (getView() == null || version != generation) return;
                request = null; reload = false;
                status.setText(R.string.chat_offline_saved);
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
                if (!response.isSuccessful() || response.body() == null) { toast(getString(R.string.friends_load_failed)); return; }
                User[] friends = gson.fromJson(response.body().get("data"), User[].class);
                if (friends.length < (group ? 2 : 1)) { toast(getString(group ? R.string.friends_need_two_for_group : R.string.friends_need_one_for_chat)); return; }
                String[] names = new String[friends.length];
                for (int i = 0; i < names.length; i++) names[i] = friends[i].getFullName();
                if (!group) {
                    new AlertDialog.Builder(requireContext()).setTitle(R.string.choose_friend_to_chat)
                            .setItems(names, (dialog, index) -> {
                                JsonObject body = new JsonObject(); body.addProperty("targetUserId", friends[index].getId());
                                openRequest(ApiClient.getService().getOrCreateDirectChat(body), names[index]);
                            }).show();
                    return;
                }
                boolean[] selected = new boolean[friends.length];
                AlertDialog dialog = new AlertDialog.Builder(requireContext()).setTitle(R.string.choose_group_members)
                        .setMultiChoiceItems(names, selected, (d, index, checked) -> selected[index] = checked)
                        .setNegativeButton(R.string.dialog_cancel, null).setPositiveButton(R.string.dialog_continue, null).create();
                dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    JsonArray ids = new JsonArray();
                    for (int i = 0; i < friends.length; i++) if (selected[i]) ids.add(friends[i].getId());
                    if (ids.size() < 2) { toast(getString(R.string.group_choose_two)); return; }
                    dialog.dismiss();
                    nameGroup(ids);
                }));
                dialog.show();
            }
            @Override public void onFailure(Call<JsonObject> call, Throwable error) { if (isAdded()) toast(getString(R.string.friends_offline)); }
        });
    }
    private void nameGroup(JsonArray ids) {
        EditText name = new EditText(requireContext());
        name.setHint(R.string.group_name_hint);
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(100)});
        AlertDialog dialog = new AlertDialog.Builder(requireContext()).setTitle(R.string.group_name_title).setView(name)
                .setNegativeButton(R.string.dialog_cancel, null).setPositiveButton(R.string.group_create, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String title = name.getText().toString().trim();
            if (title.isEmpty()) { name.setError(getString(R.string.group_name_required)); return; }
            JsonObject body = new JsonObject(); body.addProperty("title", title); body.add("memberIds", ids);
            dialog.dismiss();
            openRequest(ApiClient.getService().createGroupChat(body), title);
        }));
        dialog.show();
    }
    private void openRequest(Call<JsonObject> call, String title) {
        call.enqueue(new Callback<JsonObject>() {
            @Override public void onResponse(Call<JsonObject> c, Response<JsonObject> response) {
                if (!isAdded() || getView() == null) return;
                if (!response.isSuccessful() || response.body() == null) { toast(getString(R.string.group_create_failed, response.code())); return; }
                int id = response.body().getAsJsonObject("data").get("conversationId").getAsInt();
                startActivity(new Intent(requireContext(), ChatActivity.class).putExtra("conversation_id", id).putExtra("display_name", title));
                refresh();
            }
            @Override public void onFailure(Call<JsonObject> c, Throwable e) { if (isAdded()) toast(getString(R.string.server_unavailable)); }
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
