package com.eventpro;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

public final class TestPasswords {
    public static final String RAW = "Test@1234";
    public static final String ENCODED = new BCryptPasswordEncoder().encode(TestPasswords.RAW);

    private TestPasswords() {
    }
}
