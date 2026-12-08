package ru.handoff.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import ru.handoff.config.DevAccountPasswordsProperties;
import ru.handoff.entity.UserEntity;
import ru.handoff.repository.UserRepository;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DevAccountPasswordInitializerTest {

    @Mock
    private UserRepository userRepository;

    private PasswordEncoder passwordEncoder;
    private DevAccountPasswordsProperties properties;
    private DevAccountPasswordInitializer initializer;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        properties = new DevAccountPasswordsProperties();
        initializer = new DevAccountPasswordInitializer(properties, userRepository, passwordEncoder);
    }

    @Test
    void shouldLeaveMarkerUntouchedWhenEnvPasswordsAreMissingOrBlank() {
        properties.setAdmin(null);
        properties.setCurator("");
        properties.setTrusted("   ");
        properties.setStudent(null);

        initializer.run(new DefaultApplicationArguments());

        verify(userRepository, never()).findByEmailIgnoreCase(any());
        verify(userRepository, never()).save(any());
    }

    @Test
    void shouldEncodeAndSaveBcryptHashWhenValidPasswordProvidedForDisabledAccount() {
        String rawStudentPassword = "Pass-" + UUID.randomUUID();
        properties.setStudent(rawStudentPassword);

        UserEntity student = createSeedUser("student@handoff.local", PasswordMarkers.DISABLED_PASSWORD_HASH);
        when(userRepository.findByEmailIgnoreCase("student@handoff.local")).thenReturn(Optional.of(student));
        when(userRepository.save(any(UserEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        initializer.run(new DefaultApplicationArguments());

        verify(userRepository).save(student);
        String savedHash = student.getPasswordHash();
        assertThat(savedHash)
                .isNotEqualTo(rawStudentPassword)
                .isNotEqualTo(PasswordMarkers.DISABLED_PASSWORD_HASH)
                .startsWith("$2");
        assertThat(passwordEncoder.matches(rawStudentPassword, savedHash)).isTrue();
    }

    @Test
    void shouldNotOverwriteExistingNonMarkerPasswordHash() {
        String existingRawPassword = "Existing-" + UUID.randomUUID();
        String existingHash = passwordEncoder.encode(existingRawPassword);
        String newRawPassword = "Replacement-" + UUID.randomUUID();

        properties.setAdmin(newRawPassword);
        UserEntity admin = createSeedUser("admin@handoff.local", existingHash);
        when(userRepository.findByEmailIgnoreCase("admin@handoff.local")).thenReturn(Optional.of(admin));

        initializer.run(new DefaultApplicationArguments());

        verify(userRepository, never()).save(any());
        assertThat(admin.getPasswordHash()).isEqualTo(existingHash);
        assertThat(passwordEncoder.matches(existingRawPassword, admin.getPasswordHash())).isTrue();
        assertThat(passwordEncoder.matches(newRawPassword, admin.getPasswordHash())).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "short",
            "1234567",
            "   abc   ",
            "changeme",
            "ChangeMe",
            "change_me",
            "password",
            "PASSWORD",
            "admin123",
            "12345678",
            "123456789",
            "qwerty123",
            PasswordMarkers.DISABLED_PASSWORD_HASH
    })
    void shouldFailFastWithoutSavingOrLeakingPasswordWhenConfiguredPasswordIsWeakOrShort(String invalidPassword) {
        properties.setAdmin("Valid-" + UUID.randomUUID());
        properties.setCurator(invalidPassword);

        lenient().when(userRepository.findByEmailIgnoreCase(any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> initializer.run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("curator@handoff.local")
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain(invalidPassword));

        verify(userRepository, never()).save(any());
    }

    private static UserEntity createSeedUser(String email, String passwordHash) {
        UserEntity user = new UserEntity();
        user.setEmail(email);
        user.setPasswordHash(passwordHash);
        user.setFullName("Test Dev User");
        user.setActive(true);
        return user;
    }
}
