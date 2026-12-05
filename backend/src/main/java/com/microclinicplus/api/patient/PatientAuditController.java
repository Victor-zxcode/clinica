package com.microclinicplus.api.patient;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auditoria/pacientes")
@PreAuthorize("hasAuthority('ROLE_ADMIN')")
@Tag(name = "Auditoria LGPD", description = "Consulta de trilhas de auditoria de dados de pacientes")
public class PatientAuditController {

    private final PatientService patients;

    public PatientAuditController(PatientService patients) {
        this.patients = patients;
    }

    @GetMapping
    @Operation(summary = "Lista eventos de auditoria, opcionalmente filtrados por paciente")
    public Page<PatientAuditResponse> list(
            @RequestParam(required = false) Long pacienteId,
            @ParameterObject @PageableDefault(size = 50, sort = "dataHora") Pageable pageable) {
        return patients.audit(pacienteId, pageable);
    }
}
