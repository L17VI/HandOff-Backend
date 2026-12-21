package ru.handoff.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import ru.handoff.config.AuthRateLimitProperties;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lightweight bounded in-memory rate limiter for {@code POST /api/v1/auth/login},
 * {@code /refresh}, {@code /logout}, {@code /password-reset/request}, and
 * {@code /password-reset/confirm}. Uses {@link HttpServletRequest#getRemoteAddr()} as the
 * bucket key and never trusts unverified {@code X-Forwarded-For} headers.
 */
@Slf4j
public class AuthRateLimitFilter extends OncePerRequestFilter {

    static final int MAX_TRACKED_KEYS = 10_000;
    private static final int CLEANUP_INTERVAL_REQUESTS = 256;
    private static final String RETRY_AFTER_HEADER = "Retry-After";
    private static final String TOO_MANY_REQUESTS_MESSAGE =
            "Too many authentication requests. Please try again later.";

    private static final PathPatternRequestMatcher LOGIN_MATCHER =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/v1/auth/login");
    private static final PathPatternRequestMatcher REFRESH_MATCHER =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/v1/auth/refresh");
    private static final PathPatternRequestMatcher LOGOUT_MATCHER =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/v1/auth/logout");
    private static final PathPatternRequestMatcher PASSWORD_RESET_REQUEST_MATCHER =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/v1/auth/password-reset/request");
    private static final PathPatternRequestMatcher PASSWORD_RESET_CONFIRM_MATCHER =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/v1/auth/password-reset/confirm");

    private final AuthRateLimitProperties properties;
    private final ApiErrorResponseWriter apiErrorResponseWriter;
    private final Clock clock;
    private final ConcurrentHashMap<String, WindowCounter> counters = new ConcurrentHashMap<>();
    private final AtomicInteger requestCounter = new AtomicInteger();

    public AuthRateLimitFilter(
            AuthRateLimitProperties properties,
            ApiErrorResponseWriter apiErrorResponseWriter
    ) {
        this(properties, apiErrorResponseWriter, Clock.systemUTC());
    }

    AuthRateLimitFilter(
            AuthRateLimitProperties properties,
            ApiErrorResponseWriter apiErrorResponseWriter,
            Clock clock
    ) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.apiErrorResponseWriter = Objects.requireNonNull(
                apiErrorResponseWriter, "apiErrorResponseWriter must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!properties.isEnabled()) {
            return true;
        }
        return !LOGIN_MATCHER.matches(request)
                && !REFRESH_MATCHER.matches(request)
                && !LOGOUT_MATCHER.matches(request)
                && !PASSWORD_RESET_REQUEST_MATCHER.matches(request)
                && !PASSWORD_RESET_CONFIRM_MATCHER.matches(request);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        Instant now = clock.instant();
        if (requestCounter.incrementAndGet() % CLEANUP_INTERVAL_REQUESTS == 0) {
            evictExpired(now);
        }

        String clientKey = resolveClientKey(request);
        if (!counters.containsKey(clientKey) && counters.size() >= MAX_TRACKED_KEYS) {
            evictExpired(now);
            if (counters.size() >= MAX_TRACKED_KEYS) {
                reject(request, response, properties.getWindowSeconds());
                return;
            }
        }

        Duration window = Duration.ofSeconds(properties.getWindowSeconds());
        WindowCounter updated = counters.compute(clientKey, (ignored, existing) -> {
            if (existing == null || !now.isBefore(existing.windowEnd())) {
                return new WindowCounter(now.plus(window), 1);
            }
            return new WindowCounter(existing.windowEnd(), existing.count() + 1);
        });

        if (updated.count() > properties.getMaxRequests()) {
            long remainingMillis = Duration.between(now, updated.windowEnd()).toMillis();
            long retryAfterSeconds = Math.max(1L, (remainingMillis + 999L) / 1000L);
            reject(request, response, retryAfterSeconds);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private void reject(
            HttpServletRequest request,
            HttpServletResponse response,
            long retryAfterSeconds
    ) throws IOException {
        log.warn("Auth rate limit exceeded: path={}, retryAfterSeconds={}",
                request.getRequestURI(), retryAfterSeconds);
        response.setHeader(RETRY_AFTER_HEADER, String.valueOf(retryAfterSeconds));
        apiErrorResponseWriter.write(
                request,
                response,
                HttpStatus.TOO_MANY_REQUESTS,
                TOO_MANY_REQUESTS_MESSAGE
        );
    }

    private void evictExpired(Instant now) {
        counters.entrySet().removeIf(entry -> !now.isBefore(entry.getValue().windowEnd()));
    }

    private static String resolveClientKey(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        if (remoteAddr == null || remoteAddr.isBlank()) {
            return "unknown";
        }
        return remoteAddr.trim();
    }

    private record WindowCounter(Instant windowEnd, int count) {
    }
}
