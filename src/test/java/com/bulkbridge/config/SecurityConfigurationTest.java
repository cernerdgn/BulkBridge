package com.bulkbridge.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;

class SecurityConfigurationTest {
    private final SecurityConfiguration configuration = new SecurityConfiguration();

    @Test
    void acceptsTenCharacterPasswordAndStoresAnUsableHash() {
        String password = "test-pass!";
        var users = configuration.users("test-user", password);
        var user = users.loadUserByUsername("test-user");

        assertTrue(
                PasswordEncoderFactories.createDelegatingPasswordEncoder()
                        .matches(password, user.getPassword()));
    }

    @Test
    void rejectsNineCharacterPassword() {
        var exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> configuration.users("test-user", "test-pass"));

        assertEquals("AUTH_PASSWORD must have at least 10 characters", exception.getMessage());
    }
}
