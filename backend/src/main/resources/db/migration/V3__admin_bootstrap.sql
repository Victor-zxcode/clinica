CREATE TABLE tb_admin_bootstrap (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    concluido BOOLEAN NOT NULL DEFAULT FALSE
);

INSERT INTO tb_admin_bootstrap (id, concluido) VALUES (1, FALSE);

CREATE UNIQUE INDEX uq_tb_usuarios_email_lower ON tb_usuarios (LOWER(email));
CREATE UNIQUE INDEX uq_tb_usuarios_cpf_normalized
    ON tb_usuarios (regexp_replace(cpf, '[^0-9]', '', 'g'));
