-- Development-only fictional data. Never run this script in a shared or production database.
-- Required psql connection: database micro_clinicplus, user clinic, application_name set below.
DO $$
BEGIN
    IF current_database() <> 'micro_clinicplus'
            OR current_user <> 'clinic'
            OR current_setting('application_name') <> 'micro-clinicplus-demo-seed' THEN
        RAISE EXCEPTION 'Demo seed blocked: use the local micro_clinicplus database and explicit seed application name';
    END IF;
END;
$$;

BEGIN;

CREATE FUNCTION pg_temp.demo_cpf(base_number BIGINT)
RETURNS VARCHAR(14)
LANGUAGE plpgsql
IMMUTABLE
AS $$
DECLARE
    digits TEXT := LPAD(base_number::TEXT, 9, '0');
    weighted_sum INTEGER;
    check_digit INTEGER;
    position INTEGER;
    digit_index INTEGER;
BEGIN
    FOR digit_index IN 0..1 LOOP
        weighted_sum := 0;
        FOR position IN 1..(9 + digit_index) LOOP
            weighted_sum := weighted_sum
                    + SUBSTRING(digits FROM position FOR 1)::INTEGER
                    * (11 + digit_index - position);
        END LOOP;
        check_digit := (weighted_sum * 10) % 11;
        IF check_digit = 10 THEN
            check_digit := 0;
        END IF;
        digits := digits || check_digit::TEXT;
    END LOOP;

    RETURN SUBSTRING(digits FROM 1 FOR 3) || '.'
            || SUBSTRING(digits FROM 4 FOR 3) || '.'
            || SUBSTRING(digits FROM 7 FOR 3) || '-'
            || SUBSTRING(digits FROM 10 FOR 2);
END;
$$;

UPDATE tb_usuarios AS demo_user
SET cpf = pg_temp.demo_cpf(920000000 + sample.id)
FROM GENERATE_SERIES(1, 16) AS sample(id)
WHERE demo_user.email = 'demo.' || CASE
    WHEN sample.id <= 2 THEN 'admin'
    WHEN sample.id <= 7 THEN 'medico'
    WHEN sample.id <= 11 THEN 'recepcao'
    ELSE 'paciente'
END || LPAD(sample.id::TEXT, 2, '0') || '@example.invalid'
  AND demo_user.ativo = FALSE;

WITH numbered_users AS (
    SELECT id, role, ROW_NUMBER() OVER (PARTITION BY role ORDER BY id) AS position
    FROM tb_usuarios
)
UPDATE tb_usuarios AS account
SET nome = CASE account.role
    WHEN 'ROLE_ADMIN' THEN 'Helena Martins'
    WHEN 'ROLE_MEDICO' THEN 'Rafael Nogueira'
    WHEN 'ROLE_RECEPCAO' THEN 'Camila Ribeiro'
    ELSE 'Mariana Costa'
END || ' (Demo ' || LPAD(numbered_users.position::TEXT, 2, '0') || ')'
FROM numbered_users
WHERE account.id = numbered_users.id;

UPDATE tb_pacientes AS demo_patient
SET nome = CASE sample.id % 12
        WHEN 0 THEN 'Ana Clara Martins'
        WHEN 1 THEN 'Bruno Almeida'
        WHEN 2 THEN 'Camila Nogueira'
        WHEN 3 THEN 'Daniela Ribeiro'
        WHEN 4 THEN 'Eduardo Costa'
        WHEN 5 THEN 'Fernanda Barros'
        WHEN 6 THEN 'Gabriel Moreira'
        WHEN 7 THEN 'Helena Carvalho'
        WHEN 8 THEN 'Igor Ferreira'
        WHEN 9 THEN 'Juliana Mendes'
        WHEN 10 THEN 'Lucas Azevedo'
        ELSE 'Mariana Teixeira'
    END || ' Demo ' || LPAD(sample.id::TEXT, 3, '0'),
    cpf = pg_temp.demo_cpf(930000000 + sample.id),
    responsavel_legal_cpf = CASE
        WHEN sample.id % 8 = 0 THEN pg_temp.demo_cpf(940000000 + sample.id)
        ELSE NULL
    END
FROM GENERATE_SERIES(1, 80) AS sample(id)
WHERE demo_patient.email = 'paciente' || LPAD(sample.id::TEXT, 3, '0') || '@example.invalid';

