package com.fpt.locketchat.ui.auth;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import com.fpt.locketchat.R;
import com.fpt.locketchat.widget.LocketWidgetProvider;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.ui.main.MainActivity;
import com.fpt.locketchat.utils.ValidationUtils;
import com.google.gson.JsonObject;
import com.google.android.material.textfield.TextInputLayout;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class LoginActivity extends AppCompatActivity {

    private EditText etFullName, etPhone, etPassword;
    private Button btnLogin, btnToggleRegister;
    private ProgressBar progressBar;
    private TextInputLayout tilFullName, tilPhone, tilPassword;
    private TextView tvAuthTitle, tvAuthSubtitle, tvAuthError;
    private boolean isRegisterMode = false;
    private boolean isLoading = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Kiểm tra xem đã đăng nhập trước đó chưa
        SharedPreferences prefs = getSharedPreferences("locket_prefs", MODE_PRIVATE);
        String savedToken = prefs.getString("token", null);
        if (savedToken != null) {
            ApiClient.setAuthToken(savedToken);
            startActivity(new Intent(this, MainActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.activity_login);

        initViews();
        isRegisterMode = savedInstanceState != null && savedInstanceState.getBoolean("register_mode");
        updateAuthMode();
        setupListeners();
        playEntranceAnimation();
    }

    private void playEntranceAnimation() {
        View hero = findViewById(R.id.authHeroCard);
        View form = findViewById(R.id.authFormCard);
        if (hero != null) {
            hero.setAlpha(0f);
            hero.setTranslationY(24f);
            hero.animate().alpha(1f).translationY(0f).setDuration(380)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
        if (form != null) {
            form.setAlpha(0f);
            form.setTranslationY(32f);
            form.animate().alpha(1f).translationY(0f).setStartDelay(100).setDuration(420)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
    }

    private void initViews() {
        etFullName = findViewById(R.id.etFullName);
        etPhone = findViewById(R.id.etPhone);
        etPassword = findViewById(R.id.etPassword);
        btnLogin = findViewById(R.id.btnLogin);
        btnToggleRegister = findViewById(R.id.btnToggleRegister);
        progressBar = findViewById(R.id.progressBar);
        tilFullName = findViewById(R.id.tilFullName);
        tilPhone = findViewById(R.id.tilPhone);
        tilPassword = findViewById(R.id.tilPassword);
        tvAuthTitle = findViewById(R.id.tvAuthTitle);
        ViewCompat.setAccessibilityHeading(tvAuthTitle, true);
        tvAuthSubtitle = findViewById(R.id.tvAuthSubtitle);
        tvAuthError = findViewById(R.id.tvAuthError);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("register_mode", isRegisterMode);
    }

    private void updateAuthMode() {
        tilFullName.setVisibility(isRegisterMode ? View.VISIBLE : View.GONE);
        tvAuthTitle.setText(isRegisterMode ? R.string.orbit_register_heading : R.string.orbit_login_heading);
        tvAuthSubtitle.setText(isRegisterMode ? R.string.orbit_register_subtitle : R.string.orbit_login_subtitle);
        btnLogin.setText(isRegisterMode ? R.string.btn_register : R.string.btn_login);
        btnToggleRegister.setText(isRegisterMode ? R.string.orbit_switch_login : R.string.orbit_switch_register);
        clearErrors();
    }

    private void clearErrors() {
        tilFullName.setError(null);
        tilPhone.setError(null);
        tilPassword.setError(null);
        tvAuthError.setVisibility(View.GONE);
    }

    private void showAuthError(int message) {
        tvAuthError.setText(message);
        tvAuthError.setVisibility(View.VISIBLE);
    }

    private void setupListeners() {
        btnToggleRegister.setOnClickListener(v -> {
            isRegisterMode = !isRegisterMode;
            updateAuthMode();
            View form = findViewById(R.id.authFormCard);
            if (form != null) {
                form.setAlpha(0.75f);
                form.animate().alpha(1f).setDuration(220).start();
            }
        });

        btnLogin.setOnClickListener(v -> handleAuthAction());
        etPassword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                handleAuthAction();
                return true;
            }
            return false;
        });
    }

    private void handleAuthAction() {
        if (isLoading) return;
        clearErrors();
        String phone = etPhone.getText().toString().trim();
        String password = etPassword.getText().toString().trim();
        String fullName = etFullName.getText().toString().trim();

        if (isRegisterMode && !ValidationUtils.isNotEmpty(fullName)) {
            tilFullName.setError(getString(R.string.orbit_error_full_name));
            etFullName.requestFocus();
            return;
        }

        if (!ValidationUtils.isValidPhoneNumber(phone)) {
            tilPhone.setError(getString(R.string.error_invalid_phone));
            etPhone.requestFocus();
            return;
        }

        if (!ValidationUtils.isValidPassword(password)) {
            tilPassword.setError(getString(R.string.orbit_error_password));
            etPassword.requestFocus();
            return;
        }

        setLoading(true);

        JsonObject body = new JsonObject();
        body.addProperty("phoneNumber", phone);
        body.addProperty("password", password);
        if (isRegisterMode) {
            body.addProperty("fullName", fullName);
        }

        Call<JsonObject> call = isRegisterMode
                ? ApiClient.getService().register(body)
                : ApiClient.getService().login(body);

        call.enqueue(new Callback<JsonObject>() {
            @Override
            public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                setLoading(false);
                if (response.isSuccessful() && response.body() != null) {
                    JsonObject resBody = response.body();
                    if (resBody.get("success").getAsBoolean()) {
                        JsonObject data = resBody.getAsJsonObject("data");
                        String token = data.get("token").getAsString();
                        JsonObject user = data.getAsJsonObject("user");

                        // Lưu token & user vào local SharedPreferences
                        SharedPreferences.Editor editor = getSharedPreferences("locket_prefs", MODE_PRIVATE).edit();
                        editor.putString("token", token);
                        editor.putInt("user_id", user.get("id").getAsInt());
                        editor.putString("user_name", user.get("fullName").getAsString());
                        editor.putString("user_phone", user.get("phoneNumber").getAsString());
                        editor.apply();

                        ApiClient.setAuthToken(token);
                        LocketWidgetProvider.refresh(getApplicationContext());
            com.fpt.locketchat.ui.meetups.MeetupWidget.refresh(getApplicationContext());

                        Toast.makeText(LoginActivity.this, getString(R.string.login_success), Toast.LENGTH_SHORT).show();
                        startActivity(new Intent(LoginActivity.this, MainActivity.class));
                        finish();
                    } else {
                        showAuthError(isRegisterMode ? R.string.orbit_error_register : R.string.orbit_error_login);
                    }
                } else {
                    showAuthError(response.code() >= 500 ? R.string.orbit_error_server
                            : (isRegisterMode ? R.string.orbit_error_register : R.string.orbit_error_login));
                }
            }

            @Override
            public void onFailure(Call<JsonObject> call, Throwable t) {
                setLoading(false);
                showAuthError(R.string.orbit_error_connection);
            }
        });
    }

    private void setLoading(boolean isLoading) {
        this.isLoading = isLoading;
        progressBar.setVisibility(isLoading ? View.VISIBLE : View.GONE);
        btnLogin.setEnabled(!isLoading);
        btnToggleRegister.setEnabled(!isLoading);
        tilFullName.setEnabled(!isLoading);
        tilPhone.setEnabled(!isLoading);
        tilPassword.setEnabled(!isLoading);
    }
}
