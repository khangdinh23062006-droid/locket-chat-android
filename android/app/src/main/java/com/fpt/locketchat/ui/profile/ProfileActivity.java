package com.fpt.locketchat.ui.profile;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.ImageView;
import android.view.View;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import com.bumptech.glide.Glide;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.fpt.locketchat.R;
import com.fpt.locketchat.widget.LocketWidgetProvider;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.utils.FileUtils;
import com.fpt.locketchat.ui.auth.LoginActivity;
import com.fpt.locketchat.ui.main.MainActivity;
import com.google.gson.JsonObject;
import java.util.Locale;
import java.io.File;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class ProfileActivity extends AppCompatActivity {

    private TextView tvProfileName, tvProfilePhone, tvProfileStatus;
    private EditText etProfileBio;
    private EditText etProfileName, etProfilePhone;
    private Button btnProfileBirthDate;
    private String birthDate = "";
    private Button btnSaveProfile, btnToggleLanguage, btnLogoutProfile;
    private ImageView ivProfileAvatar;
    private Uri pendingAvatar;
    private final ActivityResultLauncher<String> avatarPicker = registerForActivityResult(
            new ActivityResultContracts.GetContent(), uri -> {
                if (uri == null) return;
                pendingAvatar = uri;
                Glide.with(this).load(uri).circleCrop().into(ivProfileAvatar);
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profile);

        initViews();
        if (savedInstanceState != null && savedInstanceState.getString("pending_avatar") != null) {
            pendingAvatar = Uri.parse(savedInstanceState.getString("pending_avatar"));
            Glide.with(this).load(pendingAvatar).circleCrop().into(ivProfileAvatar);
        }
        findViewById(R.id.btnProfileBack).setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        loadProfileData();
        setupListeners();
    }

    private void initViews() {
        tvProfileName = findViewById(R.id.tvProfileName);
        tvProfilePhone = findViewById(R.id.tvProfilePhone);
        tvProfileStatus = findViewById(R.id.tvProfileStatus);
        ivProfileAvatar = findViewById(R.id.ivProfileAvatar);
        etProfileBio = findViewById(R.id.etProfileBio);
        etProfileName = findViewById(R.id.etProfileName);
        etProfilePhone = findViewById(R.id.etProfilePhone);
        btnProfileBirthDate = findViewById(R.id.btnProfileBirthDate);
        btnSaveProfile = findViewById(R.id.btnSaveProfile);
        btnToggleLanguage = findViewById(R.id.btnToggleLanguage);
        btnLogoutProfile = findViewById(R.id.btnLogoutProfile);
    }

    private void loadProfileData() {
        SharedPreferences prefs = getSharedPreferences("locket_prefs", MODE_PRIVATE);
        tvProfileName.setText(prefs.getString("user_name", "Locket User"));
        tvProfilePhone.setText(prefs.getString("user_phone", ""));
        etProfileName.setText(prefs.getString("user_name", ""));
        etProfilePhone.setText(prefs.getString("user_phone", ""));
        tvProfileStatus.setVisibility(View.GONE);
        ApiClient.setAuthToken(prefs.getString("token", null));

        setFieldsEnabled(false);
        btnSaveProfile.setEnabled(false);
        ApiClient.getService().getMe().enqueue(new Callback<JsonObject>() {
            @Override
            public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (isFinishing() || isDestroyed()) return;
                if (response.isSuccessful() && response.body() != null) {
                    JsonObject data = response.body().getAsJsonObject("data");
                    if (data == null) { showProfileError(R.string.profile_load_error); return; }
                    if (data != null) {
                        tvProfileName.setText(data.get("full_name").getAsString());
                        tvProfilePhone.setText(data.get("phone_number").getAsString());
                        etProfileName.setText(data.get("full_name").getAsString());
                        etProfilePhone.setText(data.get("phone_number").getAsString());
                        birthDate = data.has("birth_date") && !data.get("birth_date").isJsonNull()
                                ? data.get("birth_date").getAsString() : "";
                        showBirthDate();
                        if (pendingAvatar == null && data.has("avatar_url") && !data.get("avatar_url").isJsonNull()) {
                            Glide.with(ProfileActivity.this).load(ApiClient.resolveUrl(data.get("avatar_url").getAsString()))
                                    .placeholder(R.drawable.ic_orbit).error(R.drawable.ic_orbit).circleCrop()
                                    .into(ivProfileAvatar);
                        }
                        setFieldsEnabled(true);
                        btnSaveProfile.setEnabled(true);
                        if (data.has("bio") && !data.get("bio").isJsonNull()) {
                            etProfileBio.setText(data.get("bio").getAsString());
                        }
                    }
                } else {
                    showProfileError(response.code() == 401 || response.code() == 403
                            ? R.string.friend_session : R.string.profile_load_error);
                }
            }

            @Override
            public void onFailure(Call<JsonObject> call, Throwable t) {
                showProfileError(R.string.profile_load_error);
            }
        });
    }

    private void showProfileError(int message) {
        if (isFinishing() || isDestroyed()) return;
        tvProfileStatus.setText(getString(message) + "\n" + getString(R.string.profile_retry));
        tvProfileStatus.setOnClickListener(v -> loadProfileData());
        tvProfileStatus.setVisibility(View.VISIBLE);
    }

    private void setupListeners() {
        btnProfileBirthDate.setOnClickListener(v -> chooseBirthDate());
        findViewById(R.id.cardAvatarPicker).setOnClickListener(v -> avatarPicker.launch("image/*"));
        // Cập nhật Bio
        btnSaveProfile.setOnClickListener(v -> {
            String newBio = etProfileBio.getText().toString().trim();
            String name = etProfileName.getText().toString().trim();
            String phone = etProfilePhone.getText().toString().trim();
            if (name.isEmpty()) { etProfileName.setError(getString(R.string.profile_name)); return; }
            if (!phone.matches("\\+?[0-9]{9,15}")) { etProfilePhone.setError(getString(R.string.profile_phone)); return; }
            JsonObject body = new JsonObject();
            body.addProperty("bio", newBio);
            body.addProperty("fullName", name);
            body.addProperty("phoneNumber", phone);
            body.addProperty("birthDate", birthDate);

            btnSaveProfile.setEnabled(false);
            setFieldsEnabled(false);
            tvProfileStatus.setVisibility(View.GONE);
            ApiClient.getService().updateProfile(body).enqueue(new Callback<JsonObject>() {
                @Override
                public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                    if (isFinishing() || isDestroyed()) return;
                    btnSaveProfile.setEnabled(true);
                    setFieldsEnabled(true);
                    if (response.isSuccessful()) {
                        tvProfileName.setText(name);
                        tvProfilePhone.setText(phone);
                        getSharedPreferences("locket_prefs", MODE_PRIVATE).edit()
                                .putString("user_name", name).putString("user_phone", phone).apply();
                        if (pendingAvatar != null) { uploadAvatar(newBio); return; }
                        Toast.makeText(ProfileActivity.this, R.string.profile_saved, Toast.LENGTH_SHORT).show();
                    }
                    else if (response.code() == 409) etProfilePhone.setError(getString(R.string.profile_phone_used));
                    else showProfileError(response.code() == 401 || response.code() == 403
                            ? R.string.friend_session : R.string.profile_save_error);
                }

                @Override
                public void onFailure(Call<JsonObject> call, Throwable t) {
                    if (isFinishing() || isDestroyed()) return;
                    btnSaveProfile.setEnabled(true);
                    setFieldsEnabled(true);
                    showProfileError(R.string.profile_save_error);
                }
            });
        });

        // Chuyển đổi ngôn ngữ i18n (Tiếng Việt <-> English) - Rubric Nâng cao 15đ
        btnToggleLanguage.setOnClickListener(v -> toggleAppLanguage());

        // Đăng xuất
        btnLogoutProfile.setOnClickListener(v -> {
            SharedPreferences.Editor editor = getSharedPreferences("locket_prefs", MODE_PRIVATE).edit();
            com.fpt.locketchat.push.OrbitMessaging.onSignedOut(this);
            editor.clear();
            editor.apply();
            ApiClient.setAuthToken(null);
            LocketWidgetProvider.refresh(getApplicationContext());
            com.fpt.locketchat.ui.meetups.MeetupWidget.refresh(getApplicationContext());
            Intent intent = new Intent(ProfileActivity.this, LoginActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
        });
    }

    private void setFieldsEnabled(boolean enabled) {
        etProfileBio.setEnabled(enabled);
        etProfileName.setEnabled(enabled);
        etProfilePhone.setEnabled(enabled);
        btnProfileBirthDate.setEnabled(enabled);
    }

    private void showBirthDate() {
        btnProfileBirthDate.setText(birthDate.isEmpty() ? getString(R.string.profile_birth_date) : birthDate);
    }

    private void chooseBirthDate() {
        java.util.Calendar now = java.util.Calendar.getInstance();
        int year = now.get(java.util.Calendar.YEAR) - 18;
        int month = now.get(java.util.Calendar.MONTH);
        int day = now.get(java.util.Calendar.DAY_OF_MONTH);
        if (!birthDate.isEmpty()) {
            try {
                String[] parts = birthDate.split("-");
                year = Integer.parseInt(parts[0]); month = Integer.parseInt(parts[1]) - 1; day = Integer.parseInt(parts[2]);
            } catch (RuntimeException ignored) {}
        }
        android.app.DatePickerDialog picker = new android.app.DatePickerDialog(this, (view, y, m, d) -> {
            birthDate = String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d);
            showBirthDate();
        }, year, month, day);
        picker.getDatePicker().setMaxDate(now.getTimeInMillis());
        picker.setButton(android.content.DialogInterface.BUTTON_NEUTRAL, getString(R.string.profile_clear_date),
                (dialog, which) -> { birthDate = ""; showBirthDate(); });
        picker.show();
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        if (pendingAvatar != null) outState.putString("pending_avatar", pendingAvatar.toString());
        super.onSaveInstanceState(outState);
    }

    private void uploadAvatar(String newBio) {
        Uri selected = pendingAvatar;
        btnSaveProfile.setEnabled(false);
        etProfileBio.setEnabled(false);
        tvProfileStatus.setVisibility(View.GONE);
        new Thread(() -> {
            File file = FileUtils.getFileFromUri(getApplicationContext(), selected);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) { if (file != null) file.delete(); return; }
                if (file == null || file.length() == 0 || file.length() > 5L * 1024 * 1024) {
                    if (file != null) file.delete();
                    btnSaveProfile.setEnabled(true);
                    etProfileBio.setEnabled(true);
                    showProfileError(R.string.profile_avatar_error);
                    return;
                }
                String mime = getContentResolver().getType(selected);
                if (mime == null || !mime.startsWith("image/")) mime = "image/jpeg";
                MultipartBody.Part part = MultipartBody.Part.createFormData("avatar", file.getName(),
                        RequestBody.create(MediaType.parse(mime), file));
                RequestBody bio = RequestBody.create(MediaType.parse("text/plain"), newBio);
                ApiClient.getService().updateProfile(part, bio).enqueue(new Callback<JsonObject>() {
                    @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                        file.delete();
                        if (isFinishing() || isDestroyed()) return;
                        btnSaveProfile.setEnabled(true);
                        etProfileBio.setEnabled(true);
                        if (response.isSuccessful()) {
                            pendingAvatar = null;
                            Toast.makeText(ProfileActivity.this, R.string.profile_saved, Toast.LENGTH_SHORT).show();
                        } else showProfileError(response.code() == 401 || response.code() == 403
                                ? R.string.friend_session : R.string.profile_save_error);
                    }
                    @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                        file.delete();
                        if (isFinishing() || isDestroyed()) return;
                        btnSaveProfile.setEnabled(true);
                        etProfileBio.setEnabled(true);
                        showProfileError(R.string.profile_save_error);
                    }
                });
            });
        }).start();
    }

    private void toggleAppLanguage() {
        SharedPreferences prefs = getSharedPreferences("locket_prefs", MODE_PRIVATE);
        String currentLang = prefs.getString("app_lang", "vi");
        String nextLang = "vi".equals(currentLang) ? "en" : "vi";

        prefs.edit().putString("app_lang", nextLang).apply();

        androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(nextLang));

        Toast.makeText(this, "vi".equals(nextLang) ? "Đã chuyển sang Tiếng Việt" : "Switched to English", Toast.LENGTH_SHORT).show();

        // Khởi động lại màn hình chính để áp dụng ngôn ngữ mới
        Intent intent = new Intent(ProfileActivity.this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
    }
}
