package ru.handoff.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import ru.handoff.config.JwtProperties;
import ru.handoff.exception.InvalidJwtTokenException;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.Objects;
import java.util.UUID;

/**
 * Service for issuing and validating HMAC-SHA256 JWT access and refresh tokens.
 * Never logs raw tokens, headers, or signing keys.
 */
@Service
public class JwtService {

    private static final String CLAIM_EMAIL = "email";
    private static final String CLAIM_TOKEN_TYPE = "tokenType";

    private final JwtProperties jwtProperties;
    private final SecretKey signingKey;
    private final Clock clock;

    @Autowired
    public JwtService(JwtProperties jwtProperties) {
        this(jwtProperties, Clock.systemUTC());
    }

    JwtService(JwtProperties jwtProperties, Clock clock) {
        this.jwtProperties = Objects.requireNonNull(jwtProperties, "jwtProperties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.signingKey = Keys.hmacShaKeyFor(jwtProperties.resolveSigningKeyBytes());
    }

    public String generateAccessToken(Long userId, String email) {
        return generateToken(userId, email, JwtTokenType.ACCESS, jwtProperties.getAccessExpirationSeconds()).token();
    }

    public String generateRefreshToken(Long userId, String email) {
        return issueRefreshToken(userId, email).token();
    }

    public IssuedJwtToken issueRefreshToken(Long userId, String email) {
        return generateToken(userId, email, JwtTokenType.REFRESH, jwtProperties.getRefreshExpirationSeconds());
    }

    public JwtClaims parseAccessToken(String token) {
        return parseAndValidate(token, JwtTokenType.ACCESS);
    }

    public JwtClaims parseRefreshToken(String token) {
        return parseAndValidate(token, JwtTokenType.REFRESH);
    }

    public JwtClaims parseAndValidate(String token, JwtTokenType expectedType) {
        Objects.requireNonNull(expectedType, "expectedType must not be null");
        if (token == null || token.isBlank()) {
            throw new InvalidJwtTokenException("JWT token must not be blank");
        }

        try {
            Jws<Claims> jws = Jwts.parser()
                    .verifyWith(signingKey)
                    .clock(() -> Date.from(clock.instant()))
                    .build()
                    .parseSignedClaims(token);

            if (!Jwts.SIG.HS256.getId().equals(jws.getHeader().getAlgorithm())) {
                throw new InvalidJwtTokenException("Unexpected JWT signing algorithm");
            }

            Claims claims = jws.getPayload();
            String rawType = claims.get(CLAIM_TOKEN_TYPE, String.class);
            if (!expectedType.name().equals(rawType)) {
                throw new InvalidJwtTokenException("Unexpected JWT token type");
            }

            Long userId = parseUserId(claims.getSubject());
            String email = claims.get(CLAIM_EMAIL, String.class);
            if (email == null || email.isBlank()) {
                throw new InvalidJwtTokenException("JWT email claim is missing");
            }

            String tokenId = claims.getId();
            if (tokenId == null || tokenId.isBlank()) {
                throw new InvalidJwtTokenException("JWT jti claim is missing");
            }

            Date issuedAt = claims.getIssuedAt();
            Date expiration = claims.getExpiration();
            if (issuedAt == null || expiration == null) {
                throw new InvalidJwtTokenException("JWT timestamps are missing");
            }

            return new JwtClaims(
                    userId,
                    email,
                    expectedType,
                    tokenId,
                    issuedAt.toInstant(),
                    expiration.toInstant()
            );
        } catch (InvalidJwtTokenException ex) {
            throw ex;
        } catch (JwtException | IllegalArgumentException ex) {
            throw new InvalidJwtTokenException("Invalid or expired JWT token", ex);
        }
    }

    public long getAccessExpirationSeconds() {
        return jwtProperties.getAccessExpirationSeconds();
    }

    private IssuedJwtToken generateToken(Long userId, String email, JwtTokenType tokenType, long ttlSeconds) {
        if (userId == null) {
            throw new IllegalArgumentException("userId must not be null");
        }
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("email must not be blank");
        }

        String tokenId = UUID.randomUUID().toString();
        Instant now = clock.instant();
        Instant expiresAt = now.plusSeconds(ttlSeconds);

        String token = Jwts.builder()
                .id(tokenId)
                .subject(String.valueOf(userId))
                .claim(CLAIM_EMAIL, email)
                .claim(CLAIM_TOKEN_TYPE, tokenType.name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
        return new IssuedJwtToken(token, tokenId, now, expiresAt);
    }

    public record IssuedJwtToken(String token, String tokenId, Instant issuedAt, Instant expiresAt) {
        @Override
        public String toString() {
            return "IssuedJwtToken[token=***"
                    + ", tokenId=" + tokenId
                    + ", issuedAt=" + issuedAt
                    + ", expiresAt=" + expiresAt + "]";
        }
    }

    private static Long parseUserId(String subject) {
        if (subject == null || subject.isBlank()) {
            throw new InvalidJwtTokenException("JWT subject is missing");
        }
        try {
            return Long.parseLong(subject);
        } catch (NumberFormatException ex) {
            throw new InvalidJwtTokenException("JWT subject is not a valid user id", ex);
        }
    }
}
