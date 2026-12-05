package com.microclinicplus.api.auth;

public record ProvisionedUserResponse(
        Long id,
        String name,
        String email,
        Role role,
        String totpSecret,
        String totpUri) {
}
