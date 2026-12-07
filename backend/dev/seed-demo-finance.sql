-- Development-only financial and scheduling fixtures. Never run in production.
-- Required psql connection: database micro_clinicplus, user clinic, application_name set below.
DO $$
BEGIN
    IF current_database() <> 'micro_clinicplus'
            OR current_user <> 'clinic'
            OR current_setting('application_name') <> 'micro-clinicplus-finance-seed' THEN
        RAISE EXCEPTION 'Finance seed blocked: use the local micro_clinicplus database and explicit seed application name';
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM tb_pacientes
        WHERE ativo = TRUE AND termo_lgpd_aceito = TRUE
            AND email LIKE 'paciente%@example.invalid'
    ) THEN
        RAISE EXCEPTION 'Finance seed requires active, consented fictional patients from seed-demo-data.sql';
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM tb_usuarios
        WHERE role = 'ROLE_ADMIN' AND ativo = TRUE
    ) THEN
        RAISE EXCEPTION 'Finance seed requires an active local administrator account';
    END IF;
END;
$$;

BEGIN;

CREATE FUNCTION pg_temp.demo_finance_cpf(base_number BIGINT)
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

CREATE TEMPORARY TABLE demo_finance_staff (
    demo_number INTEGER PRIMARY KEY,
    display_name VARCHAR(120) NOT NULL,
    email VARCHAR(255) NOT NULL UNIQUE,
    crm VARCHAR(20) NOT NULL UNIQUE,
    specialty VARCHAR(100) NOT NULL,
    consultation_price NUMERIC(10, 2) NOT NULL,
    payout_percent NUMERIC(5, 2) NOT NULL
) ON COMMIT DROP;

INSERT INTO demo_finance_staff VALUES
    (1, 'Rafael Nogueira (Financeiro Demo)', 'demo.finance.medico01@example.invalid',
        'CRM-DEMO-001', 'Clínica Geral', 220.00, 70.00),
    (2, 'Camila Ribeiro (Financeiro Demo)', 'demo.finance.medico02@example.invalid',
        'CRM-DEMO-002', 'Pediatria', 250.00, 75.00),
    (3, 'Helena Carvalho (Financeiro Demo)', 'demo.finance.medico03@example.invalid',
        'CRM-DEMO-003', 'Cardiologia', 300.00, 80.00);

-- These active clinician profiles are visible to the app but cannot authenticate:
-- their random demo credentials are unavailable and their required TOTP is unset.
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
    staff.display_name,
    staff.email,
    pg_temp.demo_finance_cpf(910000100 + staff.demo_number),
    '$2b$12$hJhol4OhvgMKIO7BZFfODOHvstf0LfKw7lPmHx4g7qsehUfACarrK',
    'ROLE_MEDICO',
    TRUE,
    TRUE,
    NULL,
    0,
    NULL,
    CURRENT_TIMESTAMP - (staff.demo_number * INTERVAL '30 days')
FROM demo_finance_staff AS staff
ON CONFLICT (email) DO UPDATE SET
    nome = EXCLUDED.nome,
    cpf = EXCLUDED.cpf,
    senha_hash = EXCLUDED.senha_hash,
    role = EXCLUDED.role,
    ativo = TRUE,
    exige_2fa = TRUE,
    segredo_totp_2fa = NULL,
    tentativas_login_falhas = 0,
    bloqueado_ate = NULL;

INSERT INTO tb_medicos (usuario_id, crm, especialidade, valor_consulta, percentual_repasse)
SELECT account.id, staff.crm, staff.specialty, staff.consultation_price, staff.payout_percent
FROM demo_finance_staff AS staff
JOIN tb_usuarios AS account ON account.email = staff.email
ON CONFLICT (usuario_id) DO UPDATE SET
    crm = EXCLUDED.crm,
    especialidade = EXCLUDED.especialidade,
    valor_consulta = EXCLUDED.valor_consulta,
    percentual_repasse = EXCLUDED.percentual_repasse;

DELETE FROM tb_disponibilidade_medica AS availability
USING tb_medicos AS doctor
JOIN tb_usuarios AS account ON account.id = doctor.usuario_id
WHERE availability.medico_id = doctor.id
    AND account.email IN (SELECT email FROM demo_finance_staff);

