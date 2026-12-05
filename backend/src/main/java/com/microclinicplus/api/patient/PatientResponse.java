package com.microclinicplus.api.patient;

import java.time.Instant;
import java.time.LocalDate;

public record PatientResponse(
        Long id,
        String nome,
        String cpf,
        LocalDate dataNascimento,
        String telefone,
        String email,
        PatientAddressResponse endereco,
        String responsavelLegalNome,
        String responsavelLegalCpf,
        boolean termoLgpdAceito,
        Instant dataAceiteLgpd,
        String ipAceiteLgpd,
        boolean ativo,
        Instant criadoEm,
        Instant atualizadoEm) {
}
