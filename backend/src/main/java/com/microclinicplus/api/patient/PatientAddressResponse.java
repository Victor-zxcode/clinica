package com.microclinicplus.api.patient;

public record PatientAddressResponse(
        String logradouro,
        String numero,
        String complemento,
        String bairro,
        String cidade,
        String estado,
        String cep) {
}
