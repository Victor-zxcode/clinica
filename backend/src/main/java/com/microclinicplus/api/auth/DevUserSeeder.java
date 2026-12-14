package com.microclinicplus.api.auth;

import java.util.Locale;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "app.security.dev-user.enabled", havingValue = "true")
public class DevUserSeeder implements ApplicationRunner {

    private final UserAccountRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TotpSecretCipher totpSecretCipher;
    private final JdbcTemplate jdbcTemplate;
    private final String allowedEmail;
    private final String email;
    private final String name;
    private final String cpf;
    private final String password;
    private final String totpSecret;
    private final String crm;

    public DevUserSeeder(
            UserAccountRepository users,
            PasswordEncoder passwordEncoder,
            TotpSecretCipher totpSecretCipher,
            JdbcTemplate jdbcTemplate,
            @Value("${app.security.dev-allowed-email:dev@microclinic.com}") String allowedEmail,
            @Value("${app.security.dev-user.email:${app.security.dev-allowed-email:dev@microclinic.com}}") String email,
            @Value("${app.security.dev-user.name:Desenvolvedor de Testes}") String name,
            @Value("${app.security.dev-user.cpf:}") String cpf,
            @Value("${app.security.dev-user.password:}") String password,
            @Value("${app.security.dev-user.totp-secret:}") String totpSecret,
            @Value("${app.security.dev-user.crm:CRM/SP 999999}") String crm) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.totpSecretCipher = totpSecretCipher;
        this.jdbcTemplate = jdbcTemplate;
        this.allowedEmail = normalizeEmail(allowedEmail);
        this.email = normalizeEmail(email);
        this.name = name;
        this.cpf = cpf == null ? "" : cpf.replaceAll("\\D", "");
        this.password = password;
        this.totpSecret = totpSecret;
        this.crm = crm;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments arguments) {
        validateConfiguration();
        UserAccount user = users.findByEmailIgnoreCase(email).orElse(null);
        if (user == null) {
            if (users.existsByNormalizedCpf(cpf)) {
                throw new IllegalStateException("DEV_USER_CPF is already linked to another account.");
            }
            user = new UserAccount();
            user.setNome(name.trim());
            user.setEmail(email);
            user.setCpf(cpf);
            user.setSenhaHash(passwordEncoder.encode(password));
            user.setRole(Role.ROLE_DEV);
            user.setAtivo(true);
            user.setExige2fa(true);
            user.setSegredoTotp2fa(totpSecretCipher.encrypt(totpSecret));
            user = users.saveAndFlush(user);
        } else if (user.getRole() != Role.ROLE_DEV) {
            throw new IllegalStateException("The configured DEV_USER_EMAIL belongs to a non-DEV account.");
        } else if (!user.isExige2fa() || user.getSegredoTotp2fa() == null) {
            user.setExige2fa(true);
            user.setSegredoTotp2fa(totpSecretCipher.encrypt(totpSecret));
            user = users.saveAndFlush(user);
        }

        jdbcTemplate.update("""
                INSERT INTO tb_medicos (usuario_id, crm, especialidade, valor_consulta, percentual_repasse)
                VALUES (?, ?, 'Clínica Geral', 0, 70)
                ON CONFLICT (usuario_id) DO NOTHING
                """, user.getId(), crm.trim());
    }

    private void validateConfiguration() {
        if (allowedEmail.isBlank() || !email.equals(allowedEmail)) {
            throw new IllegalStateException("DEV_USER_EMAIL must match DEV_ALLOWED_EMAIL.");
        }
        if (name == null || name.isBlank() || name.length() > 150
                || cpf.length() != 11 || password == null || password.length() < 12
                || totpSecret == null || totpSecret.isBlank()
                || crm == null || crm.isBlank() || crm.length() > 20) {
            throw new IllegalStateException(
                    "DEV user seeding requires a name, 11-digit CPF, password (12+ characters), TOTP secret and CRM.");
        }
    }

    private static String normalizeEmail(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}