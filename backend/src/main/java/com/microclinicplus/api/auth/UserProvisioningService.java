package com.microclinicplus.api.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import com.warrenstrange.googleauth.GoogleAuthenticator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriUtils;
import com.microclinicplus.api.patient.Patient;
import com.microclinicplus.api.patient.PatientRepository;

@Service
public class UserProvisioningService {

    private static final String TOTP_ISSUER = "Micro-ClinicPlus";

    private final UserAccountRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;
    private final PatientRepository patients;
    private final TotpSecretCipher totpSecretCipher;
    private final GoogleAuthenticator authenticator = new GoogleAuthenticator();
    private final byte[] bootstrapTokenHash;
    private final String allowedDevEmail;

    public UserProvisioningService(
            UserAccountRepository users,
            PasswordEncoder passwordEncoder,
            JdbcTemplate jdbcTemplate,
            PatientRepository patients,
            TotpSecretCipher totpSecretCipher,
            @Value("${app.auth.bootstrap-token:}") String bootstrapToken,
            @Value("${app.security.dev-allowed-email:dev@microclinic.com}") String allowedDevEmail) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
        this.patients = patients;
        this.totpSecretCipher = totpSecretCipher;
        if (bootstrapToken != null && !bootstrapToken.isBlank() && bootstrapToken.length() < 32) {
            throw new IllegalStateException("BOOTSTRAP_TOKEN must contain at least 32 characters.");
        }
        this.bootstrapTokenHash = sha256(bootstrapToken);
        this.allowedDevEmail = allowedDevEmail.trim().toLowerCase(java.util.Locale.ROOT);
    }

    @Transactional
    public ProvisionedUserResponse bootstrapAdmin(BootstrapAdminRequest request, String suppliedToken) {
        if (bootstrapTokenHash == null) {
            throw new AuthException(HttpStatus.NOT_FOUND, "O provisionamento inicial não está habilitado.");
        }
        if (!matchesBootstrapToken(suppliedToken)) {
            throw new AuthException(HttpStatus.FORBIDDEN, "Token de provisionamento inválido.");
        }

        Boolean alreadyBootstrapped = jdbcTemplate.queryForObject(
                "SELECT concluido FROM tb_admin_bootstrap WHERE id = 1 FOR UPDATE",
                Boolean.class);
        if (Boolean.TRUE.equals(alreadyBootstrapped) || users.existsByRole(Role.ROLE_ADMIN)) {
            throw new AuthException(HttpStatus.CONFLICT, "O administrador inicial já foi provisionado.");
        }

        UserAccount admin = createUser(
                request.name(),
                request.email(),
                request.cpf(),
                request.password(),
                Role.ROLE_ADMIN);
        jdbcTemplate.update("UPDATE tb_admin_bootstrap SET concluido = TRUE WHERE id = 1");
        return response(admin);
    }

    @Transactional
    public ProvisionedUserResponse provisionUser(ProvisionUserRequest request) {
        if (request.role() == Role.ROLE_DEV
                && !request.email().trim().equalsIgnoreCase(allowedDevEmail)) {
            throw new AuthException(
                    HttpStatus.FORBIDDEN,
                    "A atribuição da ROLE_DEV é restrita ao e-mail de desenvolvimento configurado.");
        }
        UserAccount user = createUser(
                request.name(),
                request.email(),
                request.cpf(),
                request.password(),
                request.role());
        return response(user);
    }

    private UserAccount createUser(String name, String email, String cpf, String password, Role role) {
        String normalizedEmail = email.trim().toLowerCase(java.util.Locale.ROOT);
        String normalizedCpf = cpf.replaceAll("\\D", "");
        if (users.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new AuthException(HttpStatus.CONFLICT, "Já existe uma conta com este e-mail.");
        }
        if (users.existsByNormalizedCpf(normalizedCpf)) {
            throw new AuthException(HttpStatus.CONFLICT, "Já existe uma conta com este CPF.");
        }
        Patient linkedPatient = patients.findByNormalizedCpf(normalizedCpf).orElse(null);
        if (role == Role.ROLE_PACIENTE) {
            if (linkedPatient == null || !linkedPatient.isAtivo()) {
                throw new AuthException(HttpStatus.BAD_REQUEST, "O CPF precisa corresponder a um paciente ativo.");
            }
        } else if (linkedPatient != null) {
            throw new AuthException(HttpStatus.CONFLICT, "Este CPF já pertence a um paciente.");
        }

        UserAccount user = new UserAccount();
        user.setNome(name.trim());
        user.setEmail(normalizedEmail);
        user.setCpf(normalizedCpf);
        user.setSenhaHash(passwordEncoder.encode(password));
        user.setRole(role);
        if (role == Role.ROLE_PACIENTE) {
            user.setPaciente(linkedPatient);
        }
        user.setAtivo(true);
        user.setExige2fa(role.requiresTwoFactor());
        if (role.requiresTwoFactor()) {
            user.setSegredoTotp2fa(totpSecretCipher.encrypt(authenticator.createCredentials().getKey()));
        }
        return users.save(user);
    }

    private ProvisionedUserResponse response(UserAccount user) {
        String secret = totpSecretCipher.decrypt(user.getSegredoTotp2fa());
        String uri = secret == null ? null : "otpauth://totp/"
                + UriUtils.encodePathSegment(TOTP_ISSUER + ":" + user.getEmail(), StandardCharsets.UTF_8)
                + "?secret=" + secret
                + "&issuer=" + UriUtils.encodeQueryParam(TOTP_ISSUER, StandardCharsets.UTF_8)
                + "&algorithm=SHA1&digits=6&period=30";
        return new ProvisionedUserResponse(
                user.getId(),
                user.getNome(),
                user.getEmail(),
                user.getRole(),
                secret,
                uri);
    }

    private boolean matchesBootstrapToken(String suppliedToken) {
        if (suppliedToken == null || suppliedToken.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(bootstrapTokenHash, sha256(suppliedToken));
    }

    private static byte[] sha256(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime.", exception);
        }
    }
}
