package com.clinica.rag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.common.QuarkusTestResource;
import jakarta.inject.Inject;

@QuarkusTest
@QuarkusTestResource(PgVectorTestResource.class)
class HistoricoPacienteResourceTest {

    @TestHTTPResource("/internal/v1/prontuarios/embeddings")
    URI indexEndpoint;

    @Inject
    DataSource dataSource;

    @Test
    void indexingCreatesEmbeddingTableAndInternalRoutesRequireSharedToken() throws Exception {
        assertEquals(401, post(null).statusCode());
        assertEquals(401, post("incorrect-token").statusCode());
        assertEquals(400, post("test-internal-token").statusCode());

        assertEquals(204, post("test-internal-token", """
                {
                  "pacienteId":42,
                  "consultaId":99,
                  "dataConsulta":"2025-02-01",
                  "medicoNome":"Dra. Teste",
                  "queixaPrincipal":"Acompanhamento clínico",
                  "anamnese":"Relata melhora dos sintomas.",
                  "exameFisico":"Sem alterações relevantes.",
                  "diagnosticoCid10":"R51",
                  "condutaMedica":"Manter acompanhamento.",
                  "prescricoes":[],
                  "exames":[],
                  "adendos":[]
                }
                """).statusCode());

        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("""
                        SELECT COUNT(*) FROM tb_prontuario_embeddings
                        WHERE paciente_id = 42 AND consulta_id = 99
                        """)) {
            assertTrue(result.next());
            assertEquals(1, result.getInt(1));
        }
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("""
                        SELECT column_name FROM information_schema.columns
                        WHERE table_name = 'tb_prontuario_embeddings'
                        """)) {
            Set<String> columns = new HashSet<>();
            while (result.next()) {
                columns.add(result.getString(1));
            }
            assertTrue(columns.containsAll(Set.of(
                    "embedding_id", "embedding", "text", "paciente_id", "consulta_id", "data_consulta", "medico_nome")),
                    columns.toString());
        }
    }

    private HttpResponse<String> post(String token) throws IOException, InterruptedException {
        return post(token, "{}");
    }

    private HttpResponse<String> post(String token, String body) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(indexEndpoint)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("X-Internal-Token", token);
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}