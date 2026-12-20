package com.fpt.locketchat.ui.auth;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;
import com.fpt.locketchat.R;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.data.user.SessionManager;
import com.fpt.locketchat.ui.main.MainActivity;
import com.fpt.locketchat.utils.LocaleUtils;

public class LoginActivity extends AppCompatActivity {
    private EditText name, phone, password;
    private View nameContainer;
    private Button submit, toggle;
    private ProgressBar progress;
    private boolean register;
    private AuthViewModel model;

    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(LocaleUtils.apply(base)); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String token = getSharedPreferences("locket_prefs", MODE_PRIVATE).getString("token", null);
        if (SessionManager.isTokenValid(token, System.currentTimeMillis())) {
            ApiClient.setAuthToken(token);
            startActivity(new Intent(this, MainActivity.class));
            finish();
            return;
        }
        if (token != null) {
            SessionManager.clear(getSharedPreferences("locket_prefs", MODE_PRIVATE));
            ApiClient.setAuthToken(null);
        }
        setContentView(R.layout.activity_login);
        register = state != null && state.getBoolean("register_mode");
        name = findViewById(R.id.etFullName);
        nameContainer = findViewById(R.id.tilFullName);
        phone = findViewById(R.id.etPhone);
        password = findViewById(R.id.etPassword);
        submit = findViewById(R.id.btnLogin);
        toggle = findViewById(R.id.btnToggleRegister);
        progress = findViewById(R.id.progressBar);
        model = new ViewModelProvider(this).get(AuthViewModel.class);
        updateMode();
        toggle.setOnClickListener(v -> { register = !register; updateMode(); });
        submit.setOnClickListener(v -> model.submit(register, name.getText().toString().trim(),
                phone.getText().toString().trim(), password.getText().toString().trim()));
        model.loading().observe(this, loading -> {
            progress.setVisibility(loading ? View.VISIBLE : View.GONE);
            submit.setEnabled(!loading);
            toggle.setEnabled(!loading);
        });
        model.result().observe(this, event -> {
            Integer message = event.consume();
            if (message == null) return;
            if (message == 0) {
                Toast.makeText(this, R.string.login_success, Toast.LENGTH_SHORT).show();
                startActivity(new Intent(this, MainActivity.class));
                finish();
            } else Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        });
    }

    private void updateMode() {
        nameContainer.setVisibility(register ? View.VISIBLE : View.GONE);
        submit.setText(register ? R.string.btn_register : R.string.btn_login);
        toggle.setText(register ? R.string.btn_login : R.string.btn_register);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("register_mode", register);
        super.onSaveInstanceState(state);
    }
}
