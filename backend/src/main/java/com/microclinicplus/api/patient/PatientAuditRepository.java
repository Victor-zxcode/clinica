package com.microclinicplus.api.patient;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PatientAuditRepository extends JpaRepository<PatientAudit, Long> {

    Page<PatientAudit> findByPacienteIdOrderByDataHoraDesc(Long pacienteId, Pageable pageable);
}
