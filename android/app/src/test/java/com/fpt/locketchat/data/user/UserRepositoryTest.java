package com.fpt.locketchat.data.user;

import com.fpt.locketchat.data.api.ApiService;
import com.google.gson.JsonObject;
import java.lang.reflect.Proxy;
import org.junit.Test;
import retrofit2.Call;
import retrofit2.Response;
import static org.junit.Assert.*;

public class UserRepositoryTest {
    private String method;
    private Object[] arguments;
    private final JsonObject body = new JsonObject();
    @SuppressWarnings("unchecked")
    private final Call<JsonObject> call = (Call<JsonObject>) Proxy.newProxyInstance(
            Call.class.getClassLoader(), new Class<?>[]{Call.class},
            (proxy, invoked, args) -> {
                if ("execute".equals(invoked.getName())) return Response.success(body);
                throw new UnsupportedOperationException(invoked.getName());
            });
    private final ApiService api = (ApiService) Proxy.newProxyInstance(
            ApiService.class.getClassLoader(), new Class<?>[]{ApiService.class},
            (proxy, invoked, args) -> { method = invoked.getName(); arguments = args; return call; });
    private final UserRepository repository = new UserRepository(api);

    @Test public void loginReturnsApiResponse() throws Exception {
        body.addProperty("success", true);
        JsonObject request = new JsonObject();
        request.addProperty("phoneNumber", "0901234567");
        assertSame(body, repository.login(request).execute().body());
        assertEquals("login", method);
        assertSame(request, arguments[0]);
    }

    @Test public void phoneSearchReturnsFriendshipStatusFromApi() throws Exception {
        body.addProperty("friendship_status", "RECEIVED");
        assertEquals("RECEIVED", repository.searchByPhone("0912345678").execute().body()
                .get("friendship_status").getAsString());
        assertEquals("searchByPhone", method);
        assertEquals("0912345678", arguments[0]);
    }

    @Test public void addFriendUsesExistingBackendEndpoint() {
        JsonObject request = new JsonObject();
        request.addProperty("friendId", 7);
        assertSame(call, repository.addFriend(request));
        assertEquals("addFriend", method);
        assertSame(request, arguments[0]);
    }
}