INSERT INTO tb_disponibilidade_medica (medico_id, dia_semana, hora_inicio, hora_fim)
SELECT doctor.id, weekdays.day_number, TIME '09:00', TIME '17:00'
FROM demo_finance_staff AS staff
JOIN tb_usuarios AS account ON account.email = staff.email
JOIN tb_medicos AS doctor ON doctor.usuario_id = account.id
CROSS JOIN LATERAL (
    SELECT day_number
    FROM GENERATE_SERIES(1, 5) AS regular_days(day_number)
    UNION
    SELECT EXTRACT(ISODOW FROM CURRENT_DATE)::INTEGER
    WHERE EXTRACT(ISODOW FROM CURRENT_DATE) > 5
) AS weekdays;

CREATE TEMPORARY TABLE demo_finance_consultations (
    demo_number INTEGER NOT NULL,
    appointment_number INTEGER NOT NULL,
    appointment_id BIGINT NOT NULL UNIQUE,
    appointment_date DATE NOT NULL,
    appointment_status VARCHAR(30) NOT NULL,
    modality VARCHAR(30) NOT NULL,
    consultation_price NUMERIC(10, 2) NOT NULL,
    PRIMARY KEY (demo_number, appointment_number)
) ON COMMIT DROP;

WITH business_days AS (
    SELECT
        day_value::DATE AS appointment_date,
        ROW_NUMBER() OVER (ORDER BY day_value DESC)::INTEGER AS day_number
    FROM GENERATE_SERIES(
        CURRENT_DATE - INTERVAL '60 days',
        CURRENT_DATE,
        INTERVAL '1 day'
    ) AS days(day_value)
    WHERE EXTRACT(ISODOW FROM day_value) BETWEEN 1 AND 5
        OR day_value::DATE = CURRENT_DATE
),
fictional_patients AS (
    SELECT id, ROW_NUMBER() OVER (ORDER BY id)::INTEGER AS patient_number,
        COUNT(*) OVER ()::INTEGER AS patient_count
    FROM tb_pacientes
    WHERE ativo = TRUE AND termo_lgpd_aceito = TRUE
        AND email LIKE 'paciente%@example.invalid'
),
appointment_fixtures AS (
    SELECT
        staff.demo_number,
        staff.email,
        staff.consultation_price,
        appointment_numbers.appointment_number,
        business_days.appointment_date,
        CASE
            WHEN appointment_numbers.appointment_number % 19 = 0 THEN 'CANCELADA'
            WHEN appointment_numbers.appointment_number % 17 = 0 THEN 'FALTA'
            ELSE 'REALIZADA'
        END AS appointment_status,
        CASE WHEN appointment_numbers.appointment_number % 5 = 0
            THEN 'CONVENIO' ELSE 'PARTICULAR' END AS modality,
        fictional_patients.id AS patient_id
    FROM demo_finance_staff AS staff
    CROSS JOIN GENERATE_SERIES(1, 24) AS appointment_numbers(appointment_number)
    JOIN business_days
        ON business_days.day_number = appointment_numbers.appointment_number
    JOIN fictional_patients
        ON fictional_patients.patient_number =
            ((staff.demo_number * 7 + appointment_numbers.appointment_number * 13 - 1)
                % fictional_patients.patient_count) + 1
)
INSERT INTO tb_consultas (
    paciente_id,
    medico_id,
    data_hora_inicio,
    data_hora_fim,
    status,
    tipo_atendimento,
    valor_consulta,
    observacoes_recepcao,
    criado_por,
    criado_em
)
SELECT
    fixture.patient_id,
    doctor.id,
    (fixture.appointment_date
        + TIME '09:00'
        + ((fixture.appointment_number - 1) % 6) * INTERVAL '1 hour')
        AT TIME ZONE 'America/Sao_Paulo',
    (fixture.appointment_date
        + TIME '09:00'
        + ((fixture.appointment_number - 1) % 6) * INTERVAL '1 hour'
        + INTERVAL '30 minutes')
        AT TIME ZONE 'America/Sao_Paulo',
    fixture.appointment_status,
    fixture.modality,
    fixture.consultation_price,
    'SEED_FINANCE_V1 | medico=' || fixture.demo_number
        || ' | consulta=' || fixture.appointment_number,
    administrator.id,
    (fixture.appointment_date + TIME '08:00') AT TIME ZONE 'America/Sao_Paulo'
