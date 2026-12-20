package com.fpt.locketchat.data.user;

import org.junit.Test;
import java.util.Base64;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SessionManagerTest {
    private String token(long expirySeconds) {
        String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"exp\":" + expirySeconds + "}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return "header." + payload + ".signature";
    }

    @Test public void acceptsOnlyUnexpiredTokens() {
        assertTrue(SessionManager.isTokenValid(token(200), 100_000));
        assertFalse(SessionManager.isTokenValid(token(100), 100_000));
        assertFalse(SessionManager.isTokenValid(null, 100_000));
    }
}
