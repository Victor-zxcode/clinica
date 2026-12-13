TRUNCATE TABLE tb_prontuario_embeddings;

DROP INDEX IF EXISTS idx_embeddings_paciente;

ALTER TABLE tb_prontuario_embeddings
    DROP COLUMN IF EXISTS text,
    DROP COLUMN IF EXISTS paciente_id,
    DROP COLUMN IF EXISTS consulta_id,
    DROP COLUMN IF EXISTS data_consulta,
    DROP COLUMN IF EXISTS medico_nome,
    ADD COLUMN prontuario_id BIGINT NOT NULL REFERENCES tb_prontuarios(id) ON DELETE CASCADE,
    ADD COLUMN chunk_index INTEGER NOT NULL CHECK (chunk_index >= 0);

CREATE UNIQUE INDEX idx_prontuario_embeddings_lookup
    ON tb_prontuario_embeddings (prontuario_id, chunk_index);

CREATE INDEX idx_prontuario_embeddings_vector
    ON tb_prontuario_embeddings USING hnsw (embedding vector_cosine_ops);

INSERT INTO rag_outbox_events (
    id, aggregate_type, aggregate_id, payload, status, attempt_count, max_attempts,
    next_retry_at, created_at, updated_at
)
SELECT gen_random_uuid(), 'PRONTUARIO', prontuario.id::text, 'BACKFILL', 'PENDING', 0, 5,
       clock_timestamp(), clock_timestamp(), clock_timestamp()
FROM tb_prontuarios AS prontuario;