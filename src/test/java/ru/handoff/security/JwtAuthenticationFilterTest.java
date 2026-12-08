package ru.handoff.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import ru.handoff.config.JwtProperties;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import tools.jackson.databind.ObjectMapper;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JwtAuthenticationFilterTest {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Instant FIXED_NOW = Instant.parse("2026-12-08T10:00:00Z");

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserRoleRepository userRoleRepository;

    private JwtService jwtService;
    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();

        JwtProperties properties = new JwtProperties();
        byte[] keyBytes = new byte[32];
        SECURE_RANDOM.nextBytes(keyBytes);
        properties.setSecret(Base64.getEncoder().encodeToString(keyBytes));
        properties.setAccessExpirationSeconds(900L);
        properties.setRefreshExpirationSeconds(604800L);
        properties.validate();

        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        jwtService = new JwtService(properties, fixedClock);
        ApiErrorResponseWriter errorResponseWriter = new ApiErrorResponseWriter(new ObjectMapper());
        filter = new JwtAuthenticationFilter(
                jwtService,
                userRepository,
                userRoleRepository,
                errorResponseWriter,
                fixedClock
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldSkipFilterForLoginAndRefreshEvenWithBrokenBearerHeader() throws Exception {
        MockHttpServletRequest loginRequest = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        loginRequest.addHeader(HttpHeaders.AUTHORIZATION, "Bearer invalid.jwt.token");
        MockHttpServletResponse loginResponse = new MockHttpServletResponse();
        MockFilterChain loginChain = new MockFilterChain();

        filter.doFilter(loginRequest, loginResponse, loginChain);

        assertThat(loginChain.getRequest()).isNotNull();
        assertThat(loginResponse.getStatus()).isEqualTo(200);

        MockHttpServletRequest refreshRequest = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        refreshRequest.addHeader(HttpHeaders.AUTHORIZATION, "Bearer ");
        MockHttpServletResponse refreshResponse = new MockHttpServletResponse();
        MockFilterChain refreshChain = new MockFilterChain();

        filter.doFilter(refreshRequest, refreshResponse, refreshChain);

        assertThat(refreshChain.getRequest()).isNotNull();
        assertThat(refreshResponse.getStatus()).isEqualTo(200);
        verify(userRepository, never()).findById(any());
    }

    @Test
    void shouldPassThroughWithEmptyContextWhenHeaderIsMissingOrNotBearer() throws Exception {
        MockHttpServletRequest noHeaderRequest = new MockHttpServletRequest("GET", "/api/v1/users/me");
        MockHttpServletResponse noHeaderResponse = new MockHttpServletResponse();
        MockFilterChain noHeaderChain = new MockFilterChain();

        filter.doFilter(noHeaderRequest, noHeaderResponse, noHeaderChain);

        assertThat(noHeaderChain.getRequest()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();

        MockHttpServletRequest basicHeaderRequest = new MockHttpServletRequest("GET", "/api/v1/users/me");
        basicHeaderRequest.addHeader(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz");
        MockHttpServletResponse basicHeaderResponse = new MockHttpServletResponse();
        MockFilterChain basicHeaderChain = new MockFilterChain();

        filter.doFilter(basicHeaderRequest, basicHeaderResponse, basicHeaderChain);

        assertThat(basicHeaderChain.getRequest()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void shouldRejectBlankOrRefreshTokenWith401AndStopFilterChain() throws Exception {
        MockHttpServletRequest blankRequest = new MockHttpServletRequest("GET", "/api/v1/users/me");
        blankRequest.addHeader(HttpHeaders.AUTHORIZATION, "Bearer    ");
        MockHttpServletResponse blankResponse = new MockHttpServletResponse();
        MockFilterChain blankChain = new MockFilterChain();

        filter.doFilter(blankRequest, blankResponse, blankChain);

        assertThat(blankChain.getRequest()).isNull();
        assertThat(blankResponse.getStatus()).isEqualTo(401);
        assertThat(blankResponse.getContentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();

        String refreshToken = jwtService.generateRefreshToken(5L, "student@handoff.local");
        MockHttpServletRequest refreshAsAccessRequest = new MockHttpServletRequest("GET", "/api/v1/users/me");
        refreshAsAccessRequest.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + refreshToken);
        MockHttpServletResponse refreshAsAccessResponse = new MockHttpServletResponse();
        MockFilterChain refreshAsAccessChain = new MockFilterChain();

        filter.doFilter(refreshAsAccessRequest, refreshAsAccessResponse, refreshAsAccessChain);

        assertThat(refreshAsAccessChain.getRequest()).isNull();
        assertThat(refreshAsAccessResponse.getStatus()).isEqualTo(401);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void shouldRejectDisabledPasswordMarkerWith401AndInactiveUserWith403() throws Exception {
        String accessToken = jwtService.generateAccessToken(9L, "user@handoff.local");

        UserEntity disabledPasswordUser = buildUser(9L, "user@handoff.local", PasswordMarkers.DISABLED_PASSWORD_HASH, true);
        when(userRepository.findById(9L)).thenReturn(Optional.of(disabledPasswordUser));

        MockHttpServletRequest disabledRequest = new MockHttpServletRequest("GET", "/api/v1/users/me");
        disabledRequest.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
        MockHttpServletResponse disabledResponse = new MockHttpServletResponse();
        MockFilterChain disabledChain = new MockFilterChain();

        filter.doFilter(disabledRequest, disabledResponse, disabledChain);

        assertThat(disabledChain.getRequest()).isNull();
        assertThat(disabledResponse.getStatus()).isEqualTo(401);

        UserEntity inactiveUser = buildUser(9L, "user@handoff.local", "$2a$10$dummyhashvalue", false);
        when(userRepository.findById(9L)).thenReturn(Optional.of(inactiveUser));

        MockHttpServletRequest inactiveRequest = new MockHttpServletRequest("GET", "/api/v1/users/me");
        inactiveRequest.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
        MockHttpServletResponse inactiveResponse = new MockHttpServletResponse();
        MockFilterChain inactiveChain = new MockFilterChain();

        filter.doFilter(inactiveRequest, inactiveResponse, inactiveChain);

        assertThat(inactiveChain.getRequest()).isNull();
        assertThat(inactiveResponse.getStatus()).isEqualTo(403);
        assertThat(inactiveResponse.getContentAsString()).contains("\"status\":403");
    }

    @Test
    void shouldAuthenticateActiveUserWithPrincipalAndDeduplicatedAuthorities() throws Exception {
        String accessToken = jwtService.generateAccessToken(15L, "event.curator@handoff.local");
        UserEntity user = buildUser(15L, "event.curator@handoff.local", "$2a$10$dummyhashvalue", true);

        RoleEntity eventCuratorRole = new RoleEntity();
        eventCuratorRole.setCode(RoleCode.EVENT_CURATOR);

        UserRoleEntity grant1 = new UserRoleEntity();
        grant1.setRole(eventCuratorRole);
        grant1.setEventId(101L);
        grant1.setValidFrom(FIXED_NOW.minusSeconds(60));

        UserRoleEntity grant2 = new UserRoleEntity();
        grant2.setRole(eventCuratorRole);
        grant2.setEventId(202L);
        grant2.setValidFrom(FIXED_NOW.minusSeconds(60));

        when(userRepository.findById(15L)).thenReturn(Optional.of(user));
        when(userRoleRepository.findActiveUserRoles(eq(15L), eq(FIXED_NOW))).thenReturn(List.of(grant1, grant2));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNotNull();
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertThat(authentication).isNotNull();
        assertThat(authentication.getPrincipal()).isInstanceOf(AuthenticatedUserPrincipal.class);

        AuthenticatedUserPrincipal principal = (AuthenticatedUserPrincipal) authentication.getPrincipal();
        assertThat(principal.id()).isEqualTo(15L);
        assertThat(principal.roles()).hasSize(2);
        assertThat(principal.hasEventCuratorAccess(101L)).isTrue();
        assertThat(principal.hasEventCuratorAccess(202L)).isTrue();
        assertThat(authentication.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_EVENT_CURATOR");
    }

    private static UserEntity buildUser(Long id, String email, String passwordHash, boolean active) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setEmail(email);
        user.setPasswordHash(passwordHash);
        user.setFullName("Test User");
        user.setTrusted(false);
        user.setActive(active);
        return user;
    }
}
