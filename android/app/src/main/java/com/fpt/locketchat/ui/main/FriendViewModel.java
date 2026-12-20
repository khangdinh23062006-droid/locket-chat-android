package com.fpt.locketchat.ui.main;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import com.fpt.locketchat.data.api.ApiClient;
import com.fpt.locketchat.data.user.UserRepository;
import com.google.gson.JsonObject;
import java.util.HashSet;
import java.util.Set;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class FriendViewModel extends ViewModel {
    public static final class Result {
        public final boolean success;
        public final JsonObject body;
        private Result(boolean success, JsonObject body) { this.success = success; this.body = body; }
    }

    private final UserRepository users = new UserRepository(ApiClient.getService());
    private final Set<Call<JsonObject>> active = new HashSet<>();

    public LiveData<Result> search(String phone) { return request(users.searchByPhone(phone)); }
    public LiveData<Result> friends() { return request(users.getFriends()); }
    public LiveData<Result> requests() { return request(users.getFriendRequests()); }
    public LiveData<Result> send(int id) {
        JsonObject body = new JsonObject();
        body.addProperty("friendId", id);
        return request(users.sendFriendRequest(body));
    }
    public LiveData<Result> respond(int id, String action) { return request(users.respondFriendRequest(id, action)); }

    private LiveData<Result> request(Call<JsonObject> call) {
        MutableLiveData<Result> result = new MutableLiveData<>();
        active.add(call);
        call.enqueue(new Callback<JsonObject>() {
            @Override public void onResponse(Call<JsonObject> c, Response<JsonObject> response) {
                active.remove(c);
                result.setValue(new Result(response.isSuccessful(), response.body()));
            }
            @Override public void onFailure(Call<JsonObject> c, Throwable error) {
                active.remove(c);
                if (!c.isCanceled()) result.setValue(new Result(false, null));
            }
        });
        return result;
    }

    @Override protected void onCleared() {
        for (Call<JsonObject> call : active) call.cancel();
        active.clear();
    }
}
