package com.fpt.locketchat.ui.chat;

import android.app.Activity;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import com.fpt.locketchat.R;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.data.model.User;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashSet;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

final class GroupSettings {
    private final Activity activity;
    private final int id;
    GroupSettings(Activity activity, int id) { this.activity = activity; this.id = id; }

    void show() {
        ApiClient.getService().groupSettings(id).enqueue(new Callback<JsonObject>() {
            public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (!response.isSuccessful() || response.body() == null) { error(); return; }
                JsonObject data = response.body().getAsJsonObject("data");
                if (!"ADMIN".equals(data.get("role").getAsString())) {
                    Toast.makeText(activity, R.string.group_admin_only, Toast.LENGTH_SHORT).show();
                    return;
                }
                String title = data.get("title").getAsString();
                HashSet<Integer> members = new HashSet<>();
                for (JsonElement member : data.getAsJsonArray("memberIds")) members.add(member.getAsInt());
                String[] options = { activity.getString(R.string.group_rename), activity.getString(R.string.group_add_member) };
                new AlertDialog.Builder(activity).setTitle(R.string.group_settings)
                        .setItems(options, (dialog, which) -> { if (which == 0) rename(title); else chooseMember(members); }).show();
            }
            public void onFailure(Call<JsonObject> call, Throwable e) { error(); }
        });
    }

    private void rename(String title) {
        EditText input = new EditText(activity);
        input.setText(title);
        input.setSelection(input.length());
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(R.string.group_rename).setView(input)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty() || name.length() > 100) { input.setError(activity.getString(R.string.group_rename)); return; }
            JsonObject body = new JsonObject();
            body.addProperty("title", name);
            dialog.dismiss();
            update(ApiClient.getService().renameGroup(id, body), name);
        }));
        dialog.show();
    }

    private void chooseMember(HashSet<Integer> members) {
        ApiClient.getService().getFriends().enqueue(new Callback<JsonObject>() {
            public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (!response.isSuccessful() || response.body() == null) { error(); return; }
                User[] friends = new Gson().fromJson(response.body().get("data"), User[].class);
                ArrayList<User> available = new ArrayList<>();
                for (User friend : friends) if (!members.contains(friend.getId())) available.add(friend);
                if (available.isEmpty()) {
                    Toast.makeText(activity, R.string.group_no_friends, Toast.LENGTH_SHORT).show(); return;
                }
                String[] names = new String[available.size()];
                for (int i = 0; i < names.length; i++) names[i] = available.get(i).getFullName();
                new AlertDialog.Builder(activity).setTitle(R.string.group_add_member).setItems(names, (dialog, which) -> {
                    JsonObject body = new JsonObject();
                    body.addProperty("memberId", available.get(which).getId());
                    update(ApiClient.getService().addGroupMember(id, body), null);
                }).setNegativeButton(android.R.string.cancel, null).show();
            }
            public void onFailure(Call<JsonObject> call, Throwable e) { error(); }
        });
    }

    private void update(Call<JsonObject> call, String title) {
        call.enqueue(new Callback<JsonObject>() {
            public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (!response.isSuccessful()) { error(); return; }
                if (title != null) ((TextView) activity.findViewById(R.id.tvChatTitle)).setText(title);
                Toast.makeText(activity, R.string.profile_saved, Toast.LENGTH_SHORT).show();
            }
            public void onFailure(Call<JsonObject> call, Throwable e) { error(); }
        });
    }
    private void error() {
        if (!activity.isFinishing() && !activity.isDestroyed())
            Toast.makeText(activity, R.string.group_update_error, Toast.LENGTH_SHORT).show();
    }
}
