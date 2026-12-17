package com.microclinicplus.api.clinic;

import java.util.List;
import java.util.stream.IntStream;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ClinicalChunkFtsRepository {

    private static final int MAX_RESULTS = 30;
    private static final String INSERT_SQL = """
            INSERT INTO tb_prontuario_fts_index (patient_id, prontuario_id, chunk_index, search_vector)
            VALUES (?, ?, ?, to_tsvector('simple', ?))
            """;

    private final JdbcTemplate jdbc;

    public ClinicalChunkFtsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void replace(long patientId, long prontuarioId, List<String> chunks) {
        jdbc.update("DELETE FROM tb_prontuario_fts_index WHERE prontuario_id = ?", prontuarioId);
        List<IndexedChunk> indexedChunks = IntStream.range(0, chunks.size())
                .mapToObj(index -> new IndexedChunk(index, chunks.get(index)))
                .toList();
        jdbc.batchUpdate(INSERT_SQL, indexedChunks, Math.max(indexedChunks.size(), 1), (statement, chunk) -> {
            statement.setLong(1, patientId);
            statement.setLong(2, prontuarioId);
            statement.setInt(3, chunk.index());
            statement.setString(4, chunk.text());
        });
    }

    public List<RrfRankerService.CandidateChunk> search(long patientId, String question, int requestedLimit) {
        int limit = Math.min(Math.max(requestedLimit, 0), MAX_RESULTS);
        if (limit == 0 || question == null || question.isBlank()) {
            return List.of();
        }

        return jdbc.query("""
                WITH search_query AS (
                    SELECT plainto_tsquery('simple', ?) AS terms
                )
                SELECT fts.prontuario_id, fts.chunk_index
                FROM tb_prontuario_fts_index fts
                JOIN tb_prontuarios record
                  ON record.id = fts.prontuario_id
                 AND record.paciente_id = fts.patient_id
                CROSS JOIN search_query search_terms
                WHERE fts.patient_id = ?
                  AND fts.search_vector @@ search_terms.terms
                ORDER BY ts_rank_cd(fts.search_vector, search_terms.terms) DESC,
                         fts.prontuario_id ASC,
                         fts.chunk_index ASC
                LIMIT ?
                """, (rs, row) -> new RrfRankerService.CandidateChunk(
                        rs.getLong("prontuario_id"), rs.getInt("chunk_index")),
                question.trim(), patientId, limit);
    }

    public boolean hasEntries(long prontuarioId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM tb_prontuario_fts_index WHERE prontuario_id = ?
                )
                """, Boolean.class, prontuarioId));
    }

    private record IndexedChunk(int index, String text) {
    }
}