-- These accounts have random, unavailable passwords and remain inactive.
-- No demo account can be used to sign in or provision real users.
INSERT INTO tb_usuarios (
    nome,
    email,
    cpf,
    senha_hash,
    role,
    ativo,
    exige_2fa,
    segredo_totp_2fa,
    tentativas_login_falhas,
    bloqueado_ate,
    criado_em
)
SELECT
    CASE sample.role
        WHEN 'ROLE_ADMIN' THEN 'Helena Martins'
        WHEN 'ROLE_MEDICO' THEN 'Rafael Nogueira'
        WHEN 'ROLE_RECEPCAO' THEN 'Camila Ribeiro'
        ELSE 'Mariana Costa'
    END || ' (Demo ' || LPAD(sample.id::TEXT, 2, '0') || ')',
    sample.email,
    pg_temp.demo_cpf(920000000 + sample.id),
    '$2b$12$hJhol4OhvgMKIO7BZFfODOHvstf0LfKw7lPmHx4g7qsehUfACarrK',
    sample.role,
    FALSE,
    sample.role IN ('ROLE_ADMIN', 'ROLE_MEDICO'),
    NULL,
    0,
    NULL,
    CURRENT_TIMESTAMP - (sample.id * INTERVAL '1 day')
FROM (
    SELECT
        id,
        'demo.' || CASE
            WHEN id <= 2 THEN 'admin'
            WHEN id <= 7 THEN 'medico'
            WHEN id <= 11 THEN 'recepcao'
            ELSE 'paciente'
        END || LPAD(id::TEXT, 2, '0') || '@example.invalid' AS email,
        CASE
            WHEN id <= 2 THEN 'ROLE_ADMIN'
            WHEN id <= 7 THEN 'ROLE_MEDICO'
            WHEN id <= 11 THEN 'ROLE_RECEPCAO'
            ELSE 'ROLE_PACIENTE'
        END AS role
    FROM GENERATE_SERIES(1, 16) AS id
) AS sample
ON CONFLICT DO NOTHING;

CREATE TEMPORARY TABLE demo_seed_users AS
SELECT id, email, role
FROM tb_usuarios
WHERE email LIKE 'demo.%@example.invalid';

-- Historical, expired and revoked sessions exercise the complete table schema
-- without creating a valid refresh token.
INSERT INTO tb_sessoes_refresh_token (
    usuario_id,
    refresh_token_hash,
    user_agent,
    ip_origem,
    expira_em,
    revogado,
    criado_em
)
SELECT
    demo_user.id,
    MD5(demo_user.email || ':' || session_number || ':demo-a')
        || MD5(demo_user.email || ':' || session_number || ':demo-b'),
    'Micro-ClinicPlus fictitious seed session',
    '192.0.2.' || ((demo_user.id % 200) + 1)::TEXT,
    CURRENT_TIMESTAMP - (session_number * INTERVAL '1 day'),
    TRUE,
    CURRENT_TIMESTAMP - ((session_number + 8) * INTERVAL '1 day')
FROM demo_seed_users AS demo_user
CROSS JOIN GENERATE_SERIES(1, 4) AS sessions(session_number)
ON CONFLICT (refresh_token_hash) DO NOTHING;

INSERT INTO tb_pacientes (
    nome,
    cpf,
    data_nascimento,
    telefone,
    email,
    endereco_logradouro,
    endereco_numero,
    endereco_complemento,
    endereco_bairro,
    endereco_cidade,
    endereco_estado,
    endereco_cep,
    responsavel_legal_nome,
    responsavel_legal_cpf,
    termo_lgpd_aceito,
    data_aceite_lgpd,
    ip_aceite_lgpd,
    ativo,
    criado_em,
    atualizado_em
)
SELECT
    CASE sample.id % 12
        WHEN 0 THEN 'Ana Clara Martins'
        WHEN 1 THEN 'Bruno Almeida'
        WHEN 2 THEN 'Camila Nogueira'
        WHEN 3 THEN 'Daniela Ribeiro'
        WHEN 4 THEN 'Eduardo Costa'
        WHEN 5 THEN 'Fernanda Barros'
        WHEN 6 THEN 'Gabriel Moreira'
        WHEN 7 THEN 'Helena Carvalho'
        WHEN 8 THEN 'Igor Ferreira'
        WHEN 9 THEN 'Juliana Mendes'
        WHEN 10 THEN 'Lucas Azevedo'
        ELSE 'Mariana Teixeira'
    END || ' Demo ' || LPAD(sample.id::TEXT, 3, '0'),
    pg_temp.demo_cpf(930000000 + sample.id),
    CASE
        WHEN sample.id % 8 = 0
            THEN CURRENT_DATE - MAKE_INTERVAL(years => 5 + sample.id % 13, days => sample.id % 27)
        ELSE CURRENT_DATE - MAKE_INTERVAL(years => 18 + sample.id % 63, days => sample.id % 27)
    END,
    '+55 11 90000-' || LPAD(sample.id::TEXT, 4, '0'),
    'paciente' || LPAD(sample.id::TEXT, 3, '0') || '@example.invalid',
    'Rua Exemplo Fictícia',
    sample.id::TEXT,
    CASE WHEN sample.id % 3 = 0 THEN 'Bloco ' || (sample.id % 12 + 1)::TEXT ELSE NULL END,
    'Bairro Demonstração',
    CASE sample.id % 4
        WHEN 0 THEN 'São Paulo'
        WHEN 1 THEN 'Campinas'
        WHEN 2 THEN 'Santos'
        ELSE 'Sorocaba'
    END,
    'SP',
    LPAD((10000000 + sample.id)::TEXT, 8, '0'),
    CASE WHEN sample.id % 8 = 0 THEN 'Responsável Demonstração ' || LPAD(sample.id::TEXT, 3, '0') ELSE NULL END,
    CASE WHEN sample.id % 8 = 0 THEN pg_temp.demo_cpf(940000000 + sample.id) ELSE NULL END,
    sample.id % 6 <> 0,
    CASE WHEN sample.id % 6 <> 0
        THEN CURRENT_TIMESTAMP - ((sample.id % 120) * INTERVAL '1 day')
        ELSE NULL
    END,
    CASE WHEN sample.id % 6 <> 0 THEN '198.51.100.' || (sample.id % 200 + 1)::TEXT ELSE NULL END,
    sample.id % 19 <> 0,
    CURRENT_TIMESTAMP - ((sample.id % 120) * INTERVAL '1 day'),
    CURRENT_TIMESTAMP - ((sample.id % 105) * INTERVAL '1 day')
