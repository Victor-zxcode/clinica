package com.microclinicplus.api.auth;

public record AuthResponse(
        boolean requiresTwoFactor,
        String accessToken,
        String challengeToken,
        long expiresInSeconds,
        String role,
        String name) {

    public static AuthResponse challenge(String token) {
        return new AuthResponse(true, null, token, 0, null, null);
    }

    public static AuthResponse authenticated(String accessToken, long expiresInSeconds, UserAccount user) {
        return new AuthResponse(
                false,
                accessToken,
                null,
                expiresInSeconds,
                user.getRole().name(),
                user.getNome());
    }
}
