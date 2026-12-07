package com.microclinicplus.api.patient;

import java.time.LocalDate;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PatientCreateRequest(
        @NotBlank @Size(max = 150) String nome,
        @NotBlank @Pattern(regexp = "(\\d{11}|\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2})") String cpf,
        @NotNull @Past LocalDate dataNascimento,
        @NotBlank @Pattern(regexp = "(?=.{10,20}$)(?=(?:\\D*\\d){10,15}\\D*$)\\+?[0-9\\s().-]+") String telefone,
        @Email @Size(max = 150) String email,
        @NotNull @Valid PatientAddressRequest endereco,
        @Size(max = 150) String responsavelLegalNome,
        @Pattern(regexp = "(|\\d{11}|\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2})") String responsavelLegalCpf,
        @NotNull Boolean consentimentoAceito) {
}
