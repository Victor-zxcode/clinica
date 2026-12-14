package com.microclinicplus.api.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.microclinicplus.api.auth.Role;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class SecurityRoleHierarchyTest {

    private final RoleHierarchy roleHierarchy = new SecurityConfig().roleHierarchy();

    @Test
    void devInheritsAllConfiguredRoles() {
        List<String> authorities = roleHierarchy.getReachableGrantedAuthorities(
                List.of(new SimpleGrantedAuthority("ROLE_DEV")))
                .stream()
                .map(GrantedAuthority::getAuthority)
                .toList();

        assertThat(authorities).contains(
                "ROLE_DEV", "ROLE_ADMIN", "ROLE_MEDICO", "ROLE_RECEPCAO", "ROLE_PACIENTE");
    }

    @Test
    void devRequiresTwoFactorAuthentication() {
        assertThat(Role.ROLE_DEV.requiresTwoFactor()).isTrue();
    }

    @Test
    void adminDoesNotInheritTheNewDevPermissions() {
        List<String> authorities = roleHierarchy.getReachableGrantedAuthorities(
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .stream()
                .map(GrantedAuthority::getAuthority)
                .toList();

        assertThat(authorities).contains("ROLE_ADMIN")
                .doesNotContain("ROLE_DEV", "ROLE_MEDICO", "ROLE_RECEPCAO", "ROLE_PACIENTE");
    }
}