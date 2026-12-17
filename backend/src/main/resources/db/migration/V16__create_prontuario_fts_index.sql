CREATE TABLE tb_prontuario_fts_index (
    patient_id BIGINT NOT NULL REFERENCES tb_pacientes(id) ON DELETE CASCADE,
    prontuario_id BIGINT NOT NULL REFERENCES tb_prontuarios(id) ON DELETE CASCADE,
    chunk_index INTEGER NOT NULL CHECK (chunk_index >= 0),
    search_vector TSVECTOR NOT NULL,
    indexed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (prontuario_id, chunk_index)
);

CREATE INDEX idx_prontuario_fts_search_vector
    ON tb_prontuario_fts_index USING GIN (search_vector);

CREATE INDEX idx_prontuario_fts_patient_record
    ON tb_prontuario_fts_index (patient_id, prontuario_id, chunk_index);

REVOKE ALL ON TABLE tb_prontuario_fts_index FROM PUBLIC, rag_service_user;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE tb_prontuario_fts_index TO clinic_backend_user;