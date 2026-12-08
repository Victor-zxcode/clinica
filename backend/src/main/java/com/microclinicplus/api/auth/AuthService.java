package com.microclinicplus.api.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

import com.warrenstrange.googleauth.GoogleAuthenticator;
import com.warrenstrange.googleauth.GoogleAuthenticatorKey;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final Duration ACCOUNT_LOCK_DURATION = Duration.ofMinutes(15);
    private static final Duration REFRESH_TOKEN_LIFETIME = Duration.ofHours(8);
    private static final String INVALID_CREDENTIALS = "E-mail, senha ou perfil inválidos.";

    private final UserAccountRepository users;
    private final RefreshTokenSessionRepository sessions;
    private final PasswordEncoder passwordEncoder;
    private final AccessTokenService accessTokens;
    private final TotpSecretCipher totpSecretCipher;
    private final GoogleAuthenticator authenticator;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();
    private final String dummyPasswordHash;

    public AuthService(
            UserAccountRepository users,
            RefreshTokenSessionRepository sessions,
            PasswordEncoder passwordEncoder,
            AccessTokenService accessTokens,
            TotpSecretCipher totpSecretCipher,
            Clock clock) {
        this.users = users;
        this.sessions = sessions;
        this.passwordEncoder = passwordEncoder;
        this.accessTokens = accessTokens;
        this.totpSecretCipher = totpSecretCipher;
        this.clock = clock;
        this.authenticator = new GoogleAuthenticator();
        this.dummyPasswordHash = passwordEncoder.encode(Base64.getEncoder().encodeToString(randomBytes()));
    }

    @Transactional(noRollbackFor = AuthException.class)
    public AuthSession login(LoginRequest request, String ipAddress, String userAgent) {
        Instant now = clock.instant();
        UserAccount user = users.findByEmailForUpdate(request.email().trim()).orElse(null);
        if (user == null) {
            passwordEncoder.matches(request.password(), dummyPasswordHash);
            throw invalidCredentials();
        }

        if (user.getBloqueadoAte() != null && user.getBloqueadoAte().isAfter(now)) {
            passwordEncoder.matches(request.password(), user.getSenhaHash());
            throw invalidCredentials();
        }

        boolean validPassword = passwordEncoder.matches(request.password(), user.getSenhaHash());
        if (!validPassword || !user.isAtivo() || user.getRole() != request.role()) {
            recordFailedLogin(user, now);
            throw invalidCredentials();
        }

        user.setTentativasLoginFalhas(0);
        user.setBloqueadoAte(null);

        if (user.getRole().requiresTwoFactor() || user.isExige2fa()) {
            if (!user.isExige2fa() || user.getSegredoTotp2fa() == null || user.getSegredoTotp2fa().isBlank()) {
                throw new AuthException(
                        HttpStatus.FORBIDDEN,
                        "A autenticação em duas etapas precisa ser configurada antes do acesso.");
            }
            return AuthSession.challenge(accessTokens.issueTwoFactorChallenge(user));
        }

        return createSession(user, ipAddress, userAgent);
    }

    @Transactional
    public AuthSession verifyTwoFactor(
            TwoFactorRequest request,
            String ipAddress,
            String userAgent) {
        Claims claims;
        try {
            claims = accessTokens.verifyTwoFactorChallenge(request.challengeToken());
        } catch (JwtException exception) {
            throw invalidCredentials();
        }

        UserAccount user = users.findByEmailForUpdate(claims.getSubject()).orElseThrow(this::invalidCredentials);
        if (!user.isAtivo()
                || !user.isExige2fa()
                || user.getSegredoTotp2fa() == null
                || !user.getRole().requiresTwoFactor()
                || !user.getRole().name().equals(claims.get("role", String.class))) {
            throw invalidCredentials();
        }

        int code = Integer.parseInt(request.code());
        String totpSecret;
        try {
            totpSecret = totpSecretCipher.decrypt(user.getSegredoTotp2fa());
        } catch (IllegalStateException exception) {
            throw invalidCredentials();
        }
        if (!authenticator.authorize(totpSecret, code)) {
            throw invalidCredentials();
        }

        return createSession(user, ipAddress, userAgent);
    }

    @Transactional(noRollbackFor = AuthException.class)
    public AuthSession refresh(String rawRefreshToken, String ipAddress, String userAgent) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw invalidCredentials();
        }

        RefreshTokenSession session = sessions.findByTokenHashForUpdate(hashToken(rawRefreshToken))
                .orElseThrow(this::invalidCredentials);
        Instant now = clock.instant();
        UserAccount user = session.getUsuario();
        if (session.isRevogado() || !session.getExpiraEm().isAfter(now) || !user.isAtivo()) {
            session.revogar();
            throw invalidCredentials();
        }

        session.revogar();
        return createSession(user, ipAddress, userAgent);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }

        sessions.findByTokenHashForUpdate(hashToken(rawRefreshToken))
                .ifPresent(RefreshTokenSession::revogar);
    }

    private AuthSession createSession(UserAccount user, String ipAddress, String userAgent) {
        String rawRefreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes());
        Instant expiresAt = clock.instant().plus(REFRESH_TOKEN_LIFETIME);
        RefreshTokenSession session = new RefreshTokenSession(
                user,
                hashToken(rawRefreshToken),
                truncate(userAgent, 255),
                truncate(ipAddress, 45),
                expiresAt);
        sessions.save(session);

        return new AuthSession(
                AuthResponse.authenticated(
                        accessTokens.issueAccessToken(user),
                        accessTokens.accessTokenLifetimeSeconds(),
                        user),
                rawRefreshToken);
    }

    private void recordFailedLogin(UserAccount user, Instant now) {
        int failedAttempts = user.getTentativasLoginFalhas() + 1;
        user.setTentativasLoginFalhas(failedAttempts);
        if (failedAttempts >= MAX_FAILED_ATTEMPTS) {
            user.setTentativasLoginFalhas(0);
            user.setBloqueadoAte(now.plus(ACCOUNT_LOCK_DURATION));
        }
    }

    private byte[] randomBytes() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return bytes;
    }

    private static String hashToken(String token) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime.", exception);
        }
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    private AuthException invalidCredentials() {
        return new AuthException(HttpStatus.UNAUTHORIZED, INVALID_CREDENTIALS);
    }

    public record AuthSession(AuthResponse response, String refreshToken) {
        static AuthSession challenge(String challengeToken) {
            return new AuthSession(AuthResponse.challenge(challengeToken), null);
        }
    }
}
