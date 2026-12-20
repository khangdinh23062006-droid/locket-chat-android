package com.fpt.locketchat.data.user;

import com.fpt.locketchat.ui.AccountEvent;
import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.Test;
import static org.junit.Assert.*;

public class AuthSessionTest {
    private String token(long expirySeconds) {
        String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"exp\":" + expirySeconds + "}").getBytes(StandardCharsets.UTF_8));
        return "header." + payload + ".signature";
    }

    private JsonObject response(String token) {
        JsonObject user = new JsonObject();
        user.addProperty("id", 7);
        user.addProperty("fullName", "Nguyễn An");
        user.addProperty("phoneNumber", "0901234567");
        JsonObject data = new JsonObject();
        data.addProperty("token", token);
        data.add("user", user);
        JsonObject response = new JsonObject();
        response.addProperty("success", true);
        response.add("data", data);
        return response;
    }

    @Test public void acceptsCompleteUnexpiredSession() {
        AuthSession session = AuthSession.parse(response(token(200)), 100_000);
        assertNotNull(session);
        assertEquals(7, session.userId);
        assertEquals("Nguyễn An", session.name);
    }

    @Test public void rejectsExpiredMalformedAndIncompleteSessions() {
        assertNull(AuthSession.parse(response(token(100)), 100_000));
        assertNull(AuthSession.parse(response("invalid"), 0));
        JsonObject incomplete = response(token(200));
        incomplete.getAsJsonObject("data").getAsJsonObject("user").remove("phoneNumber");
        assertNull(AuthSession.parse(incomplete, 0));
        assertNull(AuthSession.parse(null, 0));
    }

    @Test public void consumesUiEventOnlyOnce() {
        AccountEvent<Integer> event = new AccountEvent<>(42);
        assertEquals(Integer.valueOf(42), event.consume());
        assertNull(event.consume());
    }
}
