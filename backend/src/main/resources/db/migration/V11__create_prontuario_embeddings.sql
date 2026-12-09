CREATE TABLE IF NOT EXISTS tb_prontuario_embeddings (
    embedding_id UUID PRIMARY KEY,
    embedding vector(768) NOT NULL,
    text TEXT,
    paciente_id BIGINT NOT NULL REFERENCES tb_pacientes(id),
    consulta_id BIGINT NOT NULL REFERENCES tb_consultas(id),
    data_consulta VARCHAR(10) NOT NULL,
    medico_nome VARCHAR(150) NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_embeddings_paciente
    ON tb_prontuario_embeddings(paciente_id);