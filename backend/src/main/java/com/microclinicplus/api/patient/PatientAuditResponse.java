package com.microclinicplus.api.patient;

import java.time.Instant;

public record PatientAuditResponse(
        Long id,
        Long usuarioId,
        String papel,
        Long pacienteId,
        String acao,
        String detalhes,
        String ipOrigem,
        Instant dataHora) {
}
