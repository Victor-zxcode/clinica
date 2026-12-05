CREATE TABLE tb_medicos (
    id BIGSERIAL PRIMARY KEY,
    usuario_id BIGINT NOT NULL UNIQUE REFERENCES tb_usuarios(id),
    crm VARCHAR(20) NOT NULL UNIQUE,
    especialidade VARCHAR(100) NOT NULL,
    valor_consulta NUMERIC(10, 2) NOT NULL CHECK (valor_consulta >= 0),
    percentual_repasse NUMERIC(5, 2) NOT NULL DEFAULT 70.00
        CHECK (percentual_repasse BETWEEN 0 AND 100)
);

CREATE TABLE tb_disponibilidade_medica (
    id BIGSERIAL PRIMARY KEY,
    medico_id BIGINT NOT NULL REFERENCES tb_medicos(id),
    dia_semana SMALLINT NOT NULL CHECK (dia_semana BETWEEN 1 AND 7),
    hora_inicio TIME NOT NULL,
    hora_fim TIME NOT NULL,
    CONSTRAINT ck_disponibilidade_intervalo CHECK (hora_inicio < hora_fim),
    CONSTRAINT uq_disponibilidade_medico_inicio UNIQUE (medico_id, dia_semana, hora_inicio)
);

CREATE TABLE tb_consultas (
    id BIGSERIAL PRIMARY KEY,
    paciente_id BIGINT NOT NULL REFERENCES tb_pacientes(id),
    medico_id BIGINT NOT NULL REFERENCES tb_medicos(id),
    data_hora_inicio TIMESTAMP WITH TIME ZONE NOT NULL,
    data_hora_fim TIMESTAMP WITH TIME ZONE NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'AGENDADA'
        CHECK (status IN ('AGENDADA', 'CONFIRMADA', 'REALIZADA', 'CANCELADA', 'FALTA')),
    tipo_atendimento VARCHAR(30) NOT NULL
        CHECK (tipo_atendimento IN ('PARTICULAR', 'CONVENIO')),
    valor_consulta NUMERIC(10, 2) NOT NULL CHECK (valor_consulta >= 0),
    observacoes_recepcao TEXT,
    justificativa_cancelamento TEXT,
    cancelamento_tardio BOOLEAN NOT NULL DEFAULT FALSE,
    criado_por BIGINT NOT NULL REFERENCES tb_usuarios(id),
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_consulta_intervalo CHECK (
        data_hora_fim = data_hora_inicio + INTERVAL '30 minutes'
    )
);

CREATE EXTENSION IF NOT EXISTS btree_gist;

ALTER TABLE tb_consultas
    ADD CONSTRAINT ex_consulta_medico_sem_sobreposicao
    EXCLUDE USING gist (
        medico_id WITH =,
        tstzrange(data_hora_inicio, data_hora_fim, '[)') WITH &&
    )
    WHERE (status <> 'CANCELADA');

CREATE INDEX idx_consultas_medico_inicio ON tb_consultas (medico_id, data_hora_inicio);
CREATE INDEX idx_consultas_paciente_inicio ON tb_consultas (paciente_id, data_hora_inicio);

ALTER TABLE tb_usuarios
    ADD COLUMN paciente_id BIGINT REFERENCES tb_pacientes(id);

CREATE UNIQUE INDEX uq_usuarios_paciente ON tb_usuarios (paciente_id)
    WHERE paciente_id IS NOT NULL;

UPDATE tb_usuarios AS usuario
SET paciente_id = paciente.id
FROM tb_pacientes AS paciente
WHERE usuario.role = 'ROLE_PACIENTE'
  AND regexp_replace(usuario.cpf, '[^0-9]', '', 'g')
      = regexp_replace(paciente.cpf, '[^0-9]', '', 'g');
