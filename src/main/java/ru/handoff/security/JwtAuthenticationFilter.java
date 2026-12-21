package ru.handoff.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.exception.InvalidJwtTokenException;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;

import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Objects;

/**
 * Authenticates requests presenting {@code Authorization: Bearer <accessToken>}.
 * Never logs raw tokens, headers, passwords, or password hashes.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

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
    private static final PathPatternRequestMatcher NOTIFICATION_STREAM_MATCHER =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/v1/notifications/stream");

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final ApiErrorResponseWriter apiErrorResponseWriter;
    private final Clock clock;

    public JwtAuthenticationFilter(
            JwtService jwtService,
            UserRepository userRepository,
            UserRoleRepository userRoleRepository,
            ApiErrorResponseWriter apiErrorResponseWriter
    ) {
        this(jwtService, userRepository, userRoleRepository, apiErrorResponseWriter, Clock.systemUTC());
    }

    JwtAuthenticationFilter(
            JwtService jwtService,
            UserRepository userRepository,
            UserRoleRepository userRoleRepository,
            ApiErrorResponseWriter apiErrorResponseWriter,
            Clock clock
    ) {
        this.jwtService = Objects.requireNonNull(jwtService, "jwtService must not be null");
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.userRoleRepository = Objects.requireNonNull(userRoleRepository, "userRoleRepository must not be null");
        this.apiErrorResponseWriter = Objects.requireNonNull(
                apiErrorResponseWriter, "apiErrorResponseWriter must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // Allow public auth endpoints even if the client sends an expired or stale Bearer header.
        return LOGIN_MATCHER.matches(request)
                || REFRESH_MATCHER.matches(request)
                || LOGOUT_MATCHER.matches(request)
                || PASSWORD_RESET_REQUEST_MATCHER.matches(request)
                || PASSWORD_RESET_CONFIRM_MATCHER.matches(request)
                || NOTIFICATION_STREAM_MATCHER.matches(request);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String authorizationHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authorizationHeader == null || !authorizationHeader.startsWith(BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = authorizationHeader.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            reject(request, response, HttpStatus.UNAUTHORIZED, "Bearer token must not be blank");
            return;
        }

        final JwtClaims claims;
        try {
            claims = jwtService.parseAccessToken(token);
        } catch (InvalidJwtTokenException ex) {
            reject(request, response, HttpStatus.UNAUTHORIZED, ex.getMessage());
            return;
        }

        UserEntity user = userRepository.findById(claims.userId()).orElse(null);
        if (user == null || PasswordMarkers.isDisabledPasswordHash(user.getPasswordHash())) {
            reject(request, response, HttpStatus.UNAUTHORIZED, "Authentication is invalid for this account");
            return;
        }
        if (!user.isActive()) {
            reject(request, response, HttpStatus.FORBIDDEN, "User account is inactive");
            return;
        }

        List<UserRoleEntity> activeRoles = userRoleRepository.findActiveUserRoles(user.getId(), clock.instant());
        AuthenticatedUserPrincipal principal = AuthenticatedUserPrincipal.from(user, activeRoles);

        UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                principal,
                null,
                principal.toAuthorities()
        );
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);

        filterChain.doFilter(request, response);
    }

    private void reject(
            HttpServletRequest request,
            HttpServletResponse response,
            HttpStatus status,
            String message
    ) throws IOException {
        SecurityContextHolder.clearContext();
        apiErrorResponseWriter.write(request, response, status, message);
    }
}
