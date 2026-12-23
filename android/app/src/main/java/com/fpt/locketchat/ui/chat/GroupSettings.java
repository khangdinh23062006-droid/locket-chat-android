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
                showMenu(title, members);
            }
            public void onFailure(Call<JsonObject> call, Throwable e) { error(); }
        });
    }

    private void showMenu(String title, HashSet<Integer> members) {
        android.widget.LinearLayout panel = new android.widget.LinearLayout(activity);
        panel.setOrientation(android.widget.LinearLayout.VERTICAL);
        panel.setPadding(dp(24), dp(24), dp(24), dp(16));
        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable();
        background.setColor(0xFF183D35);
        background.setCornerRadius(dp(28));
        panel.setBackground(background);
        TextView heading = new TextView(activity);
        heading.setText(R.string.group_settings);
        heading.setTextSize(23);
        heading.setTextColor(0xFFFFFFFF);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        panel.addView(heading);
        TextView subtitle = new TextView(activity);
        subtitle.setText(title);
        subtitle.setTextSize(14);
        subtitle.setTextColor(0xFFC8DED2);
        subtitle.setPadding(0, dp(8), 0, dp(20));
        panel.addView(subtitle);
        AlertDialog dialog = new AlertDialog.Builder(activity).setView(panel).create();
        TextView renameRow = menuRow("✎", R.string.group_rename);
        TextView memberRow = menuRow("+", R.string.group_add_member);
        panel.addView(renameRow);
        panel.addView(memberRow);
        renameRow.setOnClickListener(v -> { dialog.dismiss(); rename(title); });
        memberRow.setOnClickListener(v -> { dialog.dismiss(); chooseMember(members); });
        TextView close = new TextView(activity);
        close.setText(android.R.string.cancel);
        close.setTextColor(0xFFC8DED2);
        close.setTextSize(14);
        close.setGravity(android.view.Gravity.CENTER);
        close.setMinHeight(dp(48));
        close.setOnClickListener(v -> dialog.dismiss());
        panel.addView(close);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            dialog.getWindow().setLayout(Math.min(activity.getResources().getDisplayMetrics().widthPixels - dp(40), dp(400)),
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private TextView menuRow(String icon, int label) {
        TextView row = new TextView(activity);
        row.setText(icon + "   " + activity.getString(label) + "   ›");
        row.setTextSize(16);
        row.setTextColor(0xFFFFFFFF);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(16), dp(18), dp(16));
        row.setMinHeight(dp(60));
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setColor(0xFF2B5147);
        shape.setCornerRadius(dp(16));
        android.util.TypedValue value = new android.util.TypedValue();
        activity.getTheme().resolveAttribute(android.R.attr.colorControlHighlight, value, true);
        row.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(value.data), shape, null));
        android.widget.LinearLayout.LayoutParams params = new android.widget.LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(10);
        row.setLayoutParams(params);
        return row;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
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
