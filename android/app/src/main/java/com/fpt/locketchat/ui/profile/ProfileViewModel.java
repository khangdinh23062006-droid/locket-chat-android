package com.fpt.locketchat.ui.profile;

import android.app.Application;
import android.content.Context;
import android.net.Uri;
import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.core.content.ContextCompat;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.data.user.UserRepository;
import com.fpt.locketchat.ui.AccountEvent;
import com.fpt.locketchat.utils.ValidationUtils;
import com.google.gson.JsonObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class ProfileViewModel extends AndroidViewModel {
    public enum SaveResult { SAVED, INVALID_NAME, IMAGE_ERROR, FAILED }
    private final UserRepository users = new UserRepository(ApiClient.getService());
    private final MutableLiveData<JsonObject> profile = new MutableLiveData<>();
    private final MutableLiveData<AccountEvent<Boolean>> loadError = new MutableLiveData<>();
    private final MutableLiveData<AccountEvent<SaveResult>> saveResult = new MutableLiveData<>();
    private final MutableLiveData<Boolean> saving = new MutableLiveData<>(false);
    private final ExecutorService files = Executors.newSingleThreadExecutor();
    private Call<JsonObject> loadCall, saveCall;
    private boolean loaded, cleared;

    public ProfileViewModel(@NonNull Application app) { super(app); }
    public LiveData<JsonObject> profile() { return profile; }
    public LiveData<AccountEvent<Boolean>> loadError() { return loadError; }
    public LiveData<AccountEvent<SaveResult>> saveResult() { return saveResult; }
    public LiveData<Boolean> saving() { return saving; }

    public void load() {
        if (loaded) return;
        loaded = true;
        loadCall = users.getProfile();
        loadCall.enqueue(new Callback<JsonObject>() {
            @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (profile.getValue() != null) return;
                JsonObject body = response.body();
                if (response.isSuccessful() && body != null && body.has("data") && body.get("data").isJsonObject()) {
                    profile.setValue(body.getAsJsonObject("data"));
                } else loadError.setValue(new AccountEvent<>(true));
            }
            @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                if (!call.isCanceled()) loadError.setValue(new AccountEvent<>(true));
            }
        });
    }

    public void save(String name, String bio, Uri avatar) {
        if (Boolean.TRUE.equals(saving.getValue())) return;
        if (!ValidationUtils.isNotEmpty(name)) { finish(SaveResult.INVALID_NAME); return; }
        saving.setValue(true);
        if (avatar == null) {
            JsonObject body = new JsonObject();
            body.addProperty("fullName", name);
            body.addProperty("bio", bio);
            send(users.updateProfile(body), name, bio, null);
            return;
        }
        files.execute(() -> prepareImage(name, bio, avatar));
    }

    private void prepareImage(String name, String bio, Uri avatar) {
        File file = null;
        try {
            Context app = getApplication();
            String mime = app.getContentResolver().getType(avatar);
            if (mime == null || !mime.startsWith("image/")) mime = "image/jpeg";
            String extension = "image/png".equals(mime) ? ".png" : "image/webp".equals(mime) ? ".webp"
                    : "image/heic".equals(mime) ? ".heic" : ".jpg";
            file = File.createTempFile("profile_avatar_", extension, app.getCacheDir());
            try (InputStream in = app.getContentResolver().openInputStream(avatar);
                 FileOutputStream out = new FileOutputStream(file)) {
                if (in == null) throw new IllegalStateException("Image unavailable");
                byte[] buffer = new byte[8192];
                int count;
                while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            }
            File imageFile = file;
            MultipartBody.Part image = MultipartBody.Part.createFormData("avatar", "avatar" + extension,
                    RequestBody.create(MediaType.parse(mime), imageFile));
            RequestBody bioPart = RequestBody.create(MediaType.parse("text/plain; charset=utf-8"), bio);
            RequestBody namePart = RequestBody.create(MediaType.parse("text/plain; charset=utf-8"), name);
            ContextCompat.getMainExecutor(getApplication()).execute(() -> {
                if (cleared) { imageFile.delete(); return; }
                send(users.updateProfile(image, bioPart, namePart), name, bio, imageFile);
            });
        } catch (Exception error) {
            if (file != null) file.delete();
            ContextCompat.getMainExecutor(getApplication()).execute(() -> { if (!cleared) finish(SaveResult.IMAGE_ERROR); });
        }
    }

    private void send(Call<JsonObject> call, String name, String bio, File file) {
        saveCall = call;
        call.enqueue(new Callback<JsonObject>() {
            @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (file != null) file.delete();
                if (cleared) return;
                if (response.isSuccessful()) {
                    getApplication().getSharedPreferences("locket_prefs", Context.MODE_PRIVATE)
                            .edit().putString("user_name", name).apply();
                    JsonObject previous = profile.getValue();
                    JsonObject updated = previous == null ? new JsonObject() : previous.deepCopy();
                    updated.addProperty("full_name", name);
                    updated.addProperty("bio", bio);
                    JsonObject body = response.body();
                    if (body != null && body.has("data") && body.get("data").isJsonObject()) {
                        JsonObject data = body.getAsJsonObject("data");
                        if (data.has("avatarUrl") && !data.get("avatarUrl").isJsonNull())
                            updated.add("avatar_url", data.get("avatarUrl"));
                    }
                    profile.setValue(updated);
                    finish(SaveResult.SAVED);
                } else finish(SaveResult.FAILED);
            }
            @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                if (file != null) file.delete();
                if (!cleared && !call.isCanceled()) finish(SaveResult.FAILED);
            }
        });
    }

    private void finish(SaveResult result) {
        saving.setValue(false);
        saveResult.setValue(new AccountEvent<>(result));
    }

    @Override protected void onCleared() {
        cleared = true;
        if (loadCall != null) loadCall.cancel();
        if (saveCall != null) saveCall.cancel();
        files.shutdownNow();
    }
}
