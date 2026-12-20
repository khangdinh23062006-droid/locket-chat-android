package com.fpt.locketchat.utils;

import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class UserValidatorTest {
    @Test public void acceptsVietnameseMobilePrefixesWithTenDigits() {
        assertTrue(ValidationUtils.isValidPhoneNumber("0901234567"));
        assertTrue(ValidationUtils.isValidPhoneNumber("0389998888"));
        assertTrue(ValidationUtils.isValidPhoneNumber("0581234567"));
    }

    @Test public void rejectsMalformedPhoneNumbers() {
        assertFalse(ValidationUtils.isValidPhoneNumber("0123456789"));
        assertFalse(ValidationUtils.isValidPhoneNumber("090123456"));
        assertFalse(ValidationUtils.isValidPhoneNumber("090123456a"));
        assertFalse(ValidationUtils.isValidPhoneNumber(null));
    }

    @Test public void enforcesSixCharacterPasswordMinimum() {
        assertTrue(ValidationUtils.isValidPassword("secret1"));
        assertFalse(ValidationUtils.isValidPassword("12345"));
        assertFalse(ValidationUtils.isValidPassword("     "));
        assertFalse(ValidationUtils.isValidPassword(null));
    }
}
