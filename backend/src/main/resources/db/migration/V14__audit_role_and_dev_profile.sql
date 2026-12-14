ALTER TABLE tb_auditoria_lgpd
    ADD COLUMN papel VARCHAR(30);

ALTER TABLE tb_auditoria_lgpd
    DISABLE TRIGGER trg_auditoria_lgpd_immutable;

UPDATE tb_auditoria_lgpd AS auditoria
SET papel = usuario.role
FROM tb_usuarios AS usuario
WHERE usuario.id = auditoria.usuario_id;

ALTER TABLE tb_auditoria_lgpd
    ALTER COLUMN papel SET NOT NULL;

ALTER TABLE tb_auditoria_lgpd
    ENABLE TRIGGER trg_auditoria_lgpd_immutable;

CREATE FUNCTION preencher_papel_auditoria_lgpd()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    SELECT role INTO NEW.papel
    FROM tb_usuarios
    WHERE id = NEW.usuario_id;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_auditoria_lgpd_papel
    BEFORE INSERT ON tb_auditoria_lgpd
    FOR EACH ROW EXECUTE FUNCTION preencher_papel_auditoria_lgpd();