FROM appointment_fixtures AS fixture
JOIN tb_usuarios AS account ON account.email = fixture.email
JOIN tb_medicos AS doctor ON doctor.usuario_id = account.id
CROSS JOIN LATERAL (
    SELECT id FROM tb_usuarios
    WHERE role = 'ROLE_ADMIN' AND ativo = TRUE
    ORDER BY id
    LIMIT 1
) AS administrator
WHERE NOT EXISTS (
    SELECT 1 FROM tb_consultas AS existing
    WHERE existing.observacoes_recepcao =
        'SEED_FINANCE_V1 | medico=' || fixture.demo_number
            || ' | consulta=' || fixture.appointment_number
);

INSERT INTO demo_finance_consultations (
    demo_number,
    appointment_number,
    appointment_id,
    appointment_date,
    appointment_status,
    modality,
    consultation_price
)
SELECT
    staff.demo_number,
    appointment_numbers.appointment_number,
    appointment.id,
    (appointment.data_hora_inicio AT TIME ZONE 'America/Sao_Paulo')::DATE,
    appointment.status,
    appointment.tipo_atendimento,
    appointment.valor_consulta
FROM demo_finance_staff AS staff
CROSS JOIN GENERATE_SERIES(1, 24) AS appointment_numbers(appointment_number)
JOIN tb_usuarios AS account ON account.email = staff.email
JOIN tb_medicos AS doctor ON doctor.usuario_id = account.id
JOIN tb_consultas AS appointment
    ON appointment.medico_id = doctor.id
    AND appointment.observacoes_recepcao =
        'SEED_FINANCE_V1 | medico=' || staff.demo_number
            || ' | consulta=' || appointment_numbers.appointment_number;

INSERT INTO tb_pagamentos (
    consulta_id,
    forma_pagamento,
    valor,
    registrado_por,
    recebido_em,
    observacoes
)
SELECT
    consultation.appointment_id,
    CASE
        WHEN consultation.modality = 'CONVENIO' THEN 'CONVENIO'
        WHEN consultation.appointment_number % 4 = 0 THEN 'PIX'
        WHEN consultation.appointment_number % 4 = 1 THEN 'CARTAO_CREDITO'
        WHEN consultation.appointment_number % 4 = 2 THEN 'CARTAO_DEBITO'
        ELSE 'DINHEIRO'
    END,
    consultation.consultation_price,
    administrator.id,
    CASE
        WHEN consultation.appointment_date = CURRENT_DATE THEN CURRENT_TIMESTAMP
        ELSE (consultation.appointment_date + TIME '15:30') AT TIME ZONE 'America/Sao_Paulo'
    END,
    'SEED_FINANCE_V1 | consulta=' || consultation.appointment_id
FROM demo_finance_consultations AS consultation
CROSS JOIN LATERAL (
    SELECT id FROM tb_usuarios
    WHERE role = 'ROLE_ADMIN' AND ativo = TRUE
    ORDER BY id
    LIMIT 1
) AS administrator
WHERE consultation.appointment_status = 'REALIZADA'
    AND NOT EXISTS (
        SELECT 1 FROM tb_pagamentos AS existing
        WHERE existing.observacoes =
            'SEED_FINANCE_V1 | consulta=' || consultation.appointment_id
    );

COMMIT;

SELECT 'Médicos fictícios ativos sem autenticação habilitada' AS categoria,
    COUNT(*) AS quantidade
FROM tb_medicos AS doctor
JOIN tb_usuarios AS account ON account.id = doctor.usuario_id
WHERE account.email LIKE 'demo.finance.medico%@example.invalid'
UNION ALL
SELECT 'Consultas fictícias', COUNT(*)
FROM tb_consultas
WHERE observacoes_recepcao LIKE 'SEED_FINANCE_V1 |%'
UNION ALL
SELECT 'Pagamentos fictícios', COUNT(*)
FROM tb_pagamentos
WHERE observacoes LIKE 'SEED_FINANCE_V1 |%';
