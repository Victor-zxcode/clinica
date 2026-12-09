package com.microclinicplus.api.auth;

import java.util.List;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@DependsOnDatabaseInitialization
public class TotpSecretMigration implements InitializingBean {

    private final JdbcTemplate jdbcTemplate;
    private final TotpSecretCipher cipher;
    private final TransactionTemplate transactionTemplate;

    public TotpSecretMigration(
            JdbcTemplate jdbcTemplate,
            TotpSecretCipher cipher,
            PlatformTransactionManager transactionManager) {
        this.jdbcTemplate = jdbcTemplate;
        this.cipher = cipher;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public void afterPropertiesSet() {
        migrateLegacySecrets();
    }

    public void migrateLegacySecrets() {
        transactionTemplate.executeWithoutResult(status -> {
            List<StoredSecret> secrets = jdbcTemplate.query(
                    "SELECT id, segredo_totp_2fa FROM tb_usuarios "
                            + "WHERE segredo_totp_2fa IS NOT NULL FOR UPDATE",
                    (resultSet, rowNumber) -> new StoredSecret(
                            resultSet.getLong("id"),
                            resultSet.getString("segredo_totp_2fa")));

            for (StoredSecret storedSecret : secrets) {
                if (cipher.hasEncryptionPrefix(storedSecret.value())) {
                    cipher.decrypt(storedSecret.value());
                    continue;
                }

                String encrypted = cipher.encrypt(storedSecret.value());
                int updated = jdbcTemplate.update(
                        "UPDATE tb_usuarios SET segredo_totp_2fa = ? "
                                + "WHERE id = ? AND segredo_totp_2fa = ?",
                        encrypted,
                        storedSecret.id(),
                        storedSecret.value());
                if (updated != 1) {
                    throw new IllegalStateException("Could not migrate a legacy TOTP secret.");
                }
            }
        });
    }

    private record StoredSecret(long id, String value) {
    }
}