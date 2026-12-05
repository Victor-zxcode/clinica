package com.microclinicplus.api.auth;

public enum Role {
    ROLE_ADMIN,
    ROLE_MEDICO,
    ROLE_RECEPCAO,
    ROLE_PACIENTE;

    public boolean requiresTwoFactor() {
        return this == ROLE_ADMIN || this == ROLE_MEDICO;
    }
}
