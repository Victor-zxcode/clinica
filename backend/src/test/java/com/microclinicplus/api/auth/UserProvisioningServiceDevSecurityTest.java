package com.microclinicplus.api.auth;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.microclinicplus.api.patient.PatientRepository;

class UserProvisioningServiceDevSecurityTest {

    @Test
    void rejectsDevRoleForAnEmailOutsideTheAllowlist() {
        UserProvisioningService service = new UserProvisioningService(
                mock(UserAccountRepository.class),
                mock(PasswordEncoder.class),
                mock(JdbcTemplate.class),
                mock(PatientRepository.class),
                mock(TotpSecretCipher.class),
                "",
                "dev@microclinic.com");
        ProvisionUserRequest request = new ProvisionUserRequest(
                "Intruso", "intruso@example.test", "12345678901", "senha-segura-123", Role.ROLE_DEV);

        assertThatThrownBy(() -> service.provisionUser(request))
                .isInstanceOf(AuthException.class)
                .hasMessageContaining("restrita ao e-mail de desenvolvimento");
    }
}