package com.fpt.locketchat.utils;

import java.util.regex.Pattern;
import java.util.Base64;
import java.util.regex.Matcher;

public class ValidationUtils {
    // Regex định dạng số điện thoại Việt Nam (10 chữ số, bắt đầu bằng 03, 05, 07, 08, 09)
    private static final Pattern VIETNAM_PHONE_PATTERN = Pattern.compile("^(03|05|07|08|09)[0-9]{8}$");

    public static boolean isValidPhoneNumber(String phone) {
        if (phone == null || phone.trim().isEmpty()) {
            return false;
        }
        return VIETNAM_PHONE_PATTERN.matcher(phone.trim()).matches();
    }

    public static boolean isValidPassword(String password) {
        if (password == null) return false;
        return password.trim().length() >= 6;
    }

    public static boolean isNotEmpty(String text) {
        return text != null && !text.trim().isEmpty();
    }

    /** Returns the JWT expiry time in epoch milliseconds, or 0 for malformed tokens. */
    public static long tokenExpiryMillis(String token) {
        if (token == null) return 0;
        try {
            String[] parts = token.split("\\.");
            if (parts.length != 3) return 0;
            byte[] payload = Base64.getUrlDecoder().decode(parts[1]);
            String json = new String(payload, java.nio.charset.StandardCharsets.UTF_8);
            Matcher matcher = Pattern.compile("\\\"exp\\\"\\s*:\\s*(\\d+)").matcher(json);
            if (!matcher.find()) return 0;
            long expirySeconds = Long.parseLong(matcher.group(1));
            return expirySeconds * 1000L;
        } catch (Exception ignored) { return 0; }
    }
}
