CREATE TABLE tb_prontuarios (
    id BIGSERIAL PRIMARY KEY,
    consulta_id BIGINT NOT NULL UNIQUE REFERENCES tb_consultas(id),
    medico_id BIGINT NOT NULL REFERENCES tb_medicos(id),
    paciente_id BIGINT NOT NULL REFERENCES tb_pacientes(id),
    queixa_principal_cifrada TEXT NOT NULL,
    anamnese_cifrada TEXT NOT NULL,
    exame_fisico_cifrado TEXT,
    diagnostico_cid10_cifrado TEXT,
    conduta_medica_cifrada TEXT NOT NULL,
    finalizado BOOLEAN NOT NULL DEFAULT FALSE,
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    atualizado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finalizado_em TIMESTAMP WITH TIME ZONE
);

CREATE TABLE tb_adendos_prontuario (
    id BIGSERIAL PRIMARY KEY,
    prontuario_id BIGINT NOT NULL REFERENCES tb_prontuarios(id),
    medico_id BIGINT NOT NULL REFERENCES tb_medicos(id),
    texto_cifrado TEXT NOT NULL,
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE tb_prescricoes (
    id BIGSERIAL PRIMARY KEY,
    prontuario_id BIGINT NOT NULL REFERENCES tb_prontuarios(id),
    medicamento_cifrado TEXT NOT NULL,
    instrucoes_cifradas TEXT NOT NULL,
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE tb_solicitacoes_exames (
    id BIGSERIAL PRIMARY KEY,
    prontuario_id BIGINT NOT NULL REFERENCES tb_prontuarios(id),
    exame_cifrado TEXT NOT NULL,
    indicacao_cifrada TEXT,
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_prontuario_paciente_criado ON tb_prontuarios (paciente_id, criado_em DESC);
CREATE INDEX idx_adendo_prontuario_data ON tb_adendos_prontuario (prontuario_id, criado_em DESC);
