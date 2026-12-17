package com.microclinicplus.api;

import com.microclinicplus.api.auth.RefreshTokenSessionRepository;
import com.microclinicplus.api.auth.AccessTokenService;
import com.microclinicplus.api.auth.Role;
import com.microclinicplus.api.auth.TotpSecretCipher;
import com.microclinicplus.api.auth.TotpSecretMigration;
import com.microclinicplus.api.auth.UserAccount;
import com.microclinicplus.api.auth.UserAccountRepository;
import com.microclinicplus.api.clinic.ClinicContracts.RagCandidateResponse;
import com.microclinicplus.api.clinic.ClinicContracts.RagSynthesisResponse;
import com.microclinicplus.api.clinic.ClinicContracts.SemanticHistoryCandidate;
import com.microclinicplus.api.clinic.ClinicService;
import com.microclinicplus.api.clinic.ClinicalChunkFtsBackfill;
import com.microclinicplus.api.clinic.ClinicalChunkFtsRepository;
import com.microclinicplus.api.clinic.MedicalDataCipher;
import com.microclinicplus.api.clinic.RagIndexRequest;
import com.microclinicplus.api.clinic.RagOutboxProcessor;
import com.microclinicplus.api.clinic.RagOutboxRepository;
import com.microclinicplus.api.clinic.RagServiceClient;
import com.microclinicplus.api.patient.PatientAudit;
import com.microclinicplus.api.patient.PatientAuditRepository;
import com.warrenstrange.googleauth.GoogleAuthenticator;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.Cookie;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;

import org.springframework.web.client.RestClientException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Import(TestcontainersConfiguration.class)
@Testcontainers
@SpringBootTest(properties = {
		"app.auth.bootstrap-token=test-bootstrap-token-that-is-at-least-thirty-two-characters",
		"app.jwt.secret=test-signing-secret-that-is-long-enough-for-tests",
		"app.medical-data.key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
		"app.totp.encryption-key=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
		"app.rag.outbox.enabled=false"
})
@AutoConfigureMockMvc
class MicroClinicplusApiApplicationTests {

