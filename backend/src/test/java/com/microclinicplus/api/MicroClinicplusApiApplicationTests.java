package com.microclinicplus.api;

import com.microclinicplus.api.auth.RefreshTokenSessionRepository;
import com.microclinicplus.api.auth.Role;
import com.microclinicplus.api.auth.UserAccount;
import com.microclinicplus.api.auth.UserAccountRepository;
import com.microclinicplus.api.patient.PatientAudit;
import com.microclinicplus.api.patient.PatientAuditRepository;
import com.warrenstrange.googleauth.GoogleAuthenticator;

import jakarta.servlet.http.Cookie;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"app.auth.bootstrap-token=test-bootstrap-token-that-is-at-least-thirty-two-characters",
		"app.jwt.secret=test-signing-secret-that-is-long-enough-for-tests",
		"app.medical-data.key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
})
@AutoConfigureMockMvc
class MicroClinicplusApiApplicationTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserAccountRepository users;

	@Autowired
	private RefreshTokenSessionRepository sessions;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private StringRedisTemplate redis;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private PatientAuditRepository patientAudits;

	@BeforeEach
	void resetTestData() {
		jdbcTemplate.execute("TRUNCATE TABLE tb_medicos, tb_auditoria_lgpd, tb_pacientes RESTART IDENTITY CASCADE");
		sessions.deleteAll();
		users.deleteAll();
		jdbcTemplate.update("UPDATE tb_admin_bootstrap SET concluido = FALSE WHERE id = 1");
		redis.getConnectionFactory().getConnection().serverCommands().flushDb();
	}

	@Test
	void contextLoads() {
	}

	@Test
	void actuatorHealthIsPublic() throws Exception {
		mockMvc.perform(get("/actuator/health"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UP"));
	}

	@Test
	void loginIssuesShortLivedAccessTokenAndHttpOnlyRefreshCookie() throws Exception {
		createUser(Role.ROLE_RECEPCAO, false);

		mockMvc.perform(post("/api/v1/auth/login")
						.with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content(loginBody("ROLE_RECEPCAO")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.requiresTwoFactor").value(false))
				.andExpect(jsonPath("$.accessToken").isNotEmpty())
				.andExpect(jsonPath("$.expiresInSeconds").value(900))
				.andExpect(jsonPath("$.role").value("ROLE_RECEPCAO"))
				.andExpect(cookie().exists("refresh_token"))
				.andExpect(header().string("Set-Cookie",
						org.hamcrest.Matchers.allOf(
								org.hamcrest.Matchers.containsString("HttpOnly"),
								org.hamcrest.Matchers.containsString("SameSite=Strict"))));
	}

	@Test
	@org.springframework.test.annotation.DirtiesContext(
			methodMode = org.springframework.test.annotation.DirtiesContext.MethodMode.BEFORE_METHOD)
	void csrfCookieAndTokenCanBeUsedToAuthenticate() throws Exception {
		createUser(Role.ROLE_RECEPCAO, false);

		var csrfResponse = mockMvc.perform(get("/api/v1/auth/csrf"))
				.andExpect(status().isNoContent())
				.andExpect(cookie().exists("XSRF-TOKEN"))
				.andReturn()
				.getResponse();
		org.assertj.core.api.Assertions.assertThat(csrfResponse.getCookie("XSRF-TOKEN").getAttribute("SameSite"))
				.isEqualTo("Strict");
		String csrfToken = csrfResponse.getCookie("XSRF-TOKEN").getValue();

		mockMvc.perform(post("/api/v1/auth/login")
						.cookie(csrfResponse.getCookie("XSRF-TOKEN"))
						.header("X-XSRF-TOKEN", csrfToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content(loginBody("ROLE_RECEPCAO")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.accessToken").isNotEmpty());
	}

	@Test
	void csrfFailuresReturnAnActionableProblemDetail() throws Exception {
		mockMvc.perform(post("/api/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(loginBody("ROLE_ADMIN")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.detail").value(
						"Token CSRF ausente ou inválido. Atualize a página e tente novamente."));
	}

	@Test
	void corsAllowsBothLocalFrontendHostnames() throws Exception {
		for (String origin : new String[] {"http://localhost:5173", "http://127.0.0.1:5173"}) {
			mockMvc.perform(get("/api/v1/auth/csrf").header("Origin", origin))
					.andExpect(status().isNoContent())
					.andExpect(header().string("Access-Control-Allow-Origin", origin));
		}
	}

	@Test
	void loginUsesGenericMessageForUnknownEmailAndWrongPassword() throws Exception {
		createUser(Role.ROLE_RECEPCAO, false);

		mockMvc.perform(post("/api/v1/auth/login")
						.with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"email":"unknown@example.test","password":"incorrect","role":"ROLE_RECEPCAO"}
								"""))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.detail").value("E-mail, senha ou perfil inválidos."));

		mockMvc.perform(post("/api/v1/auth/login")
						.with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"email":"doctor@example.test","password":"incorrect","role":"ROLE_RECEPCAO"}
								"""))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.detail").value("E-mail, senha ou perfil inválidos."));
	}

	@Test
	void fifthInvalidPasswordTemporarilyLocksTheAccount() throws Exception {
		createUser(Role.ROLE_RECEPCAO, false);

		for (int attempt = 0; attempt < 5; attempt++) {
			mockMvc.perform(post("/api/v1/auth/login")
							.with(csrf())
							.contentType(MediaType.APPLICATION_JSON)
							.content("""
									{"email":"doctor@example.test","password":"incorrect","role":"ROLE_RECEPCAO"}
									"""))
					.andExpect(status().isUnauthorized());
		}

		UserAccount lockedUser = users.findAll().getFirst();
		org.assertj.core.api.Assertions.assertThat(lockedUser.getBloqueadoAte())
				.isAfter(Instant.now());
	}

	@Test
	void loginRateLimitRejectsTheSixthRequestWithinFifteenMinutes() throws Exception {
		for (int attempt = 0; attempt < 5; attempt++) {
			mockMvc.perform(post("/api/v1/auth/login")
							.with(csrf())
							.contentType(MediaType.APPLICATION_JSON)
							.content("""
									{"email":"unknown@example.test","password":"incorrect","role":"ROLE_RECEPCAO"}
									"""))
					.andExpect(status().isUnauthorized());
		}

		var rateLimitKeys = redis.keys("auth:rate:*");
		org.assertj.core.api.Assertions.assertThat(rateLimitKeys)
				.hasSize(1);
		org.assertj.core.api.Assertions.assertThat(redis.opsForValue().get(rateLimitKeys.iterator().next()))
				.isEqualTo("5");

		mockMvc.perform(post("/api/v1/auth/login")
						.with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"email":"unknown@example.test","password":"incorrect","role":"ROLE_RECEPCAO"}
								"""))
				.andExpect(status().isTooManyRequests())
				.andExpect(header().exists("Retry-After"));
	}

	@Test
	void administratorMustCompleteTwoFactorBeforeReceivingAnAccessToken() throws Exception {
		UserAccount admin = createUser(Role.ROLE_ADMIN, true);
		var credentials = new GoogleAuthenticator().createCredentials();
		admin.setSegredoTotp2fa(credentials.getKey());
		users.save(admin);

		String challenge = mockMvc.perform(post("/api/v1/auth/login")
						.with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content(loginBody("ROLE_ADMIN")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.requiresTwoFactor").value(true))
				.andExpect(jsonPath("$.accessToken").doesNotExist())
				.andReturn()
				.getResponse()
				.getContentAsString();

		String challengeToken = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
				.readTree(challenge)
				.get("challengeToken")
				.asText();
		String code = Integer.toString(new GoogleAuthenticator().getTotpPassword(credentials.getKey()));
		code = "0".repeat(6 - code.length()) + code;

		mockMvc.perform(post("/api/v1/auth/2fa/verify")
						.with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"challengeToken":"%s","code":"%s"}
								""".formatted(challengeToken, code)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.requiresTwoFactor").value(false))
				.andExpect(jsonPath("$.accessToken").isNotEmpty())
				.andExpect(cookie().exists("refresh_token"));
	}

	@Test
	void bootstrapCreatesAdminAndAdminCanProvisionMfaProtectedAccounts() throws Exception {
		String bootstrapBody = """
				{"name":"Admin Inicial","email":"admin@example.test","cpf":"123.456.789-00","password":"senha-inicial-segura-123"}
				""";
		String bootstrapResponse = mockMvc.perform(post("/api/v1/bootstrap/admin")
						.with(csrf())
						.header("X-Bootstrap-Token",
								"test-bootstrap-token-that-is-at-least-thirty-two-characters")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bootstrapBody))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.role").value("ROLE_ADMIN"))
				.andExpect(jsonPath("$.totpSecret").isNotEmpty())
				.andExpect(jsonPath("$.totpUri").value(org.hamcrest.Matchers.startsWith("otpauth://totp/")))
				.andReturn()
				.getResponse()
				.getContentAsString();
		var json = com.fasterxml.jackson.databind.json.JsonMapper.builder().build().readTree(bootstrapResponse);
		String totpSecret = json.get("totpSecret").asText();

		mockMvc.perform(post("/api/v1/bootstrap/admin")
						.with(csrf())
						.header("X-Bootstrap-Token",
								"test-bootstrap-token-that-is-at-least-thirty-two-characters")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bootstrapBody))
				.andExpect(status().isConflict());

		String loginResponse = mockMvc.perform(post("/api/v1/auth/login")
						.with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"email":"admin@example.test","password":"senha-inicial-segura-123","role":"ROLE_ADMIN"}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.requiresTwoFactor").value(true))
				.andReturn()
				.getResponse()
				.getContentAsString();
		String challengeToken = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
				.readTree(loginResponse).get("challengeToken").asText();
		String code = Integer.toString(new GoogleAuthenticator().getTotpPassword(totpSecret));
		code = "0".repeat(6 - code.length()) + code;
		String accessToken = mockMvc.perform(post("/api/v1/auth/2fa/verify")
						.with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"challengeToken":"%s","code":"%s"}
								""".formatted(challengeToken, code)))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();
		String bearer = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
				.readTree(accessToken).get("accessToken").asText();

		mockMvc.perform(post("/api/v1/admin/users")
						.with(csrf())
						.header("Authorization", "Bearer " + bearer)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"Médica Teste","email":"medica@example.test","cpf":"987.654.321-00","password":"senha-medica-segura-123","role":"ROLE_MEDICO"}
								"""))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.role").value("ROLE_MEDICO"))
				.andExpect(jsonPath("$.totpSecret").isNotEmpty())
				.andExpect(jsonPath("$.totpUri").value(org.hamcrest.Matchers.startsWith("otpauth://totp/")));

		mockMvc.perform(post("/api/v1/admin/users")
						.with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"Outra Pessoa","email":"other@example.test","cpf":"111.222.333-44","password":"outra-senha-segura-123","role":"ROLE_RECEPCAO"}
								"""))
				.andExpect(status().isUnauthorized());

		createUser(Role.ROLE_RECEPCAO, false, "321.654.987-00");
		String receptionistLogin = mockMvc.perform(post("/api/v1/auth/login")
						.with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content(loginBody("ROLE_RECEPCAO")))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();
		String receptionistToken = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
				.readTree(receptionistLogin).get("accessToken").asText();
		mockMvc.perform(post("/api/v1/admin/users")
						.with(csrf())
						.header("Authorization", "Bearer " + receptionistToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"Outra Pessoa","email":"other@example.test","cpf":"111.222.333-44","password":"outra-senha-segura-123","role":"ROLE_RECEPCAO"}
								"""))
				.andExpect(status().isForbidden());
	}

	@Test
	void refreshRotatesHttpOnlyCookieAndOldTokenCannotBeReused() throws Exception {
		createUser(Role.ROLE_RECEPCAO, false);

		String setCookie = mockMvc.perform(post("/api/v1/auth/login")
						.with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content(loginBody("ROLE_RECEPCAO")))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getHeader("Set-Cookie");
		String refreshToken = setCookie.substring(
				"refresh_token=".length(),
				setCookie.indexOf(';'));

		String rotatedCookie = mockMvc.perform(post("/api/v1/auth/refresh")
						.with(csrf())
						.cookie(new Cookie("refresh_token", refreshToken)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.accessToken").isNotEmpty())
				.andReturn()
				.getResponse()
				.getHeader("Set-Cookie");
		org.assertj.core.api.Assertions.assertThat(rotatedCookie)
				.isNotEqualTo(setCookie);

		mockMvc.perform(post("/api/v1/auth/refresh")
						.with(csrf())
						.cookie(new Cookie("refresh_token", refreshToken)))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void authenticatedEndpointsRejectRequestsWithoutAnAccessToken() throws Exception {
		mockMvc.perform(get("/api/v1/protected-resource"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void receptionistCanCreatePatientAndRegisterConsentAndAudit() throws Exception {
		createActor("reception@example.test", "111.222.333-44", Role.ROLE_RECEPCAO);

		mockMvc.perform(post("/api/v1/pacientes")
						.with(csrf())
						.with(user("reception@example.test")
								.authorities(new SimpleGrantedAuthority(Role.ROLE_RECEPCAO.name())))
						.with(request -> {
							request.setRemoteAddr("203.0.113.17");
							return request;
						})
						.contentType(MediaType.APPLICATION_JSON)
						.content(patientBody("529.982.247-25", "1990-05-12", true, null, null)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.nome").value("Paciente Teste"))
				.andExpect(jsonPath("$.cpf").value("529.982.247-25"))
				.andExpect(jsonPath("$.endereco.logradouro").value("Rua das Flores"))
				.andExpect(jsonPath("$.endereco.cep").value("01310100"))
				.andExpect(jsonPath("$.termoLgpdAceito").value(true))
				.andExpect(jsonPath("$.dataAceiteLgpd").isNotEmpty())
				.andExpect(jsonPath("$.ipAceiteLgpd").value("203.0.113.17"));

		org.assertj.core.api.Assertions.assertThat(patientAudits.findAll())
				.extracting("acao")
				.containsExactlyInAnyOrder("PACIENTE_CRIADO", "CONSENTIMENTO_LGPD_REGISTRADO");
		org.assertj.core.api.Assertions.assertThat(patientAudits.findAll())
				.allSatisfy(audit -> org.assertj.core.api.Assertions.assertThat(audit.getDetalhes()).isNull());

		mockMvc.perform(post("/api/v1/pacientes")
						.with(csrf())
						.with(user("reception@example.test")
								.authorities(new SimpleGrantedAuthority(Role.ROLE_RECEPCAO.name())))
						.contentType(MediaType.APPLICATION_JSON)
						.content(patientBody("52998224725", "1990-05-12", false, null, null)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409));
	}

	@Test
	void minorsRequireAValidLegalGuardianAndPatientsNeedValidCpf() throws Exception {
		createActor("reception@example.test", "111.222.333-44", Role.ROLE_RECEPCAO);
		var receptionist = user("reception@example.test")
				.authorities(new SimpleGrantedAuthority(Role.ROLE_RECEPCAO.name()));

		mockMvc.perform(post("/api/v1/pacientes")
						.with(csrf())
						.with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content(patientBody("529.982.247-25", "2015-05-12", true, null, null)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value(
						"Pacientes menores de 18 anos precisam dos dados do responsável legal."));

		mockMvc.perform(post("/api/v1/pacientes")
						.with(csrf())
						.with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content(patientBody("111.111.111-11", "2015-05-12", true, "Responsável Teste",
								"935.411.347-80")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value("O CPF informado é inválido."));

		mockMvc.perform(post("/api/v1/pacientes")
						.with(csrf())
						.with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content(patientBody("529.982.247-25", "2015-05-12", false, "Responsável Teste",
								"935.411.347-80")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.responsavelLegalNome").value("Responsável Teste"))
				.andExpect(jsonPath("$.responsavelLegalCpf").value("935.411.347-80"))
				.andExpect(jsonPath("$.termoLgpdAceito").value(false));
	}

	@Test
	void doctorsCanReadPatientsButCannotModifyThemAndPatientsCannotReadTheClinicDirectory()
			throws Exception {
		createActor("reception@example.test", "111.222.333-44", Role.ROLE_RECEPCAO);
		createActor("doctor@example.test", "222.333.444-55", Role.ROLE_MEDICO);
		createActor("patient@example.test", "333.444.555-66", Role.ROLE_PACIENTE);

		String created = mockMvc.perform(post("/api/v1/pacientes")
						.with(csrf())
						.with(user("reception@example.test")
								.authorities(new SimpleGrantedAuthority(Role.ROLE_RECEPCAO.name())))
						.contentType(MediaType.APPLICATION_JSON)
						.content(patientBody("529.982.247-25", "1990-05-12", false, null, null)))
				.andExpect(status().isCreated())
				.andReturn()
				.getResponse()
				.getContentAsString();
		long patientId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
				.readTree(created).get("id").asLong();

		mockMvc.perform(get("/api/v1/pacientes/{patientId}", patientId)
						.with(user("doctor@example.test")
								.authorities(new SimpleGrantedAuthority(Role.ROLE_MEDICO.name()))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(patientId));

		mockMvc.perform(post("/api/v1/pacientes")
						.with(csrf())
						.with(user("doctor@example.test")
								.authorities(new SimpleGrantedAuthority(Role.ROLE_MEDICO.name())))
						.contentType(MediaType.APPLICATION_JSON)
						.content(patientBody("935.411.347-80", "1985-01-10", false, null, null)))
				.andExpect(status().isForbidden());

		mockMvc.perform(get("/api/v1/pacientes")
						.with(user("patient@example.test")
								.authorities(new SimpleGrantedAuthority(Role.ROLE_PACIENTE.name()))))
				.andExpect(status().isForbidden());

		org.assertj.core.api.Assertions.assertThat(patientAudits.findAll())
				.extracting("acao")
				.contains("PACIENTE_ACESSADO");
	}

	@Test
	void patientConsentCanBeRegisteredAndRecordsCanBeUpdatedAndSoftDeleted() throws Exception {
		createActor("reception@example.test", "111.222.333-44", Role.ROLE_RECEPCAO);
		var receptionist = user("reception@example.test")
				.authorities(new SimpleGrantedAuthority(Role.ROLE_RECEPCAO.name()));

		String created = mockMvc.perform(post("/api/v1/pacientes")
						.with(csrf())
						.with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content(patientBody("529.982.247-25", "1990-05-12", false, null, null)))
				.andExpect(status().isCreated())
				.andReturn()
				.getResponse()
				.getContentAsString();
		long patientId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
				.readTree(created).get("id").asLong();

		mockMvc.perform(post("/api/v1/pacientes/{patientId}/consentimento", patientId)
						.with(csrf())
						.with(receptionist)
						.with(request -> {
							request.setRemoteAddr("203.0.113.18");
							return request;
						})
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"aceito":true}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.termoLgpdAceito").value(true))
				.andExpect(jsonPath("$.ipAceiteLgpd").value("203.0.113.18"));

		mockMvc.perform(put("/api/v1/pacientes/{patientId}", patientId)
						.with(csrf())
						.with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content(patientUpdateBody("529.982.247-25", "1990-05-12", null, null)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.termoLgpdAceito").value(true))
				.andExpect(jsonPath("$.nome").value("Paciente Teste"));

		mockMvc.perform(delete("/api/v1/pacientes/{patientId}", patientId)
						.with(csrf())
						.with(receptionist))
				.andExpect(status().isNoContent());
		mockMvc.perform(get("/api/v1/pacientes/{patientId}", patientId)
						.with(receptionist))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.ativo").value(false));

		org.assertj.core.api.Assertions.assertThat(patientAudits.findAll())
				.extracting("acao")
				.contains("PACIENTE_CRIADO", "CONSENTIMENTO_LGPD_REGISTRADO",
						"PACIENTE_ATUALIZADO", "PACIENTE_INATIVADO", "PACIENTE_ACESSADO");
	}

	@Test
	void onlyAdministratorsCanReadPatientAuditAndDatabasePreventsChangingAuditRows() throws Exception {
		createActor("admin@example.test", "111.222.333-44", Role.ROLE_ADMIN);
		createActor("reception@example.test", "222.333.444-55", Role.ROLE_RECEPCAO);
		createActor("doctor@example.test", "333.444.555-66", Role.ROLE_MEDICO);

		mockMvc.perform(post("/api/v1/pacientes")
						.with(csrf())
						.with(user("reception@example.test")
								.authorities(new SimpleGrantedAuthority(Role.ROLE_RECEPCAO.name())))
						.contentType(MediaType.APPLICATION_JSON)
						.content(patientBody("529.982.247-25", "1990-05-12", true, null, null)))
				.andExpect(status().isCreated());

		mockMvc.perform(get("/api/v1/auditoria/pacientes")
						.with(user("admin@example.test")
								.authorities(new SimpleGrantedAuthority(Role.ROLE_ADMIN.name()))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(2));

		for (Role role : new Role[] {Role.ROLE_MEDICO, Role.ROLE_RECEPCAO}) {
			String email = role == Role.ROLE_MEDICO ? "doctor@example.test" : "reception@example.test";
			mockMvc.perform(get("/api/v1/auditoria/pacientes")
							.with(user(email).authorities(new SimpleGrantedAuthority(role.name()))))
					.andExpect(status().isForbidden());
		}

		PatientAudit audit = patientAudits.findAll().getFirst();
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbcTemplate.update(
				"UPDATE tb_auditoria_lgpd SET acao = 'ALTERADO' WHERE id = ?", audit.getId()))
				.isInstanceOf(org.springframework.dao.DataAccessException.class);
	}

	@Test
		void patientAccountIsLinkedToItsRecordAndCanAcceptItsOwnConsent() throws Exception {
			createActor("admin@example.test", "111.222.333-44", Role.ROLE_ADMIN);
			createActor("reception@example.test", "222.333.444-55", Role.ROLE_RECEPCAO);

			String created = mockMvc.perform(post("/api/v1/pacientes")
							.with(csrf())
							.with(user("reception@example.test")
									.authorities(new SimpleGrantedAuthority(Role.ROLE_RECEPCAO.name())))
							.contentType(MediaType.APPLICATION_JSON)
							.content(patientBody("529.982.247-25", "1990-05-12", false, null, null)))
					.andExpect(status().isCreated())
					.andReturn()
					.getResponse()
					.getContentAsString();
			long patientId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
					.readTree(created).get("id").asLong();

			mockMvc.perform(post("/api/v1/admin/users")
							.with(csrf())
							.with(user("admin@example.test")
									.authorities(new SimpleGrantedAuthority(Role.ROLE_ADMIN.name())))
							.contentType(MediaType.APPLICATION_JSON)
							.content("""
									{"name":"Paciente Portal","email":"portal@example.test","cpf":"529.982.247-25",
									 "password":"senha-segura-123","role":"ROLE_PACIENTE"}
									"""))
					.andExpect(status().isCreated());

			var patient = user("portal@example.test")
					.authorities(new SimpleGrantedAuthority(Role.ROLE_PACIENTE.name()));
			mockMvc.perform(get("/api/v1/pacientes/me").with(patient))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.id").value(patientId))
					.andExpect(jsonPath("$.termoLgpdAceito").value(false));

			mockMvc.perform(post("/api/v1/pacientes/me/consentimento")
							.with(csrf())
							.with(patient)
							.contentType(MediaType.APPLICATION_JSON)
							.content("""
									{"aceito":true}
									"""))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.termoLgpdAceito").value(true));
		}

		@Test
		void adminCanConfigureDoctorAvailabilityAndReceptionCannotBookOverlappingSlots() throws Exception {
			createActor("admin@example.test", "111.222.333-44", Role.ROLE_ADMIN);
			createActor("reception@example.test", "222.333.444-55", Role.ROLE_RECEPCAO);
			UserAccount doctor = createActor("doctor@example.test", "333.444.555-66", Role.ROLE_MEDICO);

			String doctorProfile = mockMvc.perform(post("/api/v1/medicos")
							.with(csrf())
							.with(user("admin@example.test")
									.authorities(new SimpleGrantedAuthority(Role.ROLE_ADMIN.name())))
							.contentType(MediaType.APPLICATION_JSON)
							.content("""
									{"usuarioId":%d,"crm":"CRM-12345","especialidade":"Clínica Médica",
									 "valorConsulta":200.00,"percentualRepasse":70.00}
									""".formatted(doctor.getId())))
					.andExpect(status().isOk())
					.andReturn().getResponse().getContentAsString();
			long doctorId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
					.readTree(doctorProfile).get("id").asLong();

			java.time.ZonedDateTime start = java.time.LocalDate.now(java.time.ZoneId.of("America/Sao_Paulo"))
					.plusDays(2).atTime(9, 0).atZone(java.time.ZoneId.of("America/Sao_Paulo"));
			int weekday = start.getDayOfWeek().getValue();
			mockMvc.perform(put("/api/v1/medicos/{doctorId}/disponibilidade", doctorId)
							.with(csrf())
							.with(user("admin@example.test")
									.authorities(new SimpleGrantedAuthority(Role.ROLE_ADMIN.name())))
							.contentType(MediaType.APPLICATION_JSON)
							.content("""
									{"horarios":[{"diaSemana":%d,"horaInicio":"08:00","horaFim":"12:00"}]}
									""".formatted(weekday)))
					.andExpect(status().isNoContent());

			String patientBody = patientBody("529.982.247-25", "1990-05-12", true, null, null);
			String createdPatient = mockMvc.perform(post("/api/v1/pacientes")
							.with(csrf())
							.with(user("reception@example.test")
									.authorities(new SimpleGrantedAuthority(Role.ROLE_RECEPCAO.name())))
							.contentType(MediaType.APPLICATION_JSON)
							.content(patientBody))
					.andExpect(status().isCreated())
					.andReturn().getResponse().getContentAsString();
			long patientId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
					.readTree(createdPatient).get("id").asLong();
			String appointmentBody = """
					{"pacienteId":%d,"medicoId":%d,"inicio":"%s","modalidade":"CONVENIO","observacoes":null}
					""".formatted(patientId, doctorId, start.toOffsetDateTime());
			var receptionist = user("reception@example.test")
					.authorities(new SimpleGrantedAuthority(Role.ROLE_RECEPCAO.name()));

			mockMvc.perform(post("/api/v1/consultas")
							.with(csrf()).with(receptionist)
							.contentType(MediaType.APPLICATION_JSON).content(appointmentBody))
					.andExpect(status().isCreated())
					.andExpect(jsonPath("$.status").value("AGENDADA"));
			mockMvc.perform(post("/api/v1/consultas")
							.with(csrf()).with(receptionist)
							.contentType(MediaType.APPLICATION_JSON).content(appointmentBody))
					.andExpect(status().isConflict());
		}

	private UserAccount createUser(Role role, boolean requiresTwoFactor) {
		return createUser(role, requiresTwoFactor, "123.456.789-00");
	}

	private UserAccount createUser(Role role, boolean requiresTwoFactor, String cpf) {
		UserAccount user = new UserAccount();
		user.setNome("Profissional de Teste");
		user.setEmail("doctor@example.test");
		user.setCpf(cpf);
		user.setSenhaHash(passwordEncoder.encode("senha-segura-123"));
		user.setRole(role);
		user.setAtivo(true);
		user.setExige2fa(requiresTwoFactor);
		return users.save(user);
	}

	private UserAccount createActor(String email, String cpf, Role role) {
		UserAccount user = new UserAccount();
		user.setNome("Usuário de Teste");
		user.setEmail(email);
		user.setCpf(cpf);
		user.setSenhaHash(passwordEncoder.encode("senha-segura-123"));
		user.setRole(role);
		user.setAtivo(true);
		user.setExige2fa(role.requiresTwoFactor());
		return users.save(user);
	}

	private String patientBody(
			String cpf,
			String birthDate,
			boolean consent,
			String guardianName,
			String guardianCpf) {
		return """
				{
				  "nome": "Paciente Teste",
				  "cpf": "%s",
				  "dataNascimento": "%s",
				  "telefone": "+55 11 99999-1234",
				  "email": "paciente@example.test",
				  "endereco": {
				    "logradouro": "Rua das Flores",
				    "numero": "42",
				    "complemento": "",
				    "bairro": "Centro",
				    "cidade": "São Paulo",
				    "estado": "SP",
				    "cep": "01310-100"
				  },
				  "responsavelLegalNome": %s,
				  "responsavelLegalCpf": %s,
				  "consentimentoAceito": %s
				}
				""".formatted(
				cpf,
				birthDate,
				jsonValue(guardianName),
				jsonValue(guardianCpf),
				consent);
	}

	private String patientUpdateBody(
			String cpf,
			String birthDate,
			String guardianName,
			String guardianCpf) {
		return """
				{
				  "nome": "Paciente Teste",
				  "cpf": "%s",
				  "dataNascimento": "%s",
				  "telefone": "+55 11 99999-1234",
				  "email": "paciente@example.test",
				  "endereco": {
				    "logradouro": "Rua das Flores",
				    "numero": "42",
				    "complemento": "",
				    "bairro": "Centro",
				    "cidade": "São Paulo",
				    "estado": "SP",
				    "cep": "01310-100"
				  },
				  "responsavelLegalNome": %s,
				  "responsavelLegalCpf": %s
				}
				""".formatted(
				cpf,
				birthDate,
				jsonValue(guardianName),
				jsonValue(guardianCpf));
	}

	private static String jsonValue(String value) {
		return value == null ? "null" : "\"" + value + "\"";
	}

	private String loginBody(String role) {
		return """
				{"email":"doctor@example.test","password":"senha-segura-123","role":"%s"}
				""".formatted(role);
	}
}
