package com.microclinicplus.api.auth;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import javax.crypto.SecretKey;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class AccessTokenService {

    private static final Duration ACCESS_TOKEN_LIFETIME = Duration.ofMinutes(15);
    private static final Duration CHALLENGE_TOKEN_LIFETIME = Duration.ofMinutes(5);

    private final SecretKey signingKey;
    private final Clock clock;

    public AccessTokenService(
            @Value("${app.jwt.secret}") String secret,
            Clock clock) {
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.clock = clock;
    }

    public String issueAccessToken(UserAccount user) {
        return issue(user, "access", ACCESS_TOKEN_LIFETIME);
    }

    public String issueTwoFactorChallenge(UserAccount user) {
        return issue(user, "two_factor", CHALLENGE_TOKEN_LIFETIME);
    }

    public Claims verifyAccessToken(String token) {
        Claims claims = parse(token);
        if (!"access".equals(claims.get("type", String.class))) {
            throw new JwtException("Unexpected token type");
        }
        return claims;
    }

    public Claims verifyTwoFactorChallenge(String token) {
        Claims claims = parse(token);
        if (!"two_factor".equals(claims.get("type", String.class))) {
            throw new JwtException("Unexpected token type");
        }
        return claims;
    }

    public long accessTokenLifetimeSeconds() {
        return ACCESS_TOKEN_LIFETIME.toSeconds();
    }

    private String issue(UserAccount user, String type, Duration lifetime) {
        Instant now = clock.instant();
        return Jwts.builder()
                .subject(user.getEmail())
                .claim("role", user.getRole().name())
                .claim("name", user.getNome())
                .claim("type", type)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(lifetime)))
                .signWith(signingKey)
                .compact();
    }

    private Claims parse(String token) {
        return Jwts.parser()
                .verifyWith(signingKey)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
