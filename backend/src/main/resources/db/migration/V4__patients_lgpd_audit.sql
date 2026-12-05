CREATE TABLE tb_pacientes (
    id BIGSERIAL PRIMARY KEY,
    nome VARCHAR(150) NOT NULL,
    cpf VARCHAR(14) NOT NULL,
    data_nascimento DATE NOT NULL,
    telefone VARCHAR(20) NOT NULL,
    email VARCHAR(150),
    endereco_logradouro VARCHAR(200) NOT NULL,
    endereco_numero VARCHAR(20) NOT NULL,
    endereco_complemento VARCHAR(100),
    endereco_bairro VARCHAR(100) NOT NULL,
    endereco_cidade VARCHAR(100) NOT NULL,
    endereco_estado CHAR(2) NOT NULL,
    endereco_cep VARCHAR(9) NOT NULL,
    responsavel_legal_nome VARCHAR(150),
    responsavel_legal_cpf VARCHAR(14),
    termo_lgpd_aceito BOOLEAN NOT NULL DEFAULT FALSE,
    data_aceite_lgpd TIMESTAMP WITH TIME ZONE,
    ip_aceite_lgpd VARCHAR(45),
    ativo BOOLEAN NOT NULL DEFAULT TRUE,
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    atualizado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_pacientes_cpf_digits CHECK (
        regexp_replace(cpf, '[^0-9]', '', 'g') ~ '^[0-9]{11}$'
    ),
    CONSTRAINT ck_pacientes_guardian_pair CHECK (
        (responsavel_legal_nome IS NULL AND responsavel_legal_cpf IS NULL)
        OR (responsavel_legal_nome IS NOT NULL AND responsavel_legal_cpf IS NOT NULL)
    ),
    CONSTRAINT ck_pacientes_guardian_cpf_digits CHECK (
        responsavel_legal_cpf IS NULL
        OR regexp_replace(responsavel_legal_cpf, '[^0-9]', '', 'g') ~ '^[0-9]{11}$'
    ),
    CONSTRAINT ck_pacientes_consent_metadata CHECK (
        NOT termo_lgpd_aceito
        OR (data_aceite_lgpd IS NOT NULL AND ip_aceite_lgpd IS NOT NULL)
    )
);

CREATE UNIQUE INDEX uq_tb_pacientes_cpf_normalized
    ON tb_pacientes (regexp_replace(cpf, '[^0-9]', '', 'g'));

CREATE INDEX idx_pacientes_nome ON tb_pacientes (nome);

CREATE TABLE tb_auditoria_lgpd (
    id BIGSERIAL PRIMARY KEY,
    usuario_id BIGINT NOT NULL REFERENCES tb_usuarios(id),
    paciente_id BIGINT NOT NULL REFERENCES tb_pacientes(id),
    acao VARCHAR(50) NOT NULL,
    detalhes TEXT,
    ip_origem VARCHAR(45) NOT NULL,
    data_hora TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_auditoria_paciente_data
    ON tb_auditoria_lgpd (paciente_id, data_hora DESC);

CREATE INDEX idx_auditoria_usuario_data
    ON tb_auditoria_lgpd (usuario_id, data_hora DESC);

CREATE FUNCTION impedir_alteracao_auditoria_lgpd()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Registros de auditoria LGPD são imutáveis';
END;
$$;

CREATE TRIGGER trg_auditoria_lgpd_immutable
    BEFORE UPDATE OR DELETE ON tb_auditoria_lgpd
    FOR EACH ROW EXECUTE FUNCTION impedir_alteracao_auditoria_lgpd();
