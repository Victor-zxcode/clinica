package com.microclinicplus.api.patient;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.Locale;

import com.microclinicplus.api.auth.UserAccount;
import com.microclinicplus.api.auth.UserAccountRepository;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatientService {

    private static final String CPF_CONFLICT = "Já existe um cadastro com este CPF.";
    private static final String CPF_INVALID = "O CPF informado é inválido.";
    private static final String GUARDIAN_REQUIRED =
            "Pacientes menores de 18 anos precisam dos dados do responsável legal.";

    private final PatientRepository patients;
    private final PatientAuditRepository audits;
    private final UserAccountRepository users;
    private final Clock clock;

    public PatientService(
            PatientRepository patients,
            PatientAuditRepository audits,
            UserAccountRepository users,
            Clock clock) {
        this.patients = patients;
        this.audits = audits;
        this.users = users;
        this.clock = clock;
    }

    @Transactional
    public Page<PatientResponse> list(
            Pageable pageable,
            String search,
            Boolean active,
            String actorEmail,
            String ipAddress) {
        UserAccount actor = requireActor(actorEmail);
        String normalizedSearch = search == null || search.isBlank() ? "" : search.trim();
        Page<Patient> page = patients.search(normalizedSearch, normalizeCpf(normalizedSearch), active, pageable);
        recordAccesses(page.getContent(), actor.getId(), ipAddress);
        return page.map(PatientService::toResponse);
    }

    @Transactional
    public PatientResponse ownProfile(String actorEmail, String ipAddress) {
        UserAccount actor = requireActor(actorEmail);
        if (actor.getPacienteId() == null) {
            throw new PatientException(HttpStatus.FORBIDDEN, "A conta ainda não está vinculada a um cadastro de paciente.");
        }
        Patient patient = findPatient(actor.getPacienteId());
        recordAudit(actor.getId(), patient.getId(), "PACIENTE_ACESSOU_PROPRIO_CADASTRO", ipAddress);
        return toResponse(patient);
    }

    @Transactional
    public PatientResponse get(long patientId, String actorEmail, String ipAddress) {
        UserAccount actor = requireActor(actorEmail);
        Patient patient = findPatient(patientId);
        recordAudit(actor.getId(), patient.getId(), "PACIENTE_ACESSADO", ipAddress);
        return toResponse(patient);
    }

    @Transactional
    public PatientResponse create(
            PatientCreateRequest request,
            String actorEmail,
            String ipAddress) {
        UserAccount actor = requireActor(actorEmail);
        String normalizedCpf = normalizeCpf(request.cpf());
        validateCpf(normalizedCpf);
        validateGuardian(request.dataNascimento(), request.responsavelLegalNome(), request.responsavelLegalCpf());

        if (patients.existsByNormalizedCpf(normalizedCpf)
                || users.existsByNormalizedCpfAndNonPatientRole(normalizedCpf)) {
            throw new PatientException(HttpStatus.CONFLICT, CPF_CONFLICT);
        }

        Instant now = clock.instant();
        Patient patient = new Patient();
        applyPersonalData(
                patient,
                request.nome(),
                normalizedCpf,
                request.dataNascimento(),
                request.telefone(),
                request.email(),
                request.endereco(),
                request.responsavelLegalNome(),
                request.responsavelLegalCpf());
        patient.setAtivo(true);
        patient.setCriadoEm(now);
        patient.setAtualizadoEm(now);
        if (request.consentimentoAceito()) {
            patient.aceitarTermoLgpd(now, requireIp(ipAddress));
        }

        Patient saved;
        try {
            saved = patients.saveAndFlush(patient);
        } catch (DataIntegrityViolationException exception) {
            if (isPatientCpfUniqueViolation(exception)) {
                throw new PatientException(HttpStatus.CONFLICT, CPF_CONFLICT);
            }
            throw exception;
        }
        users.findPatientAccountByNormalizedCpf(normalizedCpf).ifPresent(patientAccount -> {
            patientAccount.setPaciente(saved);
            users.save(patientAccount);
        });
        recordAudit(actor.getId(), saved.getId(), "PACIENTE_CRIADO", ipAddress);
        if (saved.isTermoLgpdAceito()) {
            recordAudit(actor.getId(), saved.getId(), "CONSENTIMENTO_LGPD_REGISTRADO", ipAddress);
        }
        return toResponse(saved);
    }

    @Transactional
    public PatientResponse update(
            long patientId,
            PatientUpdateRequest request,
            String actorEmail,
            String ipAddress) {
        UserAccount actor = requireActor(actorEmail);
        Patient patient = findPatient(patientId);
        ensureActive(patient);

        String normalizedCpf = normalizeCpf(request.cpf());
        validateCpf(normalizedCpf);
        validateGuardian(request.dataNascimento(), request.responsavelLegalNome(), request.responsavelLegalCpf());
        if (patients.existsByNormalizedCpfAndIdNot(normalizedCpf, patientId)
                || users.existsByNormalizedCpfAndNonPatientRole(normalizedCpf)) {
            throw new PatientException(HttpStatus.CONFLICT, CPF_CONFLICT);
        }

        applyPersonalData(
                patient,
                request.nome(),
                normalizedCpf,
                request.dataNascimento(),
                request.telefone(),
                request.email(),
                request.endereco(),
                request.responsavelLegalNome(),
                request.responsavelLegalCpf());
        patient.setAtualizadoEm(clock.instant());
        Patient saved = patients.saveAndFlush(patient);
        recordAudit(actor.getId(), saved.getId(), "PACIENTE_ATUALIZADO", ipAddress);
        return toResponse(saved);
    }

    @Transactional
    public PatientResponse acceptConsent(
            long patientId,
            PatientConsentRequest request,
            String actorEmail,
            String ipAddress) {
        UserAccount actor = requireActor(actorEmail);
        Patient patient = findPatient(patientId);
        if (actor.getRole() == com.microclinicplus.api.auth.Role.ROLE_PACIENTE
                && (actor.getPacienteId() == null || !actor.getPacienteId().equals(patient.getId()))) {
            throw new PatientException(HttpStatus.FORBIDDEN, "Não é possível alterar o consentimento de outro paciente.");
        }
        ensureActive(patient);

        if (!request.aceito()) {
            throw new PatientException(HttpStatus.BAD_REQUEST, "O aceite do termo LGPD precisa ser confirmado.");
        }

        Instant now = clock.instant();
        patient.aceitarTermoLgpd(now, requireIp(ipAddress));
        patient.setAtualizadoEm(now);
        Patient saved = patients.saveAndFlush(patient);
        recordAudit(actor.getId(), saved.getId(), "CONSENTIMENTO_LGPD_REGISTRADO", ipAddress);
        return toResponse(saved);
    }

    @Transactional
    public void deactivate(long patientId, String actorEmail, String ipAddress) {
        UserAccount actor = requireActor(actorEmail);
        Patient patient = findPatient(patientId);
        ensureActive(patient);

        patient.setAtivo(false);
        patient.setAtualizadoEm(clock.instant());
        patients.saveAndFlush(patient);
        recordAudit(actor.getId(), patient.getId(), "PACIENTE_INATIVADO", ipAddress);
    }

    @Transactional(readOnly = true)
    public Page<PatientAuditResponse> audit(Long patientId, Pageable pageable) {
        Page<PatientAudit> page = patientId == null
                ? audits.findAll(pageable)
                : audits.findByPacienteIdOrderByDataHoraDesc(patientId, pageable);
        return page.map(PatientService::toAuditResponse);
    }

    private UserAccount requireActor(String actorEmail) {
        return users.findByEmailIgnoreCase(actorEmail)
                .orElseThrow(() -> new PatientException(
                        HttpStatus.UNAUTHORIZED,
                        "A sessão não corresponde a um usuário ativo."));
    }

    private Patient findPatient(long patientId) {
        return patients.findById(patientId)
                .orElseThrow(() -> new PatientException(HttpStatus.NOT_FOUND, "Paciente não encontrado."));
    }

    private static void ensureActive(Patient patient) {
        if (!patient.isAtivo()) {
            throw new PatientException(HttpStatus.CONFLICT, "O cadastro do paciente está inativo.");
        }
    }

    private void recordAccesses(Iterable<Patient> records, Long userId, String ipAddress) {
        for (Patient patient : records) {
            recordAudit(userId, patient.getId(), "PACIENTE_ACESSADO", ipAddress);
        }
    }

    private void recordAudit(Long userId, Long patientId, String action, String ipAddress) {
        audits.save(new PatientAudit(
                userId,
                patientId,
                action,
                null,
                requireIp(ipAddress),
                clock.instant()));
    }

    private static String requireIp(String ipAddress) {
        if (ipAddress == null || ipAddress.isBlank() || ipAddress.length() > 45) {
            throw new PatientException(HttpStatus.BAD_REQUEST, "Não foi possível registrar a origem da solicitação.");
        }
        return ipAddress;
    }

    private void validateGuardian(LocalDate birthDate, String guardianName, String guardianCpf) {
        boolean hasName = guardianName != null && !guardianName.isBlank();
        boolean hasCpf = guardianCpf != null && !guardianCpf.isBlank();
        boolean isMinor = Period.between(birthDate, LocalDate.now(clock)).getYears() < 18;

        if ((isMinor && (!hasName || !hasCpf)) || hasName != hasCpf) {
            throw new PatientException(HttpStatus.BAD_REQUEST, GUARDIAN_REQUIRED);
        }
        if (hasCpf && !isValidCpf(normalizeCpf(guardianCpf))) {
            throw new PatientException(HttpStatus.BAD_REQUEST, "O CPF do responsável legal é inválido.");
        }
    }

    private static void applyPersonalData(
            Patient patient,
            String name,
            String cpf,
            LocalDate birthDate,
            String phone,
            String email,
            PatientAddressRequest address,
            String guardianName,
            String guardianCpf) {
        patient.setNome(name.trim());
        patient.setCpf(formatCpf(cpf));
        patient.setDataNascimento(birthDate);
        patient.setTelefone(phone.trim());
        patient.setEmail(email == null || email.isBlank() ? null : email.trim());
        patient.setEnderecoLogradouro(address.logradouro().trim());
        patient.setEnderecoNumero(address.numero().trim());
        patient.setEnderecoComplemento(blankToNull(address.complemento()));
        patient.setEnderecoBairro(address.bairro().trim());
        patient.setEnderecoCidade(address.cidade().trim());
        patient.setEnderecoEstado(address.estado().toUpperCase(Locale.ROOT));
        patient.setEnderecoCep(address.cep().replaceAll("\\D", ""));
        patient.setResponsavelLegalNome(blankToNull(guardianName));
        patient.setResponsavelLegalCpf(
                guardianCpf == null || guardianCpf.isBlank() ? null : formatCpf(normalizeCpf(guardianCpf)));
    }

    private static PatientResponse toResponse(Patient patient) {
        return new PatientResponse(
                patient.getId(),
                patient.getNome(),
                patient.getCpf(),
                patient.getDataNascimento(),
                patient.getTelefone(),
                patient.getEmail(),
                new PatientAddressResponse(
                        patient.getEnderecoLogradouro(),
                        patient.getEnderecoNumero(),
                        patient.getEnderecoComplemento(),
                        patient.getEnderecoBairro(),
                        patient.getEnderecoCidade(),
                        patient.getEnderecoEstado(),
                        patient.getEnderecoCep()),
                patient.getResponsavelLegalNome(),
                patient.getResponsavelLegalCpf(),
                patient.isTermoLgpdAceito(),
                patient.getDataAceiteLgpd(),
                patient.getIpAceiteLgpd(),
                patient.isAtivo(),
                patient.getCriadoEm(),
                patient.getAtualizadoEm());
    }

    private static PatientAuditResponse toAuditResponse(PatientAudit audit) {
        return new PatientAuditResponse(
                audit.getId(),
                audit.getUsuarioId(),
                audit.getPapel(),
                audit.getPacienteId(),
                audit.getAcao(),
                audit.getDetalhes(),
                audit.getIpOrigem(),
                audit.getDataHora());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String normalizeCpf(String cpf) {
        return cpf.replaceAll("\\D", "");
    }

    private static boolean isPatientCpfUniqueViolation(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                return "uq_tb_pacientes_cpf_normalized".equals(violation.getConstraintName());
            }
        }
        return false;
    }

    private static String formatCpf(String digits) {
        return digits.substring(0, 3) + "." + digits.substring(3, 6) + "."
                + digits.substring(6, 9) + "-" + digits.substring(9);
    }

    private static void validateCpf(String cpf) {
        if (!isValidCpf(cpf)) {
            throw new PatientException(HttpStatus.BAD_REQUEST, CPF_INVALID);
        }
    }

    private static boolean isValidCpf(String cpf) {
        if (cpf == null || !cpf.matches("\\d{11}") || cpf.chars().distinct().count() == 1) {
            return false;
        }

        int firstDigit = calculateCpfDigit(cpf, 9);
        int secondDigit = calculateCpfDigit(cpf, 10);
        return cpf.charAt(9) - '0' == firstDigit && cpf.charAt(10) - '0' == secondDigit;
    }

    private static int calculateCpfDigit(String cpf, int length) {
        int sum = 0;
        for (int position = 0; position < length; position++) {
            sum += (cpf.charAt(position) - '0') * (length + 1 - position);
        }
        int remainder = (sum * 10) % 11;
        return remainder == 10 ? 0 : remainder;
    }
}
