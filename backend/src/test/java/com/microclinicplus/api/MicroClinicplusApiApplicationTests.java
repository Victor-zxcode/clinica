package com.microclinicplus.api;

import com.microclinicplus.api.auth.RefreshTokenSessionRepository;
import com.microclinicplus.api.auth.Role;
import com.microclinicplus.api.auth.UserAccount;
import com.microclinicplus.api.auth.UserAccountRepository;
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
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"app.auth.bootstrap-token=test-bootstrap-token-that-is-at-least-thirty-two-characters",
		"app.jwt.secret=test-signing-secret-that-is-long-enough-for-tests"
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

	@BeforeEach
	void resetTestData() {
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
						org.hamcrest.Matchers.containsString("HttpOnly")));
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

	private String loginBody(String role) {
		return """
				{"email":"doctor@example.test","password":"senha-segura-123","role":"%s"}
				""".formatted(role);
	}
}
