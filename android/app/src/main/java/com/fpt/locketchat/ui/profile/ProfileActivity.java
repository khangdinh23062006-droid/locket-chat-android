package com.fpt.locketchat.ui.profile;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import com.bumptech.glide.Glide;
import com.fpt.locketchat.R;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.data.user.SessionManager;
import com.fpt.locketchat.ui.auth.LoginActivity;
import com.fpt.locketchat.ui.auth.SplashActivity;
import com.fpt.locketchat.utils.LocaleUtils;
import com.google.gson.JsonObject;
import java.io.File;

public class ProfileActivity extends AppCompatActivity {
    private EditText name, bio;
    private TextView phone, joined;
    private ImageView avatar;
    private Button save, language, logout;
    private ProfileViewModel model;
    private Uri selectedAvatar, pendingCamera;
    private boolean nameEdited, bioEdited, applying;
    private boolean externalActivityActive;
    private boolean leftProfileForAppSwitch;

    private final ActivityResultLauncher<String[]> picker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> {
                externalActivityActive = false;
                if (uri == null) return;
                try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                catch (SecurityException ignored) {}
                showAvatar(uri);
            });
    private final ActivityResultLauncher<Uri> camera = registerForActivityResult(
            new ActivityResultContracts.TakePicture(), success -> {
                externalActivityActive = false;
                if (success && pendingCamera != null) showAvatar(pendingCamera);
                pendingCamera = null;
            });
    private final ActivityResultLauncher<String> permission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                externalActivityActive = false;
                if (granted) openCamera();
                else toast(R.string.profile_camera_permission);
            });

    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(LocaleUtils.apply(base)); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_profile);
        name = findViewById(R.id.tvProfileName);
        bio = findViewById(R.id.etProfileBio);
        phone = findViewById(R.id.tvProfilePhone);
        joined = findViewById(R.id.tvProfileJoined);
        avatar = findViewById(R.id.ivProfileAvatar);
        save = findViewById(R.id.btnSaveProfile);
        language = findViewById(R.id.btnSelectLanguage);
        logout = findViewById(R.id.btnLogoutProfile);
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(100)});
        SharedPreferences prefs = getSharedPreferences("locket_prefs", MODE_PRIVATE);
        name.setText(prefs.getString("user_name", getString(R.string.profile_default_name)));
        phone.setText(prefs.getString("user_phone", ""));
        if (state != null) {
            nameEdited = state.getBoolean("name_edited");
            bioEdited = state.getBoolean("bio_edited");
            if (nameEdited) name.setText(state.getString("edited_name", ""));
            if (bioEdited) bio.setText(state.getString("edited_bio", ""));
            if (state.getString("selected_avatar") != null) showAvatar(Uri.parse(state.getString("selected_avatar")));
            if (state.getString("pending_camera") != null) pendingCamera = Uri.parse(state.getString("pending_camera"));
        }
        watch(name, true);
        watch(bio, false);
        model = new ViewModelProvider(this).get(ProfileViewModel.class);
        model.profile().observe(this, this::renderProfile);
        model.loadError().observe(this, event -> { if (event.consume() != null) toast(R.string.profile_load_failed); });
        model.saving().observe(this, saving -> {
            save.setEnabled(!saving);
            name.setEnabled(!saving);
            bio.setEnabled(!saving);
            avatar.setEnabled(!saving);
            findViewById(R.id.btnChooseAvatar).setEnabled(!saving);
            findViewById(R.id.btnCaptureAvatar).setEnabled(!saving);
            language.setEnabled(!saving);
            logout.setEnabled(!saving);
        });
        model.saveResult().observe(this, event -> {
            ProfileViewModel.SaveResult result = event.consume();
            if (result == null) return;
            switch (result) {
                case SAVED:
                    selectedAvatar = null;
                    nameEdited = false;
                    bioEdited = false;
                    toast(R.string.profile_saved);
                    break;
                case INVALID_NAME: name.setError(getString(R.string.profile_name_required)); break;
                case IMAGE_ERROR: toast(R.string.error_read_image); break;
                default: toast(R.string.profile_save_failed);
            }
        });
        avatar.setOnClickListener(v -> launchAvatarPicker());
        findViewById(R.id.btnChooseAvatar).setOnClickListener(v -> launchAvatarPicker());
        findViewById(R.id.btnCaptureAvatar).setOnClickListener(v -> {
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openCamera();
            else {
                externalActivityActive = true;
                permission.launch(Manifest.permission.CAMERA);
            }
        });
        save.setOnClickListener(v -> model.save(name.getText().toString().trim(), bio.getText().toString().trim(), selectedAvatar));
        language.setText("en".equals(prefs.getString("app_lang", "vi")) ? R.string.language_en : R.string.language_vi);
        language.setOnClickListener(v -> showLanguageChoices());
        logout.setOnClickListener(v -> {
            SessionManager.clear(prefs);
            ApiClient.setAuthToken(null);
            Intent intent = new Intent(this, LoginActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
        });
        model.load();
    }

    private void launchAvatarPicker() {
        externalActivityActive = true;
        picker.launch(new String[]{"image/*"});
    }

    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (!externalActivityActive && !isFinishing()) {
            leftProfileForAppSwitch = true;
            getSharedPreferences("locket_prefs", MODE_PRIVATE).edit()
                    .putBoolean("return_home_on_resume", true).apply();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (leftProfileForAppSwitch && !externalActivityActive) {
            leftProfileForAppSwitch = false;
            finish();
        }
    }

    private void renderProfile(JsonObject data) {
        applying = true;
        // Do not replace an actively edited field while the IME is composing
        // Vietnamese Telex input (for example, "vux" -> "vũ").
        if (!nameEdited && !name.hasFocus() && data.has("full_name") && !data.get("full_name").isJsonNull())
            name.setText(data.get("full_name").getAsString());
        if (!bioEdited && !bio.hasFocus() && data.has("bio") && !data.get("bio").isJsonNull())
            bio.setText(data.get("bio").getAsString());
        if (data.has("phone_number") && !data.get("phone_number").isJsonNull())
            phone.setText(data.get("phone_number").getAsString());
        if (data.has("created_at") && !data.get("created_at").isJsonNull()) {
            String date = data.get("created_at").getAsString();
            joined.setText(getString(R.string.profile_joined, date.substring(0, Math.min(10, date.length()))));
        }
        applying = false;
        if (selectedAvatar == null && data.has("avatar_url") && !data.get("avatar_url").isJsonNull())
            Glide.with(this).load(ApiClient.resolveUrl(data.get("avatar_url").getAsString()))
                    .circleCrop().placeholder(R.drawable.ic_launcher_foreground).into(avatar);
    }

    private void watch(EditText field, boolean isName) {
        field.setShowSoftInputOnFocus(true);
        field.setFocusable(true);
        field.setFocusableInTouchMode(true);
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (!applying) { if (isName) nameEdited = true; else bioEdited = true; }
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        field.setOnTouchListener((view, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_UP) {
                field.requestFocus();
                field.postDelayed(() -> showKeyboard(field), 120);
            }
            return false;
        });
    }

    private void showKeyboard(EditText field) {
        if (isFinishing() || isDestroyed() || !field.hasFocus() || !field.hasWindowFocus()) return;
        WindowCompat.getInsetsController(getWindow(), field).show(WindowInsetsCompat.Type.ime());
        InputMethodManager keyboard = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
    }

    private void showAvatar(Uri uri) {
        selectedAvatar = uri;
        Glide.with(this).load(uri).circleCrop().into(avatar);
    }

    private void openCamera() {
        try {
            File dir = new File(getCacheDir(), "profile_camera");
            if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException();
            File image = File.createTempFile("avatar_", ".jpg", dir);
            pendingCamera = FileProvider.getUriForFile(this, getPackageName() + ".profile-files", image);
            externalActivityActive = true;
            camera.launch(pendingCamera);
        } catch (Exception error) { pendingCamera = null; toast(R.string.profile_camera_unavailable); }
    }

    private void showLanguageChoices() {
        SharedPreferences prefs = getSharedPreferences("locket_prefs", MODE_PRIVATE);
        String current = prefs.getString("app_lang", "vi");
        PopupMenu menu = new PopupMenu(this, language);
        menu.getMenu().add(0, 1, 0, R.string.language_vi);
        menu.getMenu().add(0, 2, 1, R.string.language_en);
        menu.setOnMenuItemClickListener(item -> {
            String next = item.getItemId() == 1 ? "vi" : "en";
            if (!next.equals(current)) {
                prefs.edit().putString("app_lang", next).apply();
                Intent restart = new Intent(this, SplashActivity.class);
                restart.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(restart);
            }
            return true;
        });
        menu.show();
    }

    private void toast(int message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("name_edited", nameEdited);
        state.putBoolean("bio_edited", bioEdited);
        if (nameEdited) state.putString("edited_name", name.getText().toString());
        if (bioEdited) state.putString("edited_bio", bio.getText().toString());
        if (selectedAvatar != null) state.putString("selected_avatar", selectedAvatar.toString());
        if (pendingCamera != null) state.putString("pending_camera", pendingCamera.toString());
    }
}
