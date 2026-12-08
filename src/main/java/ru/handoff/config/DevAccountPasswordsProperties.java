package ru.handoff.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Optional local passwords for seeded {@code dev} accounts bound from {@code app.dev-seed.passwords.*}.
 * Blank values keep corresponding accounts locked.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.dev-seed.passwords")
public class DevAccountPasswordsProperties {

    private String admin;
    private String curator;
    private String trusted;
    private String student;
}
