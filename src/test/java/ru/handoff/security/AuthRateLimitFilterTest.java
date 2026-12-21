package ru.handoff.security;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import ru.handoff.config.AuthRateLimitProperties;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class AuthRateLimitFilterTest {

    private MutableClock clock;
    private AuthRateLimitProperties properties;
    private ObjectMapper objectMapper;
    private AuthRateLimitFilter filter;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-19T00:00:00Z"));
        properties = new AuthRateLimitProperties();
        properties.setEnabled(true);
        properties.setMaxRequests(2);
        properties.setWindowSeconds(60);
        objectMapper = new ObjectMapper();
        filter = new AuthRateLimitFilter(properties, new ApiErrorResponseWriter(objectMapper), clock);
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void allowsWithinLimitAndReturns429WithRetryAfterAndRequestIdOnExceed() throws ServletException, IOException {
        MDC.put(RequestCorrelationFilter.MDC_REQUEST_ID_KEY, "rl-req-1");

        for (int i = 0; i < 2; i++) {
            MockHttpServletRequest req = authRequest("POST", "/api/v1/auth/login", "10.0.0.1");
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());
            assertThat(res.getStatus()).isEqualTo(200);
        }

        MockHttpServletRequest blockedReq = authRequest("POST", "/api/v1/auth/refresh", "10.0.0.1");
        MockHttpServletResponse blockedRes = new MockHttpServletResponse();
        filter.doFilter(blockedReq, blockedRes, new MockFilterChain());

        assertThat(blockedRes.getStatus()).isEqualTo(429);
        assertThat(blockedRes.getHeader("Retry-After")).isEqualTo("60");
        JsonNode json = objectMapper.readTree(blockedRes.getContentAsString());
        assertThat(json.get("status").asInt()).isEqualTo(429);
        assertThat(json.get("requestId").asString()).isEqualTo("rl-req-1");
    }

    @Test
    void resetsBucketAfterWindowExpires() throws ServletException, IOException {
        for (int i = 0; i < 2; i++) {
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(authRequest("POST", "/api/v1/auth/login", "10.0.0.2"), res, new MockFilterChain());
            assertThat(res.getStatus()).isEqualTo(200);
        }

        clock.advanceSeconds(30);
        MockHttpServletResponse stillBlocked = new MockHttpServletResponse();
        filter.doFilter(authRequest("POST", "/api/v1/auth/login", "10.0.0.2"), stillBlocked, new MockFilterChain());
        assertThat(stillBlocked.getStatus()).isEqualTo(429);
        assertThat(stillBlocked.getHeader("Retry-After")).isEqualTo("30");

        clock.advanceSeconds(30);
        MockHttpServletResponse allowedAgain = new MockHttpServletResponse();
        filter.doFilter(authRequest("POST", "/api/v1/auth/login", "10.0.0.2"), allowedAgain, new MockFilterChain());
        assertThat(allowedAgain.getStatus()).isEqualTo(200);
    }

    @Test
    void ignoresNonAuthRoutesAndGetMethodAndSpoofedForwardedFor() throws ServletException, IOException {
        for (int i = 0; i < 5; i++) {
            MockHttpServletResponse pingRes = new MockHttpServletResponse();
            filter.doFilter(authRequest("GET", "/api/v1/ping", "10.0.0.3"), pingRes, new MockFilterChain());
            assertThat(pingRes.getStatus()).isEqualTo(200);

            MockHttpServletResponse getLoginRes = new MockHttpServletResponse();
            filter.doFilter(authRequest("GET", "/api/v1/auth/login", "10.0.0.3"), getLoginRes, new MockFilterChain());
            assertThat(getLoginRes.getStatus()).isEqualTo(200);
        }

        // Different spoofed X-Forwarded-For headers from same remoteAddr share one bucket.
        for (int i = 0; i < 2; i++) {
            MockHttpServletRequest req = authRequest("POST", "/api/v1/auth/login", "10.0.0.4");
            req.addHeader("X-Forwarded-For", "192.0.2." + (i + 1));
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());
            assertThat(res.getStatus()).isEqualTo(200);
        }

        MockHttpServletRequest spoofed = authRequest("POST", "/api/v1/auth/login", "10.0.0.4");
        spoofed.addHeader("X-Forwarded-For", "198.51.100.99");
        MockHttpServletResponse spoofedRes = new MockHttpServletResponse();
        filter.doFilter(spoofed, spoofedRes, new MockFilterChain());
        assertThat(spoofedRes.getStatus()).isEqualTo(429);

        // Distinct remoteAddr has its own bucket.
        MockHttpServletResponse otherIpRes = new MockHttpServletResponse();
        filter.doFilter(authRequest("POST", "/api/v1/auth/login", "10.0.0.5"), otherIpRes, new MockFilterChain());
        assertThat(otherIpRes.getStatus()).isEqualTo(200);
    }

    @Test
    void bypassesFilteringWhenDisabled() throws ServletException, IOException {
        properties.setEnabled(false);

        for (int i = 0; i < 5; i++) {
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(authRequest("POST", "/api/v1/auth/login", "10.0.0.6"), res, new MockFilterChain());
            assertThat(res.getStatus()).isEqualTo(200);
        }
    }

    @Test
    void limitsLogoutAndPasswordResetEndpoints() throws ServletException, IOException {
        for (String path : new String[]{
                "/api/v1/auth/logout",
                "/api/v1/auth/password-reset/request",
                "/api/v1/auth/password-reset/confirm"
        }) {
            String ip = "10.1.0." + Math.abs(path.hashCode() % 200);
            for (int i = 0; i < 2; i++) {
                MockHttpServletResponse res = new MockHttpServletResponse();
                filter.doFilter(authRequest("POST", path, ip), res, new MockFilterChain());
                assertThat(res.getStatus()).isEqualTo(200);
            }
            MockHttpServletResponse blocked = new MockHttpServletResponse();
            filter.doFilter(authRequest("POST", path, ip), blocked, new MockFilterChain());
            assertThat(blocked.getStatus()).as("Expected 429 for %s", path).isEqualTo(429);
            assertThat(blocked.getHeader("Retry-After")).isEqualTo("60");
        }
    }

    private static MockHttpServletRequest authRequest(String method, String uri, String remoteAddr) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setRemoteAddr(remoteAddr);
        return request;
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        private void advanceSeconds(long seconds) {
            this.current = this.current.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