FROM GENERATE_SERIES(1, 80) AS sample(id)
ON CONFLICT DO NOTHING;

UPDATE tb_usuarios AS patient_account
SET cpf = patient.cpf,
    paciente_id = patient.id,
    nome = patient.nome
FROM tb_pacientes AS patient
WHERE patient_account.role = 'ROLE_PACIENTE'
  AND patient_account.email LIKE 'demo.paciente%@example.invalid'
  AND patient.email = 'paciente'
      || LPAD(SUBSTRING(patient_account.email FROM 'paciente([0-9]+)')::INTEGER::TEXT, 3, '0')
      || '@example.invalid';

CREATE TEMPORARY TABLE demo_seed_patients AS
SELECT id, email
FROM tb_pacientes
WHERE email LIKE 'paciente%@example.invalid';

-- Each fictional patient receives access, update and consent audit examples.
INSERT INTO tb_auditoria_lgpd (
    usuario_id,
    paciente_id,
    acao,
    detalhes,
    ip_origem,
    data_hora
)
SELECT
    CASE event.action_number
        WHEN 1 THEN (
            SELECT id FROM demo_seed_users
            WHERE role = 'ROLE_RECEPCAO' ORDER BY email LIMIT 1
        )
        WHEN 2 THEN (
            SELECT id FROM demo_seed_users
            WHERE role = 'ROLE_ADMIN' ORDER BY email LIMIT 1
        )
        ELSE (
            SELECT id FROM demo_seed_users
            WHERE role = 'ROLE_RECEPCAO' ORDER BY email DESC LIMIT 1
        )
    END,
    demo_patient.id,
    event.action,
    'SEED_DEMO_V1 | paciente_id=' || demo_patient.id
        || ' | evento=' || event.action_number,
    '203.0.113.' || ((demo_patient.id + event.action_number) % 200 + 1)::TEXT,
    CURRENT_TIMESTAMP
        - ((demo_patient.id % 85 + event.action_number) * INTERVAL '1 day')
FROM demo_seed_patients AS demo_patient
CROSS JOIN (
    VALUES
        (1, 'DADO_PESSOAL_ACESSADO'),
        (2, 'DADO_PESSOAL_ATUALIZADO'),
        (3, 'CONSENTIMENTO_VERIFICADO')
) AS event(action_number, action)
WHERE NOT EXISTS (
    SELECT 1
    FROM tb_auditoria_lgpd AS existing
    WHERE existing.paciente_id = demo_patient.id
        AND existing.detalhes = 'SEED_DEMO_V1 | paciente_id=' || demo_patient.id
            || ' | evento=' || event.action_number
);

COMMIT;

SELECT 'Usuários demo inativos' AS categoria, COUNT(*) AS quantidade
FROM demo_seed_users
UNION ALL
SELECT 'Pacientes fictícios', COUNT(*)
FROM demo_seed_patients
UNION ALL
SELECT 'Sessões antigas revogadas', COUNT(*)
FROM tb_sessoes_refresh_token AS session
JOIN demo_seed_users AS demo_user ON demo_user.id = session.usuario_id
WHERE session.user_agent = 'Micro-ClinicPlus fictitious seed session'
UNION ALL
SELECT 'Eventos de auditoria fictícios', COUNT(*)
FROM tb_auditoria_lgpd
WHERE detalhes LIKE 'SEED_DEMO_V1 |%';
