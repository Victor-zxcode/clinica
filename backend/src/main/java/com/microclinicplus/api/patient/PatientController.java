package com.microclinicplus.api.patient;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/pacientes")
@PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_MEDICO', 'ROLE_RECEPCAO')")
@Tag(name = "Pacientes", description = "Cadastro de pacientes e consentimento LGPD")
public class PatientController {

    private final PatientService patients;

    public PatientController(PatientService patients) {
        this.patients = patients;
    }

    @GetMapping
    @Operation(summary = "Lista pacientes com paginação")
    public Page<PatientResponse> list(
            @ParameterObject @PageableDefault(size = 20, sort = "nome") Pageable pageable,
            @RequestParam(required = false) String q,
            @RequestParam(required = false, defaultValue = "true") Boolean ativo,
            Authentication actor,
            HttpServletRequest request) {
        return patients.list(pageable, q, ativo, actor.getName(), request.getRemoteAddr());
    }

    @GetMapping("/me")
    @PreAuthorize("hasAuthority('ROLE_PACIENTE')")
    @Operation(summary = "Consulta o cadastro do próprio paciente")
    public PatientResponse ownProfile(Authentication actor, HttpServletRequest request) {
        return patients.ownProfile(actor.getName(), request.getRemoteAddr());
    }

    @GetMapping("/{patientId}")
    @Operation(summary = "Consulta os dados de um paciente")
    public PatientResponse get(
            @PathVariable long patientId,
            Authentication actor,
            HttpServletRequest request) {
        return patients.get(patientId, actor.getName(), request.getRemoteAddr());
    }

    @PostMapping
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_RECEPCAO')")
    @Operation(summary = "Cadastra paciente e registra o consentimento informado")
    public ResponseEntity<PatientResponse> create(
            @Valid @RequestBody PatientCreateRequest body,
            Authentication actor,
            HttpServletRequest request) {
        PatientResponse response = patients.create(body, actor.getName(), request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PutMapping("/{patientId}")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_RECEPCAO')")
    @Operation(summary = "Atualiza os dados cadastrais do paciente")
    public PatientResponse update(
            @PathVariable long patientId,
            @Valid @RequestBody PatientUpdateRequest body,
            Authentication actor,
            HttpServletRequest request) {
        return patients.update(patientId, body, actor.getName(), request.getRemoteAddr());
    }

    @PostMapping("/{patientId}/consentimento")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_RECEPCAO')")
    @Operation(summary = "Registra o aceite do termo de consentimento LGPD")
    public PatientResponse acceptConsent(
            @PathVariable long patientId,
            @Valid @RequestBody PatientConsentRequest body,
            Authentication actor,
            HttpServletRequest request) {
        return patients.acceptConsent(patientId, body, actor.getName(), request.getRemoteAddr());
    }

    @PostMapping("/me/consentimento")
    @PreAuthorize("hasAuthority('ROLE_PACIENTE')")
    @Operation(summary = "Registra o aceite LGPD do próprio paciente")
    public PatientResponse ownConsent(
            @Valid @RequestBody PatientConsentRequest body,
            Authentication actor,
            HttpServletRequest request) {
        PatientResponse profile = patients.ownProfile(actor.getName(), request.getRemoteAddr());
        return patients.acceptConsent(profile.id(), body, actor.getName(), request.getRemoteAddr());
    }

    @DeleteMapping("/{patientId}")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_RECEPCAO')")
    @Operation(summary = "Inativa um paciente sem remover seu histórico")
    public ResponseEntity<Void> deactivate(
            @PathVariable long patientId,
            Authentication actor,
            HttpServletRequest request) {
        patients.deactivate(patientId, actor.getName(), request.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }
}
