package com.fpt.locketchat.ui.auth;

import android.app.Application;
import android.content.Context;
import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.fpt.locketchat.R;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.data.user.AuthSession;
import com.fpt.locketchat.data.user.UserRepository;
import com.fpt.locketchat.ui.AccountEvent;
import com.fpt.locketchat.utils.ValidationUtils;
import com.google.gson.JsonObject;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class AuthViewModel extends AndroidViewModel {
    private final UserRepository users = new UserRepository(ApiClient.getService());
    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(false);
    private final MutableLiveData<AccountEvent<Integer>> result = new MutableLiveData<>();
    private Call<JsonObject> request;

    public AuthViewModel(@NonNull Application app) { super(app); }
    public LiveData<Boolean> loading() { return loading; }
    public LiveData<AccountEvent<Integer>> result() { return result; }

    // A result of zero means the session was saved successfully.
    public void submit(boolean register, String name, String phone, String password) {
        if (Boolean.TRUE.equals(loading.getValue())) return;
        if (register && !ValidationUtils.isNotEmpty(name)) { finish(R.string.error_empty_fields); return; }
        if (!ValidationUtils.isValidPhoneNumber(phone)) { finish(R.string.error_invalid_phone); return; }
        if (!ValidationUtils.isValidPassword(password)) { finish(R.string.error_password_short); return; }
        JsonObject body = new JsonObject();
        body.addProperty("phoneNumber", phone);
        body.addProperty("password", password);
        if (register) body.addProperty("fullName", name);
        loading.setValue(true);
        request = register ? users.register(body) : users.login(body);
        request.enqueue(new Callback<JsonObject>() {
            @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                AuthSession session = response.isSuccessful() ? AuthSession.parse(response.body(), System.currentTimeMillis()) : null;
                if (session == null) {
                    finish(response.code() == 401 ? R.string.error_credentials
                            : response.code() == 409 ? R.string.error_phone_registered : R.string.error_auth_generic);
                    return;
                }
                getApplication().getSharedPreferences("locket_prefs", Context.MODE_PRIVATE).edit()
                        .putString("token", session.token).putInt("user_id", session.userId)
                        .putString("user_name", session.name).putString("user_phone", session.phone).apply();
                ApiClient.setAuthToken(session.token);
                finish(0);
            }
            @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                if (!call.isCanceled()) finish(R.string.server_unavailable);
            }
        });
    }

    private void finish(int message) {
        loading.setValue(false);
        result.setValue(new AccountEvent<>(message));
    }

    @Override protected void onCleared() {
        if (request != null) request.cancel();
    }
}
