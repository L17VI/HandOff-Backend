package ru.handoff;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import ru.handoff.security.JwtService;

import java.security.SecureRandom;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class HandoffBackendApplicationTests {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    @Autowired
    private JwtService jwtService;

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        byte[] keyBytes = new byte[32];
        SECURE_RANDOM.nextBytes(keyBytes);
        String ephemeralSecret = Base64.getEncoder().encodeToString(keyBytes);
        registry.add("app.jwt.secret", () -> ephemeralSecret);
    }

    @Test
    void contextLoads() {
        assertThat(jwtService).isNotNull();
    }
}
