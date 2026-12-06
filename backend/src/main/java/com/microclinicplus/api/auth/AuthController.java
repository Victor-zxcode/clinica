package com.microclinicplus.api.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import java.time.Duration;
import java.util.Arrays;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private static final String REFRESH_COOKIE = "refresh_token";
    private static final String REFRESH_COOKIE_PATH = "/api/v1/auth";

    private final AuthService authService;
    private final boolean secureCookies;

    public AuthController(
            AuthService authService,
            @Value("${app.auth.secure-cookies:false}") boolean secureCookies,
            Environment environment) {
        boolean productionProfile = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(profile -> profile.equals("prod") || profile.equals("production"));
        if (productionProfile && !secureCookies) {
            throw new IllegalStateException(
                    "SECURE_COOKIES=true is required when the prod or production profile is active.");
        }
        this.authService = authService;
        this.secureCookies = secureCookies;
    }

    @GetMapping("/csrf")
    ResponseEntity<Void> csrf(CsrfToken csrfToken) {
        csrfToken.getToken();
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/login")
    AuthResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest servletRequest,
            HttpServletResponse response) {
        AuthService.AuthSession session = authService.login(
                request,
                servletRequest.getRemoteAddr(),
                servletRequest.getHeader(HttpHeaders.USER_AGENT));
        addRefreshCookie(response, session.refreshToken());
        return session.response();
    }

    @PostMapping("/2fa/verify")
    AuthResponse verifyTwoFactor(@Valid @RequestBody TwoFactorRequest request,
            HttpServletRequest servletRequest, HttpServletResponse response) {
        AuthService.AuthSession session = authService.verifyTwoFactor(
                request,
                servletRequest.getRemoteAddr(),
                servletRequest.getHeader(HttpHeaders.USER_AGENT));
        addRefreshCookie(response, session.refreshToken());
        return session.response();
    }

    @PostMapping("/refresh")
    AuthResponse refresh(
            @org.springframework.web.bind.annotation.CookieValue(name = REFRESH_COOKIE, required = false)
                    String refreshToken,
            HttpServletRequest servletRequest,
            HttpServletResponse response) {
        AuthService.AuthSession session = authService.refresh(
                refreshToken,
                servletRequest.getRemoteAddr(),
                servletRequest.getHeader(HttpHeaders.USER_AGENT));
        addRefreshCookie(response, session.refreshToken());
        return session.response();
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(
            @org.springframework.web.bind.annotation.CookieValue(name = REFRESH_COOKIE, required = false)
                    String refreshToken,
            HttpServletResponse response) {
        authService.logout(refreshToken);
        clearRefreshCookie(response);
        return ResponseEntity.noContent().build();
    }

    private void addRefreshCookie(HttpServletResponse response, String refreshToken) {
        if (refreshToken == null) {
            return;
        }

        ResponseCookie cookie = ResponseCookie.from(REFRESH_COOKIE, refreshToken)
                .httpOnly(true)
                .secure(secureCookies)
                .sameSite("Strict")
                .path(REFRESH_COOKIE_PATH)
                .maxAge(Duration.ofHours(8))
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private void clearRefreshCookie(HttpServletResponse response) {
        ResponseCookie cookie = ResponseCookie.from(REFRESH_COOKIE, "")
                .httpOnly(true)
                .secure(secureCookies)
                .sameSite("Strict")
                .path(REFRESH_COOKIE_PATH)
                .maxAge(Duration.ZERO)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
