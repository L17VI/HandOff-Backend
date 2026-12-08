package ru.handoff.security;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.config.DevAccountPasswordsProperties;
import ru.handoff.entity.UserEntity;
import ru.handoff.repository.UserRepository;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Initializes BCrypt password hashes for {@code dev} seed accounts when configured via
 * local environment variables. Leaves unconfigured accounts disabled and never logs secrets.
 */
@Slf4j
@Component
@Profile("dev")
@EnableConfigurationProperties(DevAccountPasswordsProperties.class)
@RequiredArgsConstructor
public class DevAccountPasswordInitializer implements ApplicationRunner {

    static final int MIN_PASSWORD_LENGTH = 8;

    private static final Set<String> WEAK_PLACEHOLDERS = Set.of(
            "changeme",
            "change_me",
            "password",
            "admin123",
            "12345678",
            "123456789",
            "qwerty123",
            PasswordMarkers.DISABLED_PASSWORD_HASH.toLowerCase(Locale.ROOT)
    );

    private final DevAccountPasswordsProperties passwordsProperties;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        List<DevAccountSpec> accounts = List.of(
                new DevAccountSpec("admin", "admin@handoff.local", passwordsProperties.getAdmin()),
                new DevAccountSpec("curator", "curator@handoff.local", passwordsProperties.getCurator()),
                new DevAccountSpec("trusted", "trusted@handoff.local", passwordsProperties.getTrusted()),
                new DevAccountSpec("student", "student@handoff.local", passwordsProperties.getStudent())
        );

        // Fail fast across all configured passwords before updating any user row.
        for (DevAccountSpec account : accounts) {
            if (isConfigured(account.rawPassword())) {
                validatePassword(account);
            }
        }

        for (DevAccountSpec account : accounts) {
            if (!isConfigured(account.rawPassword())) {
                log.info("Dev account {} left disabled (password not configured)", account.email());
                continue;
            }
            initializeAccountIfDisabled(account);
        }
    }

    private void initializeAccountIfDisabled(DevAccountSpec account) {
        UserEntity user = userRepository.findByEmailIgnoreCase(account.email()).orElse(null);
        if (user == null) {
            log.warn("Dev account {} not found in database; skipping password initialization", account.email());
            return;
        }
        if (!PasswordMarkers.isDisabledPasswordHash(user.getPasswordHash())) {
            log.info("Dev account {} already has a custom password hash; skipping initialization", user.getEmail());
            return;
        }

        user.setPasswordHash(passwordEncoder.encode(account.rawPassword()));
        userRepository.save(user);
        log.info("Initialized BCrypt password hash for dev account {}", user.getEmail());
    }

    private static boolean isConfigured(String rawPassword) {
        return rawPassword != null && !rawPassword.isBlank();
    }

    private static void validatePassword(DevAccountSpec account) {
        String rawPassword = account.rawPassword();
        if (rawPassword.length() < MIN_PASSWORD_LENGTH
                || rawPassword.trim().length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException(
                    "Configured dev credential for " + account.label() + " (" + account.email()
                            + ") must be at least " + MIN_PASSWORD_LENGTH + " characters long");
        }
        String normalized = rawPassword.trim().toLowerCase(Locale.ROOT);
        if (WEAK_PLACEHOLDERS.contains(normalized) || PasswordMarkers.isDisabledPasswordHash(rawPassword)) {
            throw new IllegalStateException(
                    "Configured dev credential for " + account.label() + " (" + account.email()
                            + ") must not use a weak or disabled marker placeholder");
        }
    }

    private record DevAccountSpec(String label, String email, String rawPassword) {
    }
}