	@Container
	private static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
			DockerImageName.parse("clinica-postgres:16-postgis-3.5-pgvector-0.8.0")
					.asCompatibleSubstituteFor("postgres"))
			.withUsername("clinic_migration")
			.withPassword("migration-test-password")
			.withInitScript("db/test-role-bootstrap.sql");

	@DynamicPropertySource
	static void databaseProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "clinic_backend_user");
		registry.add("spring.datasource.password", () -> "backend-test-password");
		registry.add("spring.flyway.url", postgres::getJdbcUrl);
		registry.add("spring.flyway.user", () -> "clinic_migration");
		registry.add("spring.flyway.password", () -> "migration-test-password");
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserAccountRepository users;

	@Autowired
	private AccessTokenService accessTokens;

	@Autowired
	private RefreshTokenSessionRepository sessions;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private StringRedisTemplate redis;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private ClinicalChunkFtsRepository clinicalChunkFtsRepository;

	@Autowired
	private ClinicalChunkFtsBackfill clinicalChunkFtsBackfill;

	@Autowired
	private RagOutboxRepository ragOutboxRepository;

	@Autowired
	private MedicalDataCipher medicalDataCipher;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private TotpSecretCipher totpSecretCipher;

	@Autowired
	private TotpSecretMigration totpSecretMigration;

	@Autowired
	private PatientAuditRepository patientAudits;

	@MockitoBean
	private RagServiceClient ragServiceClient;

	@BeforeEach
	void resetTestData() {
		migrationJdbcTemplate().execute("TRUNCATE TABLE rag_outbox_events, tb_medicos, tb_auditoria_lgpd, tb_pacientes "
				+ "RESTART IDENTITY CASCADE");
		sessions.deleteAll();
		users.deleteAll();
		jdbcTemplate.update("UPDATE tb_admin_bootstrap SET concluido = FALSE WHERE id = 1");
		redis.getConnectionFactory().getConnection().serverCommands().flushDb();
	}

	@Test
	void contextLoads() {
	}

	@Test
	void claimsOutboxEventsInOrderForSameClinicalRecord() {
		UUID firstEventId = UUID.fromString("a30df311-44a0-491f-a738-1f54f8edcc35");
		UUID secondEventId = UUID.fromString("b41ef422-55b1-4020-a849-2f65f9fedd46");
		jdbcTemplate.update("""
				INSERT INTO rag_outbox_events (
					id, aggregate_type, aggregate_id, payload, status, attempt_count, max_attempts,
					next_retry_at, created_at, updated_at
				) VALUES (?, 'PRONTUARIO', 'ordered-record', 'encrypted-payload', 'PENDING', 0, 5,
					CURRENT_TIMESTAMP, CURRENT_TIMESTAMP - INTERVAL '1 second', CURRENT_TIMESTAMP)
				""", firstEventId);
		jdbcTemplate.update("""
				INSERT INTO rag_outbox_events (
					id, aggregate_type, aggregate_id, payload, status, attempt_count, max_attempts,
					next_retry_at, created_at, updated_at
				) VALUES (?, 'PRONTUARIO', 'ordered-record', 'encrypted-payload', 'PENDING', 0, 5,
					CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
				""", secondEventId);

		org.assertj.core.api.Assertions.assertThat(ragOutboxRepository.claimNextEvent().orElseThrow().id())
				.isEqualTo(firstEventId);
		org.assertj.core.api.Assertions.assertThat(ragOutboxRepository.claimNextEvent()).isEmpty();

		ragOutboxRepository.markCompleted(firstEventId);

		org.assertj.core.api.Assertions.assertThat(ragOutboxRepository.claimNextEvent().orElseThrow().id())
				.isEqualTo(secondEventId);
	}

	@Test
	void retriesRagIndexingFromOutboxAndCompletesAfterTemporaryFailure() throws Exception {
		UUID eventId = UUID.fromString("c52ff533-66c2-4131-a95a-306f0a0fee57");
		RagIndexRequest request = new RagIndexRequest(
				42L, 12L, 42L, LocalDate.of(2026, 12, 12), "Dra. Teste", "Queixa principal",
				"Anamnese confidencial", null, "R51", "Conduta", List.of(), List.of(), List.of());
		String payload = objectMapper.writeValueAsString(request);
		ragOutboxRepository.enqueue(eventId, "PRONTUARIO", "42", medicalDataCipher.encrypt(payload));
		org.mockito.Mockito.doThrow(new RestClientException("temporary upstream failure"))
				.doNothing().when(ragServiceClient).index(request);
		RagOutboxProcessor processor = new RagOutboxProcessor(
				ragOutboxRepository, ragServiceClient, objectMapper, medicalDataCipher,
				org.mockito.Mockito.mock(ClinicService.class));

		processor.processPendingEvents();

		org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
				"SELECT status FROM rag_outbox_events WHERE id = ?", String.class, eventId))
				.isEqualTo("PENDING");
		org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
				"SELECT attempt_count FROM rag_outbox_events WHERE id = ?", Integer.class, eventId))
				.isEqualTo(1);

		jdbcTemplate.update("""
				UPDATE rag_outbox_events
				SET next_retry_at = CURRENT_TIMESTAMP - INTERVAL '1 second'
				WHERE id = ?
				""", eventId);
		processor.processPendingEvents();

		org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
				"SELECT status FROM rag_outbox_events WHERE id = ?", String.class, eventId))
				.isEqualTo("COMPLETED");
		verify(ragServiceClient, times(2)).index(request);
	}

	@Test
	void movesPersistentlyFailingOutboxEventToDeadLetterQueue() throws Exception {
		UUID eventId = UUID.fromString("d63ff644-77d3-4242-b06b-417a1b1ff068");
		RagIndexRequest request = new RagIndexRequest(
				43L, 12L, 43L, LocalDate.of(2026, 12, 12), "Dra. Teste", "Queixa principal",
				"Anamnese confidencial", null, "R51", "Conduta", List.of(), List.of(), List.of());
		String payload = objectMapper.writeValueAsString(request);
		ragOutboxRepository.enqueue(eventId, "PRONTUARIO", "43", medicalDataCipher.encrypt(payload));
		org.mockito.Mockito.doThrow(new RestClientException("persistent upstream failure"))
				.when(ragServiceClient).index(request);
		RagOutboxProcessor processor = new RagOutboxProcessor(
				ragOutboxRepository, ragServiceClient, objectMapper, medicalDataCipher,
				org.mockito.Mockito.mock(ClinicService.class));

		for (int attempt = 1; attempt <= 5; attempt++) {
			processor.processPendingEvents();
			org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
					"SELECT attempt_count FROM rag_outbox_events WHERE id = ?", Integer.class, eventId))
					.isEqualTo(attempt);
			if (attempt < 5) {
				org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
						"SELECT status FROM rag_outbox_events WHERE id = ?", String.class, eventId))
						.isEqualTo("PENDING");
				jdbcTemplate.update("""
						UPDATE rag_outbox_events
						SET next_retry_at = CURRENT_TIMESTAMP - INTERVAL '1 second'
						WHERE id = ?
						""", eventId);
			}
		}

		org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
				"SELECT status FROM rag_outbox_events WHERE id = ?", String.class, eventId))
				.isEqualTo("FAILED_DLQ");
		org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
				"SELECT next_retry_at FROM rag_outbox_events WHERE id = ?",
				java.sql.Timestamp.class, eventId)).isNull();
		verify(ragServiceClient, times(5)).index(request);
	}

	@Test
	void postgresContainerProvidesPostgisAndVector768Support() {
		List<String> availableExtensions = jdbcTemplate.queryForList("""
				SELECT name FROM pg_available_extensions
				WHERE name IN ('postgis', 'vector') ORDER BY name
				""", String.class);
		org.assertj.core.api.Assertions.assertThat(availableExtensions)
				.containsExactly("postgis", "vector");

		List<String> installedExtensions = jdbcTemplate.queryForList("""
				SELECT extname FROM pg_extension
				WHERE extname IN ('postgis', 'vector') ORDER BY extname
				""", String.class);
		org.assertj.core.api.Assertions.assertThat(installedExtensions)
				.containsExactly("postgis", "vector");

		String embeddingType = jdbcTemplate.queryForObject("""
				SELECT format_type(attribute.atttypid, attribute.atttypmod)
				FROM pg_attribute attribute
				WHERE attribute.attrelid = 'tb_prontuario_embeddings'::regclass
				  AND attribute.attname = 'embedding' AND NOT attribute.attisdropped
				""", String.class);
		org.assertj.core.api.Assertions.assertThat(embeddingType).isEqualTo("vector(768)");

		List<String> embeddingColumns = jdbcTemplate.queryForList("""
				SELECT column_name FROM information_schema.columns
				WHERE table_name = 'tb_prontuario_embeddings'
				""", String.class);
		org.assertj.core.api.Assertions.assertThat(embeddingColumns)
				.containsExactlyInAnyOrder("embedding_id", "embedding", "prontuario_id", "chunk_index");
		Boolean lookupIndexExists = jdbcTemplate.queryForObject(
				"SELECT to_regclass('idx_prontuario_embeddings_lookup') IS NOT NULL", Boolean.class);
		org.assertj.core.api.Assertions.assertThat(lookupIndexExists).isTrue();
		Boolean vectorIndexExists = jdbcTemplate.queryForObject(
				"SELECT to_regclass('idx_prontuario_embeddings_vector') IS NOT NULL", Boolean.class);
		org.assertj.core.api.Assertions.assertThat(vectorIndexExists).isTrue();

		String zeroVector = "[" + "0,".repeat(767) + "0]";
		Integer dimension = jdbcTemplate.queryForObject(
				"SELECT vector_dims(?::vector(768))", Integer.class, zeroVector);
		org.assertj.core.api.Assertions.assertThat(dimension).isEqualTo(768);
	}

	@Test
	void databaseRolesRestrictRagServiceToAnonymousEmbeddings() {
		org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
				"SELECT current_user", String.class)).isEqualTo("clinic_backend_user");
		assertRolePrivilege("rag_service_user", "tb_prontuario_embeddings", "SELECT", true);
		assertRolePrivilege("rag_service_user", "tb_prontuario_embeddings", "INSERT", true);
		assertRolePrivilege("rag_service_user", "tb_prontuario_embeddings", "UPDATE", true);
		assertRolePrivilege("rag_service_user", "tb_prontuario_embeddings", "DELETE", true);
		assertRolePrivilege("rag_service_user", "tb_prontuarios", "SELECT", false);
		assertRolePrivilege("rag_service_user", "tb_prescricoes", "SELECT", false);
		assertRolePrivilege("rag_service_user", "tb_prontuario_fts_index", "SELECT", false);
		assertRolePrivilege("clinic_backend_user", "tb_prontuario_fts_index", "SELECT", true);
		assertRolePrivilege("clinic_backend_user", "tb_prontuario_fts_index", "UPDATE", true);
	}

	@Test
	void streamingSearchRejectsInactiveAndUnassignedPatientsBeforeRetrieval() throws Exception {
		ClinicFixture fixture = createClinicFixture(true);
		String path = "/api/v1/pacientes/" + fixture.pacienteId()
				+ "/ia-search/stream?pergunta=Checar%20alergias";
		jdbcTemplate.update("UPDATE tb_pacientes SET ativo = FALSE WHERE id = ?", fixture.pacienteId());

		mockMvc.perform(get(path).with(actor("doctor@example.test", Role.ROLE_MEDICO)))
				.andExpect(status().isNotFound());
		org.mockito.Mockito.verifyNoInteractions(ragServiceClient);

		jdbcTemplate.update("UPDATE tb_pacientes SET ativo = TRUE WHERE id = ?", fixture.pacienteId());
		mockMvc.perform(get(path).with(actor("doctor@example.test", Role.ROLE_MEDICO)))
				.andExpect(status().isForbidden());
		org.mockito.Mockito.verifyNoInteractions(ragServiceClient);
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
				.andExpect(jsonPath("$.title").value("Validação de segurança falhou"))
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.detail").value(
						"Token CSRF ausente ou inválido. Atualize o token CSRF e tente novamente."));
	}

	@Test
	void unauthenticatedAndInvalidBearerRequestsReturnActionableProblemDetails() throws Exception {
		mockMvc.perform(get("/api/v1/pacientes"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.title").value("Não autenticado"))
				.andExpect(jsonPath("$.detail").value(
						"Sessão ausente, inválida ou expirada. Faça login novamente."));

		mockMvc.perform(get("/api/v1/pacientes")
						.header("Authorization", "Bearer invalid-token"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.title").value("Token de acesso inválido"))
				.andExpect(jsonPath("$.detail").value(
						"O token de acesso é inválido ou expirou. Faça login novamente."));
	}

	@Test
	void acceptsAccessTokenWhenCurrentAccountIsActiveAndRoleMatches() throws Exception {
		UserAccount user = createUser(Role.ROLE_RECEPCAO, false);
		String token = accessTokens.issueAccessToken(user);

		mockMvc.perform(get("/api/v1/pacientes").header("Authorization", "Bearer " + token))
				.andExpect(status().isOk());
	}

	@Test
	void rejectsAccessTokenImmediatelyAfterAccountIsDeactivated() throws Exception {
		UserAccount user = createUser(Role.ROLE_RECEPCAO, false);
		String token = accessTokens.issueAccessToken(user);
		user.setAtivo(false);
		users.saveAndFlush(user);

		mockMvc.perform(get("/api/v1/pacientes").header("Authorization", "Bearer " + token))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.title").value("Token de acesso inválido"));
	}

	@Test
	void rejectsAccessTokenImmediatelyAfterAccountIsRemoved() throws Exception {
		UserAccount user = createUser(Role.ROLE_RECEPCAO, false);
		String token = accessTokens.issueAccessToken(user);
		users.delete(user);
		users.flush();

		mockMvc.perform(get("/api/v1/pacientes").header("Authorization", "Bearer " + token))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.title").value("Token de acesso inválido"));
	}

	@Test
	void rejectsAccessTokenImmediatelyAfterCurrentRoleChanges() throws Exception {
		UserAccount user = createUser(Role.ROLE_RECEPCAO, false);
		String token = accessTokens.issueAccessToken(user);
		user.setRole(Role.ROLE_PACIENTE);
		users.saveAndFlush(user);

		mockMvc.perform(get("/api/v1/pacientes").header("Authorization", "Bearer " + token))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.title").value("Token de acesso inválido"));
	}

	@Test
	void invalidLoginPayloadExplainsWhichFieldsNeedCorrection() throws Exception {
		mockMvc.perform(post("/api/v1/auth/login")
						.with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"email":"","password":"","role":null}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.title").value("Dados inválidos"))
				.andExpect(jsonPath("$.errors.email").value("é obrigatório."))
				.andExpect(jsonPath("$.errors.password").value("é obrigatório."))
				.andExpect(jsonPath("$.errors.role").value("é obrigatório."));
	}

	@Test
	void malformedJsonReturnsActionableProblemDetail() throws Exception {
		mockMvc.perform(post("/api/v1/auth/login")
						.with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"email\":"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.title").value("Corpo da requisição inválido"))
				.andExpect(jsonPath("$.detail").value(
						"O JSON está malformado ou contém campos em formato incompatível. Confira nomes, tipos e valores."));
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
		admin.setSegredoTotp2fa(totpSecretCipher.encrypt(credentials.getKey()));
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
		String storedTotpSecret = jdbcTemplate.queryForObject(
				"SELECT segredo_totp_2fa FROM tb_usuarios WHERE email = ?",
				String.class,
				"admin@example.test");
		org.assertj.core.api.Assertions.assertThat(storedTotpSecret)
				.startsWith("totp:v1:")
				.doesNotContain(totpSecret);
		org.assertj.core.api.Assertions.assertThat(totpSecretCipher.decrypt(storedTotpSecret))
				.isEqualTo(totpSecret);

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
	void migratesLegacyTotpSecretIdempotentlyAndRejectsUnreadableCiphertext() {
		UserAccount user = createUser(Role.ROLE_ADMIN, true);
		String legacySecret = new GoogleAuthenticator().createCredentials().getKey();
		jdbcTemplate.update(
				"UPDATE tb_usuarios SET segredo_totp_2fa = ? WHERE id = ?",
				legacySecret,
				user.getId());

		totpSecretMigration.migrateLegacySecrets();
		String migratedSecret = jdbcTemplate.queryForObject(
				"SELECT segredo_totp_2fa FROM tb_usuarios WHERE id = ?",
				String.class,
				user.getId());
		org.assertj.core.api.Assertions.assertThat(migratedSecret)
				.startsWith("totp:v1:")
				.doesNotContain(legacySecret);
		org.assertj.core.api.Assertions.assertThat(totpSecretCipher.decrypt(migratedSecret))
				.isEqualTo(legacySecret);

		totpSecretMigration.migrateLegacySecrets();
		org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
				"SELECT segredo_totp_2fa FROM tb_usuarios WHERE id = ?",
				String.class,
				user.getId())).isEqualTo(migratedSecret);

		jdbcTemplate.update(
				"UPDATE tb_usuarios SET segredo_totp_2fa = ? WHERE id = ?",
				"totp:v1:invalid",
				user.getId());
		org.assertj.core.api.Assertions.assertThatThrownBy(totpSecretMigration::migrateLegacySecrets)
				.isInstanceOf(IllegalStateException.class);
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
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.detail").value("Já existe um cadastro com este CPF."));

		org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM tb_pacientes "
						+ "WHERE regexp_replace(cpf, '[^0-9]', '', 'g') = ?",
				Integer.class,
				"52998224725")).isEqualTo(1);

		mockMvc.perform(get("/api/v1/pacientes")
						.param("q", "529982")
						.with(user("reception@example.test")
								.authorities(new SimpleGrantedAuthority(Role.ROLE_RECEPCAO.name()))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(1));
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
						.content(patientBody("529.982.247-25", "1990-05-12", true, null, null)
								.replace("\"numero\": \"42\"", "\"numero\": \"42A\"")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors['endereco.numero']").exists());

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
		createActor("dev@example.test", "444.555.666-77", Role.ROLE_DEV);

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

		mockMvc.perform(get("/api/v1/auditoria/pacientes")
						.with(user("dev@example.test")
								.authorities(new SimpleGrantedAuthority(Role.ROLE_DEV.name()))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].papel").value(Role.ROLE_RECEPCAO.name()));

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

	@Test
	void appointmentRequiresConsentFutureHalfHourSlotAndAvailableSchedule() throws Exception {
		ClinicFixture fixture = createClinicFixture(false);
		var receptionist = user("reception@example.test")
				.authorities(new SimpleGrantedAuthority(Role.ROLE_RECEPCAO.name()));

		mockMvc.perform(post("/api/v1/consultas")
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content(appointmentBody(fixture, fixture.inicio())))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(
						"O paciente precisa aceitar o termo LGPD antes do agendamento."));

		mockMvc.perform(post("/api/v1/pacientes/{patientId}/consentimento", fixture.pacienteId())
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"aceito\":true}"))
				.andExpect(status().isOk());

		mockMvc.perform(post("/api/v1/consultas")
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content(appointmentBody(fixture, fixture.inicio().plusMinutes(15))))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value(
						"O agendamento deve ser futuro e iniciar em um bloco de 30 minutos."));
		mockMvc.perform(post("/api/v1/consultas")
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content(appointmentBody(fixture, fixture.inicio().plusHours(5))))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("O médico não atende nesse horário."));

		mockMvc.perform(post("/api/v1/consultas")
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content(appointmentBody(fixture, fixture.inicio())))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.fim").value(fixture.inicio().plusMinutes(30)
						.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX"))));
		mockMvc.perform(post("/api/v1/consultas")
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content(appointmentBody(fixture, fixture.inicio())))
				.andExpect(status().isConflict());
	}

	@Test
	void rolePermissionMatrixDeniesEveryUnauthorizedEndpointCombination() throws Exception {
		ClinicFixture fixture = createClinicFixture(true);
		UserAccount doctor = users.findByEmailIgnoreCase("doctor@example.test").orElseThrow();
		Map<Role, String> emails = Map.of(
				Role.ROLE_ADMIN, "admin@example.test",
				Role.ROLE_MEDICO, "doctor@example.test",
				Role.ROLE_RECEPCAO, "reception@example.test",
				Role.ROLE_PACIENTE, "patient@example.test",
				Role.ROLE_DEV, "dev@example.test");
		createActor("dev@example.test", "444.555.666-77", Role.ROLE_DEV);
		String date = fixture.inicio().toLocalDate().toString();
		List<AccessRoute> routes = List.of(
				new AccessRoute("GET", "/api/v1/pacientes", null,
						Set.of(Role.ROLE_ADMIN, Role.ROLE_MEDICO, Role.ROLE_RECEPCAO)),
				new AccessRoute("GET", "/api/v1/pacientes/me", null, Set.of(Role.ROLE_PACIENTE)),
				new AccessRoute("GET", "/api/v1/pacientes/" + fixture.pacienteId(), null,
						Set.of(Role.ROLE_ADMIN, Role.ROLE_MEDICO, Role.ROLE_RECEPCAO)),
				new AccessRoute("GET", "/api/v1/pacientes/999999999"
						+ "/ia-search/stream?pergunta=historico", null,
						Set.of(Role.ROLE_ADMIN, Role.ROLE_MEDICO)),
				new AccessRoute("POST", "/api/v1/pacientes",
						patientBody("935.411.347-80", "1990-05-12", true, null, null),
						Set.of(Role.ROLE_ADMIN, Role.ROLE_RECEPCAO)),
				new AccessRoute("PUT", "/api/v1/pacientes/" + fixture.pacienteId(),
						patientUpdateBody("529.982.247-25", "1990-05-12", null, null),
						Set.of(Role.ROLE_ADMIN, Role.ROLE_RECEPCAO)),
				new AccessRoute("POST", "/api/v1/pacientes/" + fixture.pacienteId() + "/consentimento",
						"{\"aceito\":true}", Set.of(Role.ROLE_ADMIN, Role.ROLE_RECEPCAO)),
				new AccessRoute("POST", "/api/v1/pacientes/me/consentimento",
						"{\"aceito\":true}", Set.of(Role.ROLE_PACIENTE)),
				new AccessRoute("DELETE", "/api/v1/pacientes/" + fixture.pacienteId(), null,
						Set.of(Role.ROLE_ADMIN, Role.ROLE_RECEPCAO)),
				new AccessRoute("GET", "/api/v1/auditoria/pacientes", null, Set.of(Role.ROLE_ADMIN)),
				new AccessRoute("GET", "/api/v1/medicos", null,
						Set.of(Role.ROLE_ADMIN, Role.ROLE_MEDICO, Role.ROLE_RECEPCAO)),
				new AccessRoute("POST", "/api/v1/medicos",
						"""
						{"usuarioId":%d,"crm":"CRM-MATRIX","especialidade":"Clínica Médica",
						 "valorConsulta":200.00,"percentualRepasse":70.00}
						""".formatted(doctor.getId()), Set.of(Role.ROLE_ADMIN)),
				new AccessRoute("PUT", "/api/v1/medicos/" + fixture.medicoId() + "/disponibilidade",
						"{\"horarios\":[]}", Set.of(Role.ROLE_ADMIN)),
				new AccessRoute("GET", "/api/v1/medicos/" + fixture.medicoId()
						+ "/disponibilidade?data=" + date, null,
						Set.of(Role.ROLE_ADMIN, Role.ROLE_MEDICO, Role.ROLE_RECEPCAO)),
				new AccessRoute("GET", "/api/v1/consultas?inicio=" + date + "&fim=" + date, null,
						Set.of(Role.ROLE_ADMIN, Role.ROLE_MEDICO, Role.ROLE_RECEPCAO, Role.ROLE_PACIENTE)),
				new AccessRoute("POST", "/api/v1/consultas", appointmentBody(fixture, fixture.inicio()),
						Set.of(Role.ROLE_ADMIN, Role.ROLE_RECEPCAO)),
				new AccessRoute("POST", "/api/v1/consultas/1/cancelamento",
						"{\"justificativa\":\"Teste de permissão\"}",
						Set.of(Role.ROLE_ADMIN, Role.ROLE_RECEPCAO, Role.ROLE_PACIENTE)),
				new AccessRoute("PATCH", "/api/v1/consultas/1/status",
						"{\"status\":\"CONFIRMADA\"}",
						Set.of(Role.ROLE_ADMIN, Role.ROLE_MEDICO, Role.ROLE_RECEPCAO)),
				new AccessRoute("POST", "/api/v1/prontuarios",
						"""
						{"consultaId":1,"queixaPrincipal":"Dor","anamnese":"Anamnese",
						 "condutaMedica":"Retorno"}
						""", Set.of(Role.ROLE_MEDICO)),
				new AccessRoute("GET", "/api/v1/prontuarios", null,
						Set.of(Role.ROLE_MEDICO, Role.ROLE_PACIENTE)),
				new AccessRoute("GET", "/api/v1/prontuarios/1", null,
						Set.of(Role.ROLE_MEDICO, Role.ROLE_PACIENTE)),
				new AccessRoute("GET", "/api/v1/prontuarios/consulta/1", null,
						Set.of(Role.ROLE_MEDICO, Role.ROLE_PACIENTE)),
				new AccessRoute("POST", "/api/v1/prontuarios/1/adendos", "{\"texto\":\"Complemento\"}",
						Set.of(Role.ROLE_MEDICO)),
				new AccessRoute("POST", "/api/v1/prontuarios/1/prescricoes",
						"{\"medicamento\":\"Medicamento\",\"instrucoes\":\"Instruções\"}",
						Set.of(Role.ROLE_MEDICO)),
				new AccessRoute("POST", "/api/v1/prontuarios/1/exames",
						"{\"exame\":\"Hemograma\",\"indicacao\":\"Avaliação\"}",
						Set.of(Role.ROLE_MEDICO)),
				new AccessRoute("GET", "/api/v1/financeiro/caixa?data=" + date, null,
						Set.of(Role.ROLE_ADMIN, Role.ROLE_RECEPCAO)),
				new AccessRoute("POST", "/api/v1/financeiro/pagamentos",
						"{\"consultaId\":1,\"formaPagamento\":\"PIX\",\"valor\":10.00}",
						Set.of(Role.ROLE_ADMIN, Role.ROLE_RECEPCAO)),
				new AccessRoute("GET", "/api/v1/financeiro/repasses?inicio=" + date + "&fim=" + date, null,
						Set.of(Role.ROLE_ADMIN, Role.ROLE_MEDICO)),
				new AccessRoute("GET", "/api/v1/dashboard?data=" + date, null,
						Set.of(Role.ROLE_ADMIN, Role.ROLE_MEDICO, Role.ROLE_RECEPCAO)),
				new AccessRoute("POST", "/api/v1/admin/users",
						"""
						{"name":"Usuário Matriz","email":"matrix@example.test","cpf":"935.411.347-80",
						 "password":"senha-segura-123","role":"ROLE_RECEPCAO"}
						""", Set.of(Role.ROLE_ADMIN)));

		for (AccessRoute route : routes) {
			for (Role role : Role.values()) {
				boolean allowed = route.allowedRoles().contains(role)
						|| role == Role.ROLE_DEV
								&& !route.path().equals("/api/v1/pacientes/me")
									&& !route.path().equals("/api/v1/pacientes/me/consentimento");
				String path = route.method().equals("DELETE") && allowed
						? "/api/v1/pacientes/999999999"
						: route.path();
				MockHttpServletRequestBuilder request = switch (route.method()) {
					case "GET" -> get(path);
					case "POST" -> post(path).with(csrf());
					case "PUT" -> put(path).with(csrf());
					case "PATCH" -> patch(path).with(csrf());
					case "DELETE" -> delete(path).with(csrf());
					default -> throw new IllegalArgumentException("Unsupported HTTP method: " + route.method());
				};
				request.with(actor(emails.get(role), role));
				if (!route.method().equals("GET") && !route.method().equals("DELETE")) {
					request.contentType(MediaType.APPLICATION_JSON)
							.content(allowed ? "{}" : route.body());
				}
				int actualStatus = mockMvc.perform(request).andReturn().getResponse().getStatus();
				if (allowed) {
					org.assertj.core.api.Assertions.assertThat(actualStatus)
							.as("%s %s should be authorized for %s", route.method(), route.path(), role)
							.isNotIn(401, 403);
				} else {
					org.assertj.core.api.Assertions.assertThat(actualStatus)
							.as("%s %s should be forbidden for %s", route.method(), route.path(), role)
							.isEqualTo(403);
				}
			}

			for (Role role : Set.of(Role.ROLE_ADMIN, Role.ROLE_MEDICO, Role.ROLE_RECEPCAO)) {
				mockMvc.perform(get("/api/v1/pacientes").with(actor(emails.get(role), role)))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.totalElements").value(1));
			}
			mockMvc.perform(get("/api/v1/prontuarios/999999999")
							.with(actor(emails.get(Role.ROLE_MEDICO), Role.ROLE_MEDICO)))
					.andExpect(status().isNotFound())
					.andExpect(jsonPath("$.detail").value("Prontuário não encontrado."));
		}
	}

	@Test
	void patientCanOnlyListAndCancelTheirOwnAppointments() throws Exception {
		ClinicFixture fixture = createClinicFixture(true);
		long otherPatientId = createPatient("935.411.347-80");
		createActor("other-patient@example.test", "555.666.777-88", Role.ROLE_PACIENTE);
		jdbcTemplate.update("UPDATE tb_usuarios SET paciente_id = ? WHERE email = ?",
				otherPatientId, "other-patient@example.test");
		var receptionist = actor("reception@example.test", Role.ROLE_RECEPCAO);

		String ownResponse = mockMvc.perform(post("/api/v1/consultas")
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content(appointmentBody(fixture, fixture.inicio())))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		long ownAppointmentId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
				.readTree(ownResponse).get("id").asLong();
		String otherBody = """
				{"pacienteId":%d,"medicoId":%d,"inicio":"%s","modalidade":"PARTICULAR"}
				""".formatted(otherPatientId, fixture.medicoId(), fixture.inicio().plusMinutes(30));
		String otherResponse = mockMvc.perform(post("/api/v1/consultas")
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON).content(otherBody))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		long otherAppointmentId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
				.readTree(otherResponse).get("id").asLong();

		mockMvc.perform(get("/api/v1/consultas")
						.param("inicio", fixture.inicio().toLocalDate().toString())
						.param("fim", fixture.inicio().toLocalDate().toString())
						.with(actor("patient@example.test", Role.ROLE_PACIENTE)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].pacienteId").value(fixture.pacienteId()));

		mockMvc.perform(post("/api/v1/consultas/{appointmentId}/cancelamento", otherAppointmentId)
						.with(csrf()).with(actor("patient@example.test", Role.ROLE_PACIENTE))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"justificativa\":\"Não pertence ao paciente\"}"))
				.andExpect(status().isForbidden());
		mockMvc.perform(post("/api/v1/consultas/{appointmentId}/cancelamento", ownAppointmentId)
						.with(csrf()).with(actor("patient@example.test", Role.ROLE_PACIENTE))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"justificativa\":\"Cancelamento solicitado\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELADA"));
	}

	@Test
	void doctorsOnlySeeTheirOwnAppointmentsAndAvailability() throws Exception {
		ClinicFixture fixture = createClinicFixture(true);
		UserAccount secondDoctor = createActor("second-doctor@example.test", "555.666.777-88", Role.ROLE_MEDICO);
		var admin = actor("admin@example.test", Role.ROLE_ADMIN);
		String profileResponse = mockMvc.perform(post("/api/v1/medicos")
						.with(csrf()).with(admin)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"usuarioId":%d,"crm":"CRM-SECOND","especialidade":"Pediatria",
								 "valorConsulta":200.00,"percentualRepasse":70.00}
								""".formatted(secondDoctor.getId())))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		long secondDoctorId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
				.readTree(profileResponse).get("id").asLong();
		mockMvc.perform(put("/api/v1/medicos/{doctorId}/disponibilidade", secondDoctorId)
						.with(csrf()).with(admin)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"horarios":[{"diaSemana":%d,"horaInicio":"08:00","horaFim":"12:00"}]}
								""".formatted(fixture.inicio().getDayOfWeek().getValue())))
				.andExpect(status().isNoContent());

		for (long doctorId : new long[] {fixture.medicoId(), secondDoctorId}) {
			String body = """
					{"pacienteId":%d,"medicoId":%d,"inicio":"%s","modalidade":"CONVENIO"}
					""".formatted(fixture.pacienteId(), doctorId, fixture.inicio());
			mockMvc.perform(post("/api/v1/consultas")
							.with(csrf()).with(actor("reception@example.test", Role.ROLE_RECEPCAO))
							.contentType(MediaType.APPLICATION_JSON).content(body))
					.andExpect(status().isCreated());
		}

		mockMvc.perform(get("/api/v1/consultas")
						.param("inicio", fixture.inicio().toLocalDate().toString())
						.param("fim", fixture.inicio().toLocalDate().toString())
						.with(actor("doctor@example.test", Role.ROLE_MEDICO)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].medicoId").value(fixture.medicoId()));
		mockMvc.perform(get("/api/v1/consultas")
						.param("inicio", fixture.inicio().toLocalDate().toString())
						.param("fim", fixture.inicio().toLocalDate().toString())
						.with(actor("reception@example.test", Role.ROLE_RECEPCAO)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(2));
		mockMvc.perform(get("/api/v1/medicos/{doctorId}/disponibilidade", secondDoctorId)
						.param("data", fixture.inicio().toLocalDate().toString())
						.with(actor("doctor@example.test", Role.ROLE_MEDICO)))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/v1/medicos/{doctorId}/disponibilidade", fixture.medicoId())
						.param("data", fixture.inicio().toLocalDate().toString())
						.with(actor("doctor@example.test", Role.ROLE_MEDICO)))
				.andExpect(status().isOk());
	}

	@Test
	void cancellationWithinTwoHoursIsMarkedLateAndCannotBeRepeated() throws Exception {
		ClinicFixture fixture = createClinicFixture(true);
		var receptionist = user("reception@example.test")
				.authorities(new SimpleGrantedAuthority(Role.ROLE_RECEPCAO.name()));
		String created = mockMvc.perform(post("/api/v1/consultas")
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content(appointmentBody(fixture, fixture.inicio())))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		long appointmentId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
				.readTree(created).get("id").asLong();

		java.time.OffsetDateTime cancellationBoundary = java.time.OffsetDateTime.now().plusMinutes(90);
		jdbcTemplate.update("""
				UPDATE tb_consultas
				SET data_hora_inicio = ?, data_hora_fim = ?
				WHERE id = ?
				""", cancellationBoundary, cancellationBoundary.plusMinutes(30), appointmentId);

		mockMvc.perform(post("/api/v1/consultas/{appointmentId}/cancelamento", appointmentId)
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"justificativa\":\"Solicitação do paciente\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELADA"))
				.andExpect(jsonPath("$.cancelamentoTardio").value(true))
				.andExpect(jsonPath("$.justificativaCancelamento").value("Solicitação do paciente"));

		mockMvc.perform(post("/api/v1/consultas/{appointmentId}/cancelamento", appointmentId)
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"justificativa\":\"Cancelamento repetido\"}"))
				.andExpect(status().isConflict());
	}

	@Test
	void semanticHistorySearchIsRestrictedToDoctorsAndAdminsAndAudited() throws Exception {
		ClinicFixture fixture = createClinicFixture(true);
		var receptionist = actor("reception@example.test", Role.ROLE_RECEPCAO);
		var doctor = actor("doctor@example.test", Role.ROLE_MEDICO);
		String appointment = mockMvc.perform(post("/api/v1/consultas")
					.with(csrf()).with(receptionist)
					.contentType(MediaType.APPLICATION_JSON)
					.content(appointmentBody(fixture, fixture.inicio())))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		long appointmentId = objectMapper.readTree(appointment).get("id").asLong();
		jdbcTemplate.update("""
				UPDATE tb_consultas
				SET data_hora_inicio = ?, data_hora_fim = ?, status = 'CONFIRMADA'
				WHERE id = ?
				""", java.time.OffsetDateTime.now().minusHours(1),
				java.time.OffsetDateTime.now().minusMinutes(30), appointmentId);
		String createdRecord = mockMvc.perform(post("/api/v1/prontuarios")
					.with(csrf()).with(doctor)
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"consultaId":%d,"queixaPrincipal":"Acompanhamento de alergia",
							 "anamnese":"%s",
							 "exameFisico":null,"diagnosticoCid10":"R51",
							 "condutaMedica":"Manter acompanhamento clínico."}
							""".formatted(appointmentId,
								"Anamnese autorizada. ".repeat(55)
									+ " HIDRATED_CHUNK_MARKER: alergia registrada a penicilina.")))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		org.assertj.core.api.Assertions.assertThat(objectMapper.readTree(createdRecord).path("anamnese").asText())
				.contains("HIDRATED_CHUNK_MARKER");
		long recordId = objectMapper.readTree(createdRecord).get("id").asLong();

		when(ragServiceClient.retrieveCandidates(fixture.pacienteId(), "Checar Alergias", List.of(recordId)))
				.thenReturn(new RagCandidateResponse(List.of(new SemanticHistoryCandidate(recordId, 2))));
		when(ragServiceClient.synthesize(eq(fixture.pacienteId()), eq("Checar Alergias"), anyList()))
				.thenReturn(new RagSynthesisResponse("Há alergia registrada a penicilina."));
		String body = "{\"pergunta\":\"Checar Alergias\"}";

		mockMvc.perform(post("/api/v1/pacientes/{patientId}/ia-search", fixture.pacienteId())
					.with(csrf()).with(actor("doctor@example.test", Role.ROLE_MEDICO))
					.contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.resposta").value("Há alergia registrada a penicilina."))
			.andExpect(jsonPath("$.fontes[0].consultaId").value(appointmentId));

		mockMvc.perform(post("/api/v1/pacientes/{patientId}/ia-search", fixture.pacienteId())
					.with(csrf()).with(actor("reception@example.test", Role.ROLE_RECEPCAO))
					.contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isForbidden());

		createActor("other-doctor@example.test", "444.555.666-77", Role.ROLE_MEDICO);
		mockMvc.perform(post("/api/v1/pacientes/{patientId}/ia-search", fixture.pacienteId())
					.with(csrf()).with(actor("other-doctor@example.test", Role.ROLE_MEDICO))
					.contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isForbidden());

		mockMvc.perform(post("/api/v1/pacientes/{patientId}/ia-search", fixture.pacienteId())
					.with(csrf()).with(actor("admin@example.test", Role.ROLE_ADMIN))
					.contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isOk());

		verify(ragServiceClient, times(2)).retrieveCandidates(
				fixture.pacienteId(), "Checar Alergias", List.of(recordId));
		verify(ragServiceClient, times(2)).synthesize(eq(fixture.pacienteId()), eq("Checar Alergias"),
				argThat(chunks -> chunks.size() == 1
						&& chunks.getFirst().texto().contains("HIDRATED_CHUNK_MARKER")));
		org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM tb_auditoria_lgpd WHERE acao = 'BUSCA_SEMANTICA_HISTORICO'", Long.class))
				.isEqualTo(2L);
	}

	@Test
	void semanticHistoryUsesSparseFallbackAndLimitsSynthesisToFiveAuthorizedChunks() throws Exception {
		ClinicFixture fixture = createClinicFixture(true);
		var receptionist = actor("reception@example.test", Role.ROLE_RECEPCAO);
		var doctor = actor("doctor@example.test", Role.ROLE_MEDICO);
		String appointment = mockMvc.perform(post("/api/v1/consultas")
					.with(csrf()).with(receptionist)
					.contentType(MediaType.APPLICATION_JSON)
					.content(appointmentBody(fixture, fixture.inicio())))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		long appointmentId = objectMapper.readTree(appointment).get("id").asLong();
		jdbcTemplate.update("""
				UPDATE tb_consultas
				SET data_hora_inicio = ?, data_hora_fim = ?, status = 'CONFIRMADA'
				WHERE id = ?
				""", java.time.OffsetDateTime.now().minusHours(1),
				java.time.OffsetDateTime.now().minusMinutes(30), appointmentId);
		String repeatedPrescription = "Amoxicilina 500mg 8/8h. ".repeat(300);
		String createdRecord = mockMvc.perform(post("/api/v1/prontuarios")
					.with(csrf()).with(doctor)
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"consultaId":%d,"queixaPrincipal":"Acompanhamento clínico",
							 "anamnese":"%s","diagnosticoCid10":"J44.9",
							 "condutaMedica":"Manter tratamento prescrito."}
							""".formatted(appointmentId, repeatedPrescription)))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		long recordId = objectMapper.readTree(createdRecord).get("id").asLong();
		String question = "Amoxicilina 500mg 8/8h";
		when(ragServiceClient.retrieveCandidates(fixture.pacienteId(), question, List.of(recordId)))
				.thenReturn(new RagCandidateResponse(List.of()));
		when(ragServiceClient.synthesize(eq(fixture.pacienteId()), eq(question), anyList()))
				.thenReturn(new RagSynthesisResponse("Prescrição localizada."));

		mockMvc.perform(post("/api/v1/pacientes/{patientId}/ia-search", fixture.pacienteId())
					.with(csrf()).with(doctor)
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"pergunta\":\"" + question + "\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.resposta").value("Prescrição localizada."))
			.andExpect(jsonPath("$.fontes[0].consultaId").value(appointmentId));

		verify(ragServiceClient).retrieveCandidates(fixture.pacienteId(), question, List.of(recordId));
		verify(ragServiceClient).synthesize(eq(fixture.pacienteId()), eq(question),
				argThat(chunks -> chunks.size() == 5
						&& chunks.stream().anyMatch(chunk -> chunk.texto().contains(question))));
		org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM tb_prontuarios WHERE id = ? AND paciente_id = ?",
				Long.class, recordId, fixture.pacienteId())).isEqualTo(1L);
		var lexicalCandidates = clinicalChunkFtsRepository.search(fixture.pacienteId(), question, 30);
		org.assertj.core.api.Assertions.assertThat(lexicalCandidates)
				.isNotEmpty()
				.allMatch(candidate -> candidate.prontuarioId() == recordId && candidate.chunkIndex() >= 0);
		org.assertj.core.api.Assertions.assertThat(
				clinicalChunkFtsRepository.search(fixture.pacienteId() + 1_000_000, question, 30)).isEmpty();
		String vector = jdbcTemplate.queryForObject("""
				SELECT search_vector::text FROM tb_prontuario_fts_index
				WHERE prontuario_id = ? ORDER BY chunk_index LIMIT 1
				""", String.class, recordId);
		org.assertj.core.api.Assertions.assertThat(vector).doesNotContain(question);

		clinicalChunkFtsRepository.replace(fixture.pacienteId(), recordId, List.of("FTS_UPDATE_MARKER"));
		org.assertj.core.api.Assertions.assertThat(
				clinicalChunkFtsRepository.search(fixture.pacienteId(), "FTS_UPDATE_MARKER", 30))
				.containsExactly(new com.microclinicplus.api.clinic.RrfRankerService.CandidateChunk(recordId, 0));
		org.assertj.core.api.Assertions.assertThat(
				clinicalChunkFtsRepository.search(fixture.pacienteId(), question, 30)).isEmpty();
		clinicalChunkFtsRepository.replace(fixture.pacienteId(), recordId, List.of());
		org.assertj.core.api.Assertions.assertThat(clinicalChunkFtsRepository.hasEntries(recordId)).isFalse();
		clinicalChunkFtsBackfill.run(new DefaultApplicationArguments());
		org.assertj.core.api.Assertions.assertThat(clinicalChunkFtsRepository.hasEntries(recordId)).isTrue();
		org.assertj.core.api.Assertions.assertThat(
				clinicalChunkFtsRepository.search(fixture.pacienteId(), question, 30))
				.isNotEmpty()
				.allMatch(candidate -> candidate.prontuarioId() == recordId && candidate.chunkIndex() >= 0);
	}

	private void assertRolePrivilege(String role, String table, String privilege, boolean expected) {
		Boolean granted = jdbcTemplate.queryForObject(
				"SELECT has_table_privilege(?, ?, ?)", Boolean.class, role, table, privilege);
		org.assertj.core.api.Assertions.assertThat(granted).isEqualTo(expected);
	}

	private JdbcTemplate migrationJdbcTemplate() {
		DriverManagerDataSource dataSource = new DriverManagerDataSource(
				postgres.getJdbcUrl(), "clinic_migration", "migration-test-password");
		return new JdbcTemplate(dataSource);
	}

	@Test
	void semanticHistoryRejectsForeignAndStaleCandidatesWithoutSynthesizing() throws Exception {
		ClinicFixture fixture = createClinicFixture(true);
		var receptionist = actor("reception@example.test", Role.ROLE_RECEPCAO);
		var doctor = actor("doctor@example.test", Role.ROLE_MEDICO);
		String localAppointment = mockMvc.perform(post("/api/v1/consultas")
					.with(csrf()).with(receptionist)
					.contentType(MediaType.APPLICATION_JSON)
					.content(appointmentBody(fixture, fixture.inicio())))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		long localAppointmentId = objectMapper.readTree(localAppointment).get("id").asLong();
		java.time.OffsetDateTime localStart = java.time.OffsetDateTime.now().minusHours(1);
		jdbcTemplate.update("""
				UPDATE tb_consultas
				SET data_hora_inicio = ?, data_hora_fim = ?, status = 'CONFIRMADA'
				WHERE id = ?
				""", localStart, localStart.plusMinutes(30), localAppointmentId);
		String localRecord = mockMvc.perform(post("/api/v1/prontuarios")
					.with(csrf()).with(doctor)
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"consultaId":%d,"queixaPrincipal":"Registro local",
							 "anamnese":"Histórico autorizado.","condutaMedica":"Acompanhamento."}
							""".formatted(localAppointmentId)))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		long localRecordId = objectMapper.readTree(localRecord).get("id").asLong();

		long otherPatientId = createPatient("935.411.347-80");
		java.time.OffsetDateTime otherAppointmentTime = fixture.inicio().plusHours(1);
		String otherAppointment = mockMvc.perform(post("/api/v1/consultas")
					.with(csrf()).with(receptionist)
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"pacienteId":%d,"medicoId":%d,"inicio":"%s","modalidade":"PARTICULAR"}
							""".formatted(otherPatientId, fixture.medicoId(), otherAppointmentTime)))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		long otherAppointmentId = objectMapper.readTree(otherAppointment).get("id").asLong();
		java.time.OffsetDateTime foreignStart = java.time.OffsetDateTime.now().minusHours(3);
		jdbcTemplate.update("""
				UPDATE tb_consultas
				SET data_hora_inicio = ?, data_hora_fim = ?, status = 'CONFIRMADA'
				WHERE id = ?
				""", foreignStart, foreignStart.plusMinutes(30), otherAppointmentId);
		String foreignRecord = mockMvc.perform(post("/api/v1/prontuarios")
					.with(csrf()).with(doctor)
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"consultaId":%d,"queixaPrincipal":"Registro externo",
							 "anamnese":"FOREIGN_RECORD_MARKER: não deve ser compartilhado.",
							 "condutaMedica":"Acompanhamento."}
							""".formatted(otherAppointmentId)))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		long foreignRecordId = objectMapper.readTree(foreignRecord).get("id").asLong();
		String question = "FOREIGN_RECORD_MARKER";
		when(ragServiceClient.retrieveCandidates(fixture.pacienteId(), question, List.of(localRecordId)))
				.thenReturn(new RagCandidateResponse(List.of(
						new SemanticHistoryCandidate(foreignRecordId, 0),
						new SemanticHistoryCandidate(Long.MAX_VALUE, 0))));

		String response = mockMvc.perform(post("/api/v1/pacientes/{patientId}/ia-search", fixture.pacienteId())
					.with(csrf()).with(doctor)
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"pergunta\":\"" + question + "\"}"))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();

		org.assertj.core.api.Assertions.assertThat(objectMapper.readTree(response).path("resposta").asText())
				.isEqualTo("Não há registros anteriores sobre a questão.");
		org.assertj.core.api.Assertions.assertThat(response).doesNotContain("FOREIGN_RECORD_MARKER");
		verify(ragServiceClient).retrieveCandidates(fixture.pacienteId(), question, List.of(localRecordId));
		verify(ragServiceClient, never()).synthesize(eq(fixture.pacienteId()), eq(question), anyList());
	}

	@Test
	void finalizedClinicalRecordIsEncryptedRestrictedAndSupportsAddendaWhileDebtBlocksBookings()
			throws Exception {
		ClinicFixture fixture = createClinicFixture(true);
		var receptionist = user("reception@example.test")
				.authorities(new SimpleGrantedAuthority(Role.ROLE_RECEPCAO.name()));
		var doctor = user("doctor@example.test")
				.authorities(new SimpleGrantedAuthority(Role.ROLE_MEDICO.name()));
		String created = mockMvc.perform(post("/api/v1/consultas")
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content(appointmentBody(fixture, fixture.inicio())))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		long appointmentId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
				.readTree(created).get("id").asLong();
		jdbcTemplate.update("""
				UPDATE tb_consultas
				SET data_hora_inicio = ?, data_hora_fim = ?, status = 'CONFIRMADA'
				WHERE id = ?
				""", java.time.OffsetDateTime.now().minusHours(1),
				java.time.OffsetDateTime.now().minusMinutes(30), appointmentId);

		String recordResponse = mockMvc.perform(post("/api/v1/prontuarios")
						.with(csrf()).with(doctor)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"consultaId":%d,"queixaPrincipal":"dor persistente",
								 "anamnese":"anamnese confidencial","exameFisico":"exame clínico",
								 "diagnosticoCid10":"R51","condutaMedica":"retorno em 30 dias"}
								""".formatted(appointmentId)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.finalizado").value(true))
				.andExpect(jsonPath("$.anamnese").value("anamnese confidencial"))
				.andReturn().getResponse().getContentAsString();
		long recordId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
				.readTree(recordResponse).get("id").asLong();
		String outboxPayload = jdbcTemplate.queryForObject(
				"SELECT payload FROM rag_outbox_events WHERE aggregate_id = ?",
				String.class, Long.toString(recordId));
		org.assertj.core.api.Assertions.assertThat(outboxPayload)
				.startsWith("v1:").doesNotContain("anamnese confidencial");
		String encryptedAnamnesis = jdbcTemplate.queryForObject(
				"SELECT anamnese_cifrada FROM tb_prontuarios WHERE id = ?", String.class, recordId);
		org.assertj.core.api.Assertions.assertThat(encryptedAnamnesis)
				.doesNotContain("anamnese confidencial");

		mockMvc.perform(post("/api/v1/prontuarios/{recordId}/adendos", recordId)
						.with(csrf()).with(doctor)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"texto\":\"Correção complementar\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.titulo").value("Correção complementar"));
		org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM rag_outbox_events WHERE aggregate_id = ?",
				Long.class, Long.toString(recordId))).isEqualTo(2L);
		org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
				"SELECT anamnese_cifrada FROM tb_prontuarios WHERE id = ?", String.class, recordId))
				.isEqualTo(encryptedAnamnesis);

		createActor("other-doctor@example.test", "444.555.666-77", Role.ROLE_MEDICO);
		mockMvc.perform(get("/api/v1/prontuarios/{recordId}", recordId)
						.with(user("other-doctor@example.test")
								.authorities(new SimpleGrantedAuthority(Role.ROLE_MEDICO.name()))))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/v1/prontuarios/{recordId}", recordId)
						.with(actor("patient@example.test", Role.ROLE_PACIENTE)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(recordId));

		createActor("other-patient@example.test", "555.666.777-88", Role.ROLE_PACIENTE);
		long otherPatientId = createPatient("935.411.347-80");
		jdbcTemplate.update("UPDATE tb_usuarios SET paciente_id = ? WHERE email = ?",
				otherPatientId, "other-patient@example.test");
		mockMvc.perform(get("/api/v1/prontuarios/{recordId}", recordId)
						.with(actor("other-patient@example.test", Role.ROLE_PACIENTE)))
				.andExpect(status().isForbidden());

		mockMvc.perform(post("/api/v1/financeiro/pagamentos")
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"consultaId":%d,"formaPagamento":"CONVENIO","valor":50.00}
								""".formatted(appointmentId)))
				.andExpect(status().isBadRequest());
		mockMvc.perform(post("/api/v1/financeiro/pagamentos")
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"consultaId":%d,"formaPagamento":"PIX","valor":201.00}
								""".formatted(appointmentId)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("O valor excede o saldo pendente da consulta."));
		mockMvc.perform(post("/api/v1/financeiro/pagamentos")
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"consultaId":%d,"formaPagamento":"PIX","valor":50.00}
								""".formatted(appointmentId)))
				.andExpect(status().isCreated());

		var nextAppointment = fixture.inicio().plusDays(7);
		mockMvc.perform(post("/api/v1/consultas")
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content(appointmentBody(fixture, nextAppointment)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(
						"Há uma consulta particular pendente de pagamento para este paciente."));

		mockMvc.perform(post("/api/v1/financeiro/pagamentos")
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"consultaId":%d,"formaPagamento":"PIX","valor":150.00}
								""".formatted(appointmentId)))
				.andExpect(status().isCreated());
		mockMvc.perform(post("/api/v1/consultas")
						.with(csrf()).with(receptionist)
						.contentType(MediaType.APPLICATION_JSON)
						.content(appointmentBody(fixture, nextAppointment)))
				.andExpect(status().isCreated());
	}

	private ClinicFixture createClinicFixture(boolean consent) throws Exception {
		createActor("admin@example.test", "111.222.333-44", Role.ROLE_ADMIN);
		createActor("reception@example.test", "222.333.444-55", Role.ROLE_RECEPCAO);
		UserAccount doctor = createActor("doctor@example.test", "333.444.555-66", Role.ROLE_MEDICO);
		createActor("patient@example.test", "666.777.888-99", Role.ROLE_PACIENTE);
		var admin = user("admin@example.test")
				.authorities(new SimpleGrantedAuthority(Role.ROLE_ADMIN.name()));
		String doctorProfile = mockMvc.perform(post("/api/v1/medicos")
						.with(csrf()).with(admin)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"usuarioId":%d,"crm":"CRM-12345","especialidade":"Clínica Médica",
								 "valorConsulta":200.00,"percentualRepasse":70.00}
								""".formatted(doctor.getId())))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		long doctorId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
				.readTree(doctorProfile).get("id").asLong();

		java.time.ZoneId zone = java.time.ZoneId.of("America/Sao_Paulo");
		java.time.OffsetDateTime start = java.time.LocalDate.now(zone).plusDays(2)
				.atTime(9, 0).atZone(zone).toOffsetDateTime();
		mockMvc.perform(put("/api/v1/medicos/{doctorId}/disponibilidade", doctorId)
						.with(csrf()).with(admin)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"horarios":[{"diaSemana":%d,"horaInicio":"08:00","horaFim":"12:00"}]}
								""".formatted(start.getDayOfWeek().getValue())))
				.andExpect(status().isNoContent());

		String patientResponse = mockMvc.perform(post("/api/v1/pacientes")
						.with(csrf())
						.with(user("reception@example.test")
								.authorities(new SimpleGrantedAuthority(Role.ROLE_RECEPCAO.name())))
						.contentType(MediaType.APPLICATION_JSON)
						.content(patientBody("529.982.247-25", "1990-05-12", consent, null, null)))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		long patientId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
				.readTree(patientResponse).get("id").asLong();
		jdbcTemplate.update("UPDATE tb_usuarios SET paciente_id = ? WHERE email = ?",
				patientId, "patient@example.test");
		return new ClinicFixture(patientId, doctorId, start);
	}

	private long createPatient(String cpf) throws Exception {
		String response = mockMvc.perform(post("/api/v1/pacientes")
						.with(csrf()).with(actor("reception@example.test", Role.ROLE_RECEPCAO))
						.contentType(MediaType.APPLICATION_JSON)
						.content(patientBody(cpf, "1990-05-12", true, null, null)))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		return com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
				.readTree(response).get("id").asLong();
	}

	private static org.springframework.test.web.servlet.request.RequestPostProcessor actor(String email, Role role) {
		return user(email).authorities(new SimpleGrantedAuthority(role.name()));
	}

	private record AccessRoute(String method, String path, String body, Set<Role> allowedRoles) {
	}

	private static String appointmentBody(ClinicFixture fixture, java.time.OffsetDateTime start) {
		return """
				{"pacienteId":%d,"medicoId":%d,"inicio":"%s","modalidade":"PARTICULAR"}
				""".formatted(fixture.pacienteId(), fixture.medicoId(), start);
	}

	private record ClinicFixture(long pacienteId, long medicoId, java.time.OffsetDateTime inicio) {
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
