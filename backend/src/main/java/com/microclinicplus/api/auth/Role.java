package com.microclinicplus.api.auth;

public enum Role {
    ROLE_ADMIN,
    ROLE_MEDICO,
    ROLE_RECEPCAO,
    ROLE_PACIENTE,
    ROLE_DEV;

    public boolean requiresTwoFactor() {
        return this == ROLE_ADMIN || this == ROLE_MEDICO || this == ROLE_DEV;
    }
}
