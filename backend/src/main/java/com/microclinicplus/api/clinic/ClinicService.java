package com.microclinicplus.api.clinic;

import static com.microclinicplus.api.clinic.ClinicContracts.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.microclinicplus.api.auth.Role;
import com.microclinicplus.api.auth.UserAccount;
import com.microclinicplus.api.auth.UserAccountRepository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ClinicService {

    private static final String PATIENT_NOT_FOUND = "Paciente não encontrado ou inativo.";
    private final JdbcTemplate jdbc;
    private final UserAccountRepository users;
    private final MedicalDataCipher cipher;
    private final RagOutboxService outboxService;
    private final RagServiceClient ragServiceClient;
    private final ClinicalChunkFtsIndexer clinicalChunkFtsIndexer;
    private final ClinicalChunkLexicalRanker lexicalRanker;
    private final RrfRankerService rrfRanker;
    private final ZoneId clinicZone;

    public ClinicService(
            JdbcTemplate jdbc,
            UserAccountRepository users,
            MedicalDataCipher cipher,
            RagOutboxService outboxService,
            RagServiceClient ragServiceClient,
            ClinicalChunkFtsIndexer clinicalChunkFtsIndexer,
            ClinicalChunkLexicalRanker lexicalRanker,
            RrfRankerService rrfRanker,
            @Value("${app.clinic.time-zone:America/Sao_Paulo}") String clinicTimeZone) {
        this.jdbc = jdbc;
        this.users = users;
        this.cipher = cipher;
        this.outboxService = outboxService;
        this.ragServiceClient = ragServiceClient;
        this.clinicalChunkFtsIndexer = clinicalChunkFtsIndexer;
        this.lexicalRanker = lexicalRanker;
        this.rrfRanker = rrfRanker;
        this.clinicZone = ZoneId.of(clinicTimeZone);
    }

    @Transactional(readOnly = true)
    public List<DoctorResponse> doctors(String actorEmail, Role role) {
        String sql = """
                SELECT m.id, m.usuario_id, u.nome, m.crm, m.especialidade,
                       m.valor_consulta, m.percentual_repasse
                FROM tb_medicos m
                JOIN tb_usuarios u ON u.id = m.usuario_id
                WHERE u.ativo = TRUE
                """;
        if (role == Role.ROLE_MEDICO) {
            sql += " AND u.email = ?";
            return jdbc.query(sql + " ORDER BY u.nome", doctorMapper(), actorEmail);
        }
        return jdbc.query(sql + " ORDER BY u.nome", doctorMapper());
    }

    @Transactional
    public DoctorResponse saveDoctor(DoctorRequest request) {
        UserAccount user = users.findById(request.usuarioId())
                .filter(account -> account.isAtivo()
                        && (account.getRole() == Role.ROLE_MEDICO || account.getRole() == Role.ROLE_DEV))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "O usuário informado não é um médico ativo."));
        try {
            jdbc.update("""
                    INSERT INTO tb_medicos (usuario_id, crm, especialidade, valor_consulta, percentual_repasse)
                    VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT (usuario_id) DO UPDATE SET
                        crm = EXCLUDED.crm,
                        especialidade = EXCLUDED.especialidade,
                        valor_consulta = EXCLUDED.valor_consulta,
                        percentual_repasse = EXCLUDED.percentual_repasse
                    """, request.usuarioId(), request.crm().trim(), request.especialidade().trim(),
                    request.valorConsulta(), request.percentualRepasse());
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "CRM já cadastrado para outro médico.", exception);
        }
        return jdbc.queryForObject("""
                SELECT m.id, m.usuario_id, u.nome, m.crm, m.especialidade,
                       m.valor_consulta, m.percentual_repasse
                FROM tb_medicos m JOIN tb_usuarios u ON u.id = m.usuario_id
                WHERE m.usuario_id = ?
                """, doctorMapper(), user.getId());
    }

    @Transactional
    public void replaceAvailability(long doctorId, AvailabilityRequest request) {
        requireDoctor(doctorId);
        for (int index = 0; index < request.horarios().size(); index++) {
            AvailabilitySlotRequest slot = request.horarios().get(index);
            if (slot.diaSemana() < 1 || slot.diaSemana() > 7
                    || !slot.horaInicio().isBefore(slot.horaFim())
                    || !onHalfHour(slot.horaInicio()) || !onHalfHour(slot.horaFim())) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Horários precisam usar dias de 1 a 7 e intervalos em blocos de 30 minutos.");
            }
            for (int next = index + 1; next < request.horarios().size(); next++) {
                AvailabilitySlotRequest other = request.horarios().get(next);
                if (slot.diaSemana().equals(other.diaSemana())
                        && slot.horaInicio().isBefore(other.horaFim())
                        && other.horaInicio().isBefore(slot.horaFim())) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Horários semanais não podem se sobrepor.");
                }
            }
        }
        jdbc.update("DELETE FROM tb_disponibilidade_medica WHERE medico_id = ?", doctorId);
        for (AvailabilitySlotRequest slot : request.horarios()) {
            jdbc.update("""
                    INSERT INTO tb_disponibilidade_medica (medico_id, dia_semana, hora_inicio, hora_fim)
                    VALUES (?, ?, ?, ?)
                    """, doctorId, slot.diaSemana(), slot.horaInicio(), slot.horaFim());
        }
    }

    @Transactional
    public List<TimeSlotResponse> availability(long doctorId, LocalDate date, String actorEmail, Role role, String ip) {
        requireDoctor(doctorId);
        if (role == Role.ROLE_MEDICO) {
            Long ownerId = jdbc.queryForObject("SELECT usuario_id FROM tb_medicos WHERE id = ?", Long.class, doctorId);
            Long actorId = requireActor(actorEmail).getId();
            if (!actorId.equals(ownerId)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Agenda fora do perfil deste médico.");
            }
        }
        if (date.isBefore(LocalDate.now(clinicZone))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Não é possível consultar datas passadas.");
        }
        int dayOfWeek = date.getDayOfWeek().getValue();
        List<Map<String, Object>> schedules = jdbc.queryForList("""
                SELECT hora_inicio, hora_fim FROM tb_disponibilidade_medica
                WHERE medico_id = ? AND dia_semana = ? ORDER BY hora_inicio
                """, doctorId, dayOfWeek);
        OffsetDateTime from = date.atStartOfDay(clinicZone).toOffsetDateTime();
        OffsetDateTime to = date.plusDays(1).atStartOfDay(clinicZone).toOffsetDateTime();
        List<AppointmentResponse> booked = jdbc.query("""
                SELECT c.*, p.nome AS paciente_nome, u.nome AS medico_nome
                FROM tb_consultas c
                JOIN tb_pacientes p ON p.id = c.paciente_id
                JOIN tb_medicos m ON m.id = c.medico_id
                JOIN tb_usuarios u ON u.id = m.usuario_id
                WHERE c.medico_id = ? AND c.data_hora_inicio >= ? AND c.data_hora_inicio < ?
                  AND c.status <> 'CANCELADA'
                ORDER BY c.data_hora_inicio
                """, appointmentMapper(), doctorId, from, to);
        List<TimeSlotResponse> slots = new ArrayList<>();
        UserAccount actor = requireActor(actorEmail);
        for (Map<String, Object> schedule : schedules) {
            LocalTime start = asLocalTime(schedule.get("hora_inicio"));
            LocalTime end = asLocalTime(schedule.get("hora_fim"));
            while (!start.plusMinutes(30).isAfter(end)) {
                OffsetDateTime slotStart = date.atTime(start).atZone(clinicZone).toOffsetDateTime();
                OffsetDateTime slotEnd = slotStart.plusMinutes(30);
                AppointmentResponse match = booked.stream()
                        .filter(appointment -> appointment.inicio().equals(slotStart))
                        .findFirst().orElse(null);
                if (match != null) {
                    audit(actor.getId(), match.pacienteId(), "CONSULTA_ACESSADA", ip);
                }
                boolean available = match == null && slotStart.isAfter(OffsetDateTime.now(clinicZone));
                slots.add(new TimeSlotResponse(slotStart, slotEnd, available, match));
                start = start.plusMinutes(30);
            }
        }
        return slots;
    }

    @Transactional
    public AppointmentResponse book(AppointmentRequest request, String actorEmail, String ip) {
        UserAccount actor = requireActor(actorEmail);
        PatientSummary patient = jdbc.query("""
                SELECT id, ativo, termo_lgpd_aceito FROM tb_pacientes WHERE id = ?
                """, rs -> rs.next()
                ? new PatientSummary(rs.getLong("id"), rs.getBoolean("ativo"), rs.getBoolean("termo_lgpd_aceito"))
                : null, request.pacienteId());
        if (patient == null || !patient.active()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, PATIENT_NOT_FOUND);
        }
        if (!patient.consentAccepted()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "O paciente precisa aceitar o termo LGPD antes do agendamento.");
        }
        DoctorResponse doctor = requireDoctor(request.medicoId());
        OffsetDateTime start = request.inicio().withOffsetSameInstant(clinicZone.getRules()
                .getOffset(request.inicio().toInstant()));
        OffsetDateTime end = start.plusMinutes(30);
        if (!start.isAfter(OffsetDateTime.now()) || start.getMinute() % 30 != 0
                || start.getSecond() != 0 || start.getNano() != 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "O agendamento deve ser futuro e iniciar em um bloco de 30 minutos.");
        }
        boolean withinSchedule = Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM tb_disponibilidade_medica
                    WHERE medico_id = ? AND dia_semana = ?
                      AND hora_inicio <= ? AND hora_fim >= ?
                )
                """, Boolean.class, doctor.id(), start.atZoneSameInstant(clinicZone).getDayOfWeek().getValue(),
                start.atZoneSameInstant(clinicZone).toLocalTime(),
                end.atZoneSameInstant(clinicZone).toLocalTime()));
        if (!withinSchedule) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "O médico não atende nesse horário.");
        }
        if ("PARTICULAR".equals(request.modalidade()) && hasOutstandingPrivateDebt(patient.id())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Há uma consulta particular pendente de pagamento para este paciente.");
        }
        try {
            Long id = jdbc.queryForObject("""
                    INSERT INTO tb_consultas (
                        paciente_id, medico_id, data_hora_inicio, data_hora_fim,
                        tipo_atendimento, valor_consulta, observacoes_recepcao, criado_por
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    RETURNING id
                    """, Long.class, patient.id(), doctor.id(), start, end, request.modalidade(),
                    doctor.valorConsulta(), blankToNull(request.observacoes()), actor.getId());
            audit(actor.getId(), patient.id(), "CONSULTA_AGENDADA", ip);
            return appointment(id);
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "O horário já está ocupado.", exception);
        }
    }

    @Transactional
    public List<AppointmentResponse> appointments(
            LocalDate from,
            LocalDate to,
            Long doctorId,
            String actorEmail,
            Role role,
            String ip) {
        if (from == null || to == null || to.isBefore(from)
                || Duration.between(from.atStartOfDay(), to.plusDays(1).atStartOfDay()).toDays() > 366) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Informe um período de até 366 dias.");
        }
        UserAccount actor = requireActor(actorEmail);
        StringBuilder sql = new StringBuilder("""
                SELECT c.*, p.nome AS paciente_nome, u.nome AS medico_nome
                FROM tb_consultas c
                JOIN tb_pacientes p ON p.id = c.paciente_id
                JOIN tb_medicos m ON m.id = c.medico_id
                JOIN tb_usuarios u ON u.id = m.usuario_id
                WHERE c.data_hora_inicio >= ? AND c.data_hora_inicio < ?
                """);
        List<Object> parameters = new ArrayList<>();
        parameters.add(from.atStartOfDay(clinicZone).toOffsetDateTime());
        parameters.add(to.plusDays(1).atStartOfDay(clinicZone).toOffsetDateTime());
        if (role == Role.ROLE_MEDICO) {
            sql.append(" AND m.usuario_id = ?");
            parameters.add(actor.getId());
        } else if (role == Role.ROLE_PACIENTE) {
            if (actor.getPacienteId() == null) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A conta ainda não está vinculada a um paciente.");
            }
            sql.append(" AND c.paciente_id = ?");
            parameters.add(actor.getPacienteId());
        } else if (doctorId != null) {
            sql.append(" AND c.medico_id = ?");
            parameters.add(doctorId);
        }
        sql.append(" ORDER BY c.data_hora_inicio");
        List<AppointmentResponse> result = jdbc.query(sql.toString(), appointmentMapper(), parameters.toArray());
        if (!result.isEmpty()) {
            for (AppointmentResponse item : result) {
                audit(actor.getId(), item.pacienteId(), "CONSULTA_ACESSADA", ip);
            }
        }
        return result;
    }

    @Transactional
    public AppointmentResponse cancel(long appointmentId, String reason, String actorEmail, String ip) {
        UserAccount actor = requireActor(actorEmail);
        AppointmentResponse appointment = appointment(appointmentId);
        ensureAppointmentAccess(appointment, actor);
        if (!List.of("AGENDADA", "CONFIRMADA").contains(appointment.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A consulta não pode mais ser cancelada.");
        }
        boolean late = Duration.between(OffsetDateTime.now(), appointment.inicio()).toMinutes() < 120;
        jdbc.update("""
                UPDATE tb_consultas SET status = 'CANCELADA', justificativa_cancelamento = ?,
                    cancelamento_tardio = ? WHERE id = ?
                """, reason.trim(), late, appointmentId);
        audit(actor.getId(), appointment.pacienteId(), "CONSULTA_CANCELADA", ip);
        return appointment(appointmentId);
    }

    @Transactional
    public AppointmentResponse updateAppointmentStatus(
            long appointmentId,
            String status,
            String actorEmail,
            Role role,
            String ip) {
        UserAccount actor = requireActor(actorEmail);
        AppointmentResponse appointment = appointment(appointmentId);
        ensureAppointmentAccess(appointment, actor);
        if ((role == Role.ROLE_MEDICO || role == Role.ROLE_DEV)
                && !List.of("REALIZADA", "FALTA").contains(status)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "O médico só pode concluir ou registrar falta.");
        }
        if (role != Role.ROLE_MEDICO && role != Role.ROLE_DEV && !List.of("CONFIRMADA").contains(status)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Esse perfil não pode concluir o atendimento.");
        }
        if (!List.of("AGENDADA", "CONFIRMADA").contains(appointment.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A consulta não permite essa alteração de status.");
        }
        if (List.of("REALIZADA", "FALTA").contains(status)
                && appointment.fim().isAfter(OffsetDateTime.now())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "O horário da consulta ainda não terminou.");
        }
        jdbc.update("UPDATE tb_consultas SET status = ? WHERE id = ?", status, appointmentId);
        audit(actor.getId(), appointment.pacienteId(), "CONSULTA_" + status, ip);
        return appointment(appointmentId);
    }

    @Transactional
    public ClinicalDocumentResponse createClinicalRecord(
            MedicalRecordRequest request,
            String actorEmail,
            String ip) {
        UserAccount actor = requireActor(actorEmail);
        AppointmentResponse appointment = appointment(request.consultaId());
        ensureAppointmentAccess(appointment, actor);
        if (actor.getRole() != Role.ROLE_MEDICO && actor.getRole() != Role.ROLE_DEV) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Somente o médico responsável pode registrar o prontuário.");
        }
        if (!"CONFIRMADA".equals(appointment.status()) || appointment.fim().isAfter(OffsetDateTime.now())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "O prontuário só pode ser registrado após o horário confirmado.");
        }
        Long doctorId = jdbc.queryForObject(
                "SELECT id FROM tb_medicos WHERE usuario_id = ?", Long.class, actor.getId());
        try {
            Long id = jdbc.queryForObject("""
                    INSERT INTO tb_prontuarios (
                        consulta_id, medico_id, paciente_id, queixa_principal_cifrada,
                        anamnese_cifrada, exame_fisico_cifrado, diagnostico_cid10_cifrado,
                        conduta_medica_cifrada, finalizado, finalizado_em
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, TRUE, CURRENT_TIMESTAMP)
                    RETURNING id
                    """, Long.class, appointment.id(), doctorId, appointment.pacienteId(),
                    cipher.encrypt(request.queixaPrincipal()), cipher.encrypt(request.anamnese()),
                    cipher.encrypt(request.exameFisico()), cipher.encrypt(request.diagnosticoCid10()),
                    cipher.encrypt(request.condutaMedica()));
            jdbc.update("UPDATE tb_consultas SET status = 'REALIZADA' WHERE id = ?", appointment.id());
            audit(actor.getId(), appointment.pacienteId(), "PRONTUARIO_REGISTRADO", ip);
            ClinicalDocumentResponse document = clinicalDocument(id, actor, ip);
            scheduleRagIndex(document);
            return document;
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Esta consulta já possui um prontuário registrado.", exception);
        }
    }

    @Transactional
    public ClinicalDocumentResponse clinicalRecord(
            long recordId,
            String actorEmail,
            String ip) {
        UserAccount actor = requireActor(actorEmail);
        authorizeClinicalAccess(recordId, actor);
        Long patientId = jdbc.queryForObject(
                "SELECT paciente_id FROM tb_prontuarios WHERE id = ?", Long.class, recordId);
        audit(actor.getId(), patientId, "PRONTUARIO_ACESSADO", ip);
        return clinicalDocument(recordId, actor, ip);
    }

    @Transactional
    public List<ClinicalDocumentResponse> clinicalRecords(String actorEmail, String ip) {
        UserAccount actor = requireActor(actorEmail);
        String sql;
        Object ownerId;
        if (actor.getRole() == Role.ROLE_MEDICO || actor.getRole() == Role.ROLE_DEV) {
            sql = """
                    SELECT r.id FROM tb_prontuarios r
                    JOIN tb_medicos m ON m.id = r.medico_id
                    WHERE m.usuario_id = ? ORDER BY r.criado_em DESC
                    """;
            ownerId = actor.getId();
        } else if (actor.getRole() == Role.ROLE_PACIENTE && actor.getPacienteId() != null) {
            sql = "SELECT id FROM tb_prontuarios WHERE paciente_id = ? ORDER BY criado_em DESC";
            ownerId = actor.getPacienteId();
        } else {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Perfil sem acesso ao prontuário clínico.");
        }
        List<Long> recordIds = jdbc.query(sql, (rs, row) -> rs.getLong(1), ownerId);
        List<ClinicalDocumentResponse> documents = new ArrayList<>();
        for (Long id : recordIds) {
            authorizeClinicalAccess(id, actor);
            audit(actor.getId(), clinicalPatientId(id), "PRONTUARIO_ACESSADO", ip);
            documents.add(clinicalDocument(id, actor, ip));
        }
        return documents;
    }

    @Transactional
    public ClinicalDocumentResponse clinicalRecordByAppointment(
            long appointmentId,
            String actorEmail,
            String ip) {
        UserAccount actor = requireActor(actorEmail);
        AppointmentResponse appointment = appointment(appointmentId);
        ensureAppointmentAccess(appointment, actor);
        List<Long> ids = jdbc.query(
                "SELECT id FROM tb_prontuarios WHERE consulta_id = ?",
                (rs, row) -> rs.getLong(1), appointmentId);
        if (ids.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Prontuário não encontrado.");
        }
        return clinicalRecord(ids.getFirst(), actorEmail, ip);
    }

    @Transactional
    public SemanticHistorySearchResponse searchPatientHistory(
            long patientId,
            String question,
            String actorEmail,
            String ip) {
        HistorySearchContext context = authorizeHistorySearch(patientId, actorEmail, ip);
        List<Long> patientRecordIds = authorizedHistoryRecordIds(context);
        Map<Long, ClinicalDocumentResponse> documentsByRecord = new LinkedHashMap<>();
        List<RagIndexRequest> lexicalRecords = new ArrayList<>();
        for (Long recordId : patientRecordIds) {
            ClinicalDocumentResponse document = authorizedHistoryDocument(recordId, context);
            if (document != null) {
                documentsByRecord.put(recordId, document);
                lexicalRecords.add(RagIndexRequest.from(document));
            }
        }
        if (documentsByRecord.isEmpty()) {
            return noHistoryRecords();
        }
        List<SemanticHistoryCandidate> candidates = ragServiceClient
                .retrieveCandidates(context.patientId(), question, List.copyOf(documentsByRecord.keySet()))
                .candidatos();

        List<RrfRankerService.CandidateChunk> denseRank = new ArrayList<>();
        Set<SemanticHistoryCandidate> seenCandidates = new HashSet<>();
        for (SemanticHistoryCandidate candidate : candidates) {
            if (candidate == null || candidate.prontuarioId() == null || candidate.prontuarioId() <= 0
                    || candidate.chunkIndex() == null || candidate.chunkIndex() < 0
                    || !seenCandidates.add(candidate)) {
                continue;
            }
            denseRank.add(new RrfRankerService.CandidateChunk(
                    candidate.prontuarioId(), candidate.chunkIndex()));
        }

        Map<Long, List<String>> chunksByRecord = new LinkedHashMap<>();
        List<RrfRankerService.CandidateChunk> authorizedDenseRank = new ArrayList<>();
        for (RrfRankerService.CandidateChunk candidate : denseRank) {
            ClinicalDocumentResponse document = documentsByRecord.get(candidate.prontuarioId());
            if (document == null) {
                continue;
            }
            List<String> chunks = chunksByRecord.get(candidate.prontuarioId());
            if (chunks == null) {
                chunks = ClinicalChunkHydrator.split(RagIndexRequest.from(document));
                chunksByRecord.put(candidate.prontuarioId(), chunks);
            }
            if (candidate.chunkIndex() < chunks.size()) {
                authorizedDenseRank.add(candidate);
            }
        }

        List<RrfRankerService.CandidateChunk> sparseRank = lexicalRanker.rank(question, lexicalRecords);
        List<RrfRankerService.CandidateChunk> fusedCandidates = rrfRanker
                .fuseRrf(authorizedDenseRank, sparseRank, 5);
        if (fusedCandidates.isEmpty()) {
            return noHistoryRecords();
        }

        HistorySearchPreparation preparation = hydrateAuthorizedHistoryChunks(
                context, fusedCandidates, documentsByRecord);
        if (preparation.chunks().isEmpty()) {
            return noHistoryRecords();
        }
        String answer = ragServiceClient.synthesize(context.patientId(), question, preparation.chunks()).resposta();
        return new SemanticHistorySearchResponse(answer, preparation.sources());
    }

    @Transactional
    public HistorySearchContext authorizeHistorySearch(long patientId, String actorEmail, String ip) {
        UserAccount actor = requireActor(actorEmail);
        if (actor.getRole() != Role.ROLE_MEDICO
                && actor.getRole() != Role.ROLE_ADMIN
                && actor.getRole() != Role.ROLE_DEV) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Perfil sem acesso à busca semântica clínica.");
        }
        Boolean activePatient = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM tb_pacientes WHERE id = ? AND ativo = TRUE)",
                Boolean.class, patientId);
        if (!Boolean.TRUE.equals(activePatient)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, PATIENT_NOT_FOUND);
        }
        if (actor.getRole() == Role.ROLE_MEDICO) {
            Boolean assigned = jdbc.queryForObject("""
                    SELECT EXISTS (
                        SELECT 1 FROM tb_consultas c
                        JOIN tb_medicos m ON m.id = c.medico_id
                        WHERE c.paciente_id = ? AND m.usuario_id = ? AND c.status <> 'CANCELADA'
                    )
                    """, Boolean.class, patientId, actor.getId());
            if (!Boolean.TRUE.equals(assigned)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Paciente fora da agenda deste médico.");
            }
        }
        audit(actor.getId(), patientId, "BUSCA_SEMANTICA_HISTORICO", ip);
        return new HistorySearchContext(patientId, actor.getId(), actor.getRole());
    }

    @Transactional(readOnly = true)
    public List<Long> authorizedHistoryRecordIds(HistorySearchContext context) {
        String sql = """
                SELECT record.id
                FROM tb_prontuarios record
                JOIN tb_pacientes patient ON patient.id = record.paciente_id
                JOIN tb_medicos record_doctor ON record_doctor.id = record.medico_id
                WHERE record.paciente_id = ?
                  AND patient.ativo = TRUE
                """;
        List<Object> parameters = new ArrayList<>();
        parameters.add(context.patientId());
        if (context.actorRole() == Role.ROLE_MEDICO) {
            sql += """
                    AND record_doctor.usuario_id = ?
                    AND EXISTS (
                        SELECT 1 FROM tb_consultas assigned_appointment
                        JOIN tb_medicos assigned_doctor ON assigned_doctor.id = assigned_appointment.medico_id
                        WHERE assigned_appointment.paciente_id = record.paciente_id
                          AND assigned_doctor.usuario_id = ?
                          AND assigned_appointment.status <> 'CANCELADA'
                    )
                    """;
            parameters.add(context.actorUserId());
            parameters.add(context.actorUserId());
        }
        sql += " ORDER BY record.criado_em DESC, record.id DESC LIMIT ?";
        parameters.add(ClinicContracts.MAX_AUTHORIZED_RECORD_IDS + 1);
        List<Long> recordIds = jdbc.query(sql, (rs, row) -> rs.getLong(1), parameters.toArray());
        if (recordIds.size() > ClinicContracts.MAX_AUTHORIZED_RECORD_IDS) {
            throw new ResponseStatusException(
                    HttpStatus.PAYLOAD_TOO_LARGE, "O escopo autorizado excede o limite de registros da busca.");
        }
        return List.copyOf(recordIds);
    }

    public List<RrfRankerService.CandidateChunk> filterAuthorizedHistoryCandidates(
            HistorySearchContext context, List<RrfRankerService.CandidateChunk> candidates) {
        List<RrfRankerService.CandidateChunk> uniqueCandidates = candidates.stream()
                .filter(candidate -> candidate != null && candidate.prontuarioId() > 0 && candidate.chunkIndex() >= 0)
                .distinct()
                .limit(60)
                .toList();
        if (uniqueCandidates.isEmpty()) {
            return List.of();
        }

        String candidateTuples = String.join(", ",
                java.util.Collections.nCopies(uniqueCandidates.size(), "(?, ?)"));
        String doctorAccess = context.actorRole() == Role.ROLE_MEDICO ? """
                AND record_doctor.usuario_id = ?
                AND EXISTS (
                    SELECT 1 FROM tb_consultas assigned_appointment
                    JOIN tb_medicos assigned_doctor ON assigned_doctor.id = assigned_appointment.medico_id
                    WHERE assigned_appointment.paciente_id = record.paciente_id
                      AND assigned_doctor.usuario_id = ?
                      AND assigned_appointment.status <> 'CANCELADA'
                )
                """ : "";
        String sql = """
                SELECT fts.prontuario_id, fts.chunk_index
                FROM tb_prontuario_fts_index fts
                JOIN tb_prontuarios record
                  ON record.id = fts.prontuario_id
                 AND record.paciente_id = fts.patient_id
                JOIN tb_pacientes patient ON patient.id = record.paciente_id
                JOIN tb_medicos record_doctor ON record_doctor.id = record.medico_id
                WHERE fts.patient_id = ?
                  AND record.paciente_id = ?
                  AND patient.ativo = TRUE
                  AND (fts.prontuario_id, fts.chunk_index) IN (%s)
                """.formatted(candidateTuples) + doctorAccess;
        List<Object> parameters = new ArrayList<>();
        parameters.add(context.patientId());
        parameters.add(context.patientId());
        for (RrfRankerService.CandidateChunk candidate : uniqueCandidates) {
            parameters.add(candidate.prontuarioId());
            parameters.add(candidate.chunkIndex());
        }
        if (context.actorRole() == Role.ROLE_MEDICO) {
            parameters.add(context.actorUserId());
            parameters.add(context.actorUserId());
        }

        Set<RrfRankerService.CandidateChunk> authorized = new HashSet<>(jdbc.query(
                sql,
                (rs, row) -> new RrfRankerService.CandidateChunk(
                        rs.getLong("prontuario_id"), rs.getInt("chunk_index")),
                parameters.toArray()));
        return uniqueCandidates.stream().filter(authorized::contains).toList();
    }

    public HistorySearchPreparation hydrateAuthorizedHistoryChunks(
            HistorySearchContext context, List<RrfRankerService.CandidateChunk> candidates) {
        return hydrateAuthorizedHistoryChunks(context, candidates, Map.of());
    }

    private HistorySearchPreparation hydrateAuthorizedHistoryChunks(
            HistorySearchContext context,
            List<RrfRankerService.CandidateChunk> candidates,
            Map<Long, ClinicalDocumentResponse> indexedDocuments) {
        Map<Long, ClinicalDocumentResponse> sourcesByConsultation = new LinkedHashMap<>();
        Map<Long, ClinicalDocumentResponse> documentsByRecord = new LinkedHashMap<>();
        Map<Long, List<String>> chunksByRecord = new LinkedHashMap<>();
        List<SemanticHistoryChunk> hydratedChunks = new ArrayList<>();
        Set<RrfRankerService.CandidateChunk> seen = new HashSet<>();
        for (RrfRankerService.CandidateChunk candidate : candidates) {
            if (candidate == null || candidate.prontuarioId() <= 0 || candidate.chunkIndex() < 0
                    || !seen.add(candidate) || hydratedChunks.size() >= 5) {
                continue;
            }
            ClinicalDocumentResponse document = indexedDocuments.get(candidate.prontuarioId());
            if (document == null) {
                document = documentsByRecord.computeIfAbsent(candidate.prontuarioId(),
                        recordId -> authorizedHistoryDocument(recordId, context));
            } else {
                documentsByRecord.put(candidate.prontuarioId(), document);
            }
            if (document == null) {
                continue;
            }
            List<String> chunks = chunksByRecord.get(candidate.prontuarioId());
            if (chunks == null) {
                chunks = ClinicalChunkHydrator.split(RagIndexRequest.from(document));
                chunksByRecord.put(candidate.prontuarioId(), chunks);
            }
            if (candidate.chunkIndex() >= chunks.size()) {
                continue;
            }
            hydratedChunks.add(new SemanticHistoryChunk(chunks.get(candidate.chunkIndex())));
            sourcesByConsultation.putIfAbsent(document.consultaId(), document);
        }
        List<SemanticHistorySource> sources = sourcesByConsultation.values().stream()
                .map(document -> new SemanticHistorySource(
                        document.consultaId(),
                        document.finalizadoEm() == null
                                ? document.criadoEm().toLocalDate()
                                : document.finalizadoEm().toLocalDate(),
                        document.medicoNome()))
                .toList();
        return new HistorySearchPreparation(List.copyOf(hydratedChunks), sources);
    }

    public record HistorySearchContext(long patientId, long actorUserId, Role actorRole) {
    }

    public record HistorySearchPreparation(
            List<SemanticHistoryChunk> chunks,
            List<SemanticHistorySource> sources) {
    }

    private SemanticHistorySearchResponse noHistoryRecords() {
        return new SemanticHistorySearchResponse("Não há registros anteriores sobre a questão.", List.of());
    }

    private ClinicalDocumentResponse authorizedHistoryDocument(long recordId, HistorySearchContext context) {
        List<HistoryRecordAccess> access = jdbc.query("""
                SELECT r.paciente_id, m.usuario_id, p.ativo,
                       EXISTS (
                           SELECT 1 FROM tb_consultas c
                           JOIN tb_medicos vinculo ON vinculo.id = c.medico_id
                           WHERE c.paciente_id = r.paciente_id
                             AND vinculo.usuario_id = ? AND c.status <> 'CANCELADA'
                       ) AS vinculado
                FROM tb_prontuarios r
                JOIN tb_pacientes p ON p.id = r.paciente_id
                JOIN tb_medicos m ON m.id = r.medico_id
                WHERE r.id = ?
                """, (rs, row) -> new HistoryRecordAccess(
                        rs.getLong(1), rs.getLong(2), rs.getBoolean(3), rs.getBoolean(4)),
                context.actorUserId(), recordId);
        if (access.isEmpty()) {
            return null;
        }
        HistoryRecordAccess record = access.getFirst();
        if (record.patientId() != context.patientId() || !record.patientActive()
                || context.actorRole() == Role.ROLE_MEDICO
                        && (!record.assigned() || context.actorUserId() != record.doctorUserId())) {
            return null;
        }
        return clinicalDocument(recordId, null, null);
    }

    @Transactional
    public ClinicalItemResponse addendum(long recordId, AddendumRequest request, String actorEmail, String ip) {
        UserAccount actor = requireActor(actorEmail);
        long doctorId = requireOwningDoctor(recordId, actor);
        Long id = jdbc.queryForObject("""
                INSERT INTO tb_adendos_prontuario (prontuario_id, medico_id, texto_cifrado)
                VALUES (?, ?, ?) RETURNING id
                """, Long.class, recordId, doctorId, cipher.encrypt(request.texto()));
        audit(actor.getId(), clinicalPatientId(recordId), "ADENDO_PRONTUARIO_REGISTRADO", ip);
        scheduleRagIndex(clinicalDocument(recordId, actor, ip));
        return clinicalItem("tb_adendos_prontuario", id, cipher.decrypt(cipher.encrypt(request.texto())), null);
    }

    @Transactional
    public ClinicalItemResponse prescription(
            long recordId,
            PrescriptionRequest request,
            String actorEmail,
            String ip) {
        UserAccount actor = requireActor(actorEmail);
        requireOwningDoctor(recordId, actor);
        Long id = jdbc.queryForObject("""
                INSERT INTO tb_prescricoes (prontuario_id, medicamento_cifrado, instrucoes_cifradas)
                VALUES (?, ?, ?) RETURNING id
                """, Long.class, recordId, cipher.encrypt(request.medicamento()), cipher.encrypt(request.instrucoes()));
        audit(actor.getId(), clinicalPatientId(recordId), "PRESCRICAO_REGISTRADA", ip);
        scheduleRagIndex(clinicalDocument(recordId, actor, ip));
        return clinicalItem("tb_prescricoes", id, request.medicamento(), request.instrucoes());
    }

    @Transactional
    public ClinicalItemResponse exam(long recordId, ExamRequest request, String actorEmail, String ip) {
        UserAccount actor = requireActor(actorEmail);
        requireOwningDoctor(recordId, actor);
        Long id = jdbc.queryForObject("""
                INSERT INTO tb_solicitacoes_exames (prontuario_id, exame_cifrado, indicacao_cifrada)
                VALUES (?, ?, ?) RETURNING id
                """, Long.class, recordId, cipher.encrypt(request.exame()), cipher.encrypt(request.indicacao()));
        audit(actor.getId(), clinicalPatientId(recordId), "EXAME_SOLICITADO", ip);
        scheduleRagIndex(clinicalDocument(recordId, actor, ip));
        return clinicalItem("tb_solicitacoes_exames", id, request.exame(), request.indicacao());
    }

    @Transactional
    public PaymentResponse payment(PaymentRequest request, String actorEmail, String ip) {
        UserAccount actor = requireActor(actorEmail);
        AppointmentResponse appointment = appointment(request.consultaId());
        if ("CANCELADA".equals(appointment.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Não é possível registrar pagamento de consulta cancelada.");
        }
        if ("CONVENIO".equals(appointment.modalidade()) != "CONVENIO".equals(request.formaPagamento())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "A forma de pagamento deve corresponder à modalidade da consulta.");
        }
        BigDecimal due = jdbc.queryForObject("""
                SELECT ? - COALESCE(SUM(valor), 0)
                FROM tb_pagamentos WHERE consulta_id = ?
                """, BigDecimal.class, appointment.valorConsulta(), appointment.id());
        if (request.valor().compareTo(due) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "O valor excede o saldo pendente da consulta.");
        }
        Long id = jdbc.queryForObject("""
                INSERT INTO tb_pagamentos (consulta_id, forma_pagamento, valor, registrado_por, observacoes)
                VALUES (?, ?, ?, ?, ?) RETURNING id
                """, Long.class, appointment.id(), request.formaPagamento(), request.valor(), actor.getId(),
                blankToNull(request.observacoes()));
        audit(actor.getId(), appointment.pacienteId(), "PAGAMENTO_REGISTRADO", ip);
        return jdbc.queryForObject("""
                SELECT id, consulta_id, forma_pagamento, valor, recebido_em
                FROM tb_pagamentos WHERE id = ?
                """, paymentMapper(), id);
    }

    @Transactional(readOnly = true)
    public CashSummaryResponse cashSummary(LocalDate date) {
        return jdbc.queryForObject("""
                SELECT
                    COALESCE(SUM(valor) FILTER (WHERE forma_pagamento = 'PIX'), 0) AS pix,
                    COALESCE(SUM(valor) FILTER (WHERE forma_pagamento = 'CARTAO_CREDITO'), 0) AS credito,
                    COALESCE(SUM(valor) FILTER (WHERE forma_pagamento = 'CARTAO_DEBITO'), 0) AS debito,
                    COALESCE(SUM(valor) FILTER (WHERE forma_pagamento = 'DINHEIRO'), 0) AS dinheiro,
                    COALESCE(SUM(valor) FILTER (WHERE forma_pagamento = 'CONVENIO'), 0) AS convenio,
                    COALESCE(SUM(valor), 0) AS total
                FROM tb_pagamentos
                WHERE recebido_em >= ? AND recebido_em < ?
                """, (rs, row) -> new CashSummaryResponse(
                date,
                rs.getBigDecimal("pix"),
                rs.getBigDecimal("credito"),
                rs.getBigDecimal("debito"),
                rs.getBigDecimal("dinheiro"),
                rs.getBigDecimal("convenio"),
                rs.getBigDecimal("total")),
                date.atStartOfDay(clinicZone).toOffsetDateTime(),
                date.plusDays(1).atStartOfDay(clinicZone).toOffsetDateTime());
    }

    @Transactional(readOnly = true)
    public List<PayoutResponse> payouts(LocalDate from, LocalDate to, String actorEmail, Role role) {
        validatePeriod(from, to);
        StringBuilder sql = new StringBuilder("""
                SELECT m.id AS medico_id, u.nome AS medico_nome, m.percentual_repasse,
                       COUNT(DISTINCT c.id) AS consultas,
                       COALESCE(SUM(p.valor), 0) AS bruto,
                       COALESCE(SUM(p.valor * m.percentual_repasse / 100), 0) AS repasse
                FROM tb_medicos m
                JOIN tb_usuarios u ON u.id = m.usuario_id
                LEFT JOIN tb_consultas c ON c.medico_id = m.id AND c.status = 'REALIZADA'
                    AND c.data_hora_inicio >= ? AND c.data_hora_inicio < ?
                LEFT JOIN tb_pagamentos p ON p.consulta_id = c.id
                WHERE u.ativo = TRUE
                """);
        List<Object> parameters = new ArrayList<>();
        parameters.add(from.atStartOfDay(clinicZone).toOffsetDateTime());
        parameters.add(to.plusDays(1).atStartOfDay(clinicZone).toOffsetDateTime());
        if (role == Role.ROLE_MEDICO) {
            UserAccount actor = requireActor(actorEmail);
            sql.append(" AND m.usuario_id = ?");
            parameters.add(actor.getId());
        }
        sql.append(" GROUP BY m.id, u.nome, m.percentual_repasse ORDER BY u.nome");
        return jdbc.query(sql.toString(), (rs, row) -> new PayoutResponse(
                rs.getLong("medico_id"),
                rs.getString("medico_nome"),
                rs.getLong("consultas"),
                rs.getBigDecimal("bruto"),
                rs.getBigDecimal("percentual_repasse"),
                rs.getBigDecimal("repasse")), parameters.toArray());
    }

    @Transactional
    public DashboardResponse dashboard(LocalDate date, String actorEmail, Role role, String ip) {
        UserAccount actor = requireActor(actorEmail);
        List<AppointmentResponse> appointments = appointments(date, date, null, actorEmail, role, ip);
        List<AppointmentResponse> upcoming = appointments.stream()
                .filter(item -> item.inicio().isAfter(OffsetDateTime.now()))
                .limit(10)
                .toList();
        long activeAppointments = appointments.stream()
                .filter(item -> !List.of("CANCELADA", "FALTA").contains(item.status()))
                .count();
        Long pendingConsent = role == Role.ROLE_RECEPCAO || role == Role.ROLE_ADMIN || role == Role.ROLE_DEV
                ? jdbc.queryForObject(
                    "SELECT COUNT(*) FROM tb_pacientes WHERE ativo = TRUE AND termo_lgpd_aceito = FALSE",
                    Long.class)
                : 0L;
        BigDecimal revenue = role == Role.ROLE_RECEPCAO || role == Role.ROLE_ADMIN || role == Role.ROLE_DEV
                ? cashSummary(date).total()
                : BigDecimal.ZERO;
        long scheduledSlots = role == Role.ROLE_MEDICO
                ? doctorSlotsForDate(actor.getId(), date)
                : clinicSlotsForDate(date);
        BigDecimal occupancy = scheduledSlots == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(activeAppointments * 100.0 / scheduledSlots).setScale(2, RoundingMode.HALF_UP);
        return new DashboardResponse(date, activeAppointments, pendingConsent, occupancy, revenue, upcoming);
    }

    private long doctorSlotsForDate(long userId, LocalDate date) {
        Long slots = jdbc.queryForObject("""
                SELECT COALESCE(SUM(EXTRACT(EPOCH FROM (hora_fim - hora_inicio)) / 1800), 0)::bigint
                FROM tb_disponibilidade_medica d
                JOIN tb_medicos m ON m.id = d.medico_id
                WHERE m.usuario_id = ? AND d.dia_semana = ?
                """, Long.class, userId, date.getDayOfWeek().getValue());
        return slots == null ? 0 : slots;
    }

    private long clinicSlotsForDate(LocalDate date) {
        Long slots = jdbc.queryForObject("""
                SELECT COALESCE(SUM(EXTRACT(EPOCH FROM (d.hora_fim - d.hora_inicio)) / 1800), 0)::bigint
                FROM tb_disponibilidade_medica d
                JOIN tb_medicos m ON m.id = d.medico_id
                JOIN tb_usuarios u ON u.id = m.usuario_id
                WHERE u.ativo = TRUE AND d.dia_semana = ?
                """, Long.class, date.getDayOfWeek().getValue());
        return slots == null ? 0 : slots;
    }

    private void validatePeriod(LocalDate from, LocalDate to) {
        if (from == null || to == null || to.isBefore(from)
                || Duration.between(from.atStartOfDay(), to.plusDays(1).atStartOfDay()).toDays() > 366) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Informe um período de até 366 dias.");
        }
    }

    private ClinicalDocumentResponse clinicalDocument(long id, UserAccount actor, String ip) {
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT r.*, p.nome AS paciente_nome, u.nome AS medico_nome
                FROM tb_prontuarios r
                JOIN tb_pacientes p ON p.id = r.paciente_id
                JOIN tb_medicos m ON m.id = r.medico_id
                JOIN tb_usuarios u ON u.id = m.usuario_id
                WHERE r.id = ?
                """, id);
        List<ClinicalItemResponse> prescriptions = clinicalItems(
                "tb_prescricoes", "medicamento_cifrado", "instrucoes_cifradas", id);
        List<ClinicalItemResponse> exams = clinicalItems(
                "tb_solicitacoes_exames", "exame_cifrado", "indicacao_cifrada", id);
        List<ClinicalItemResponse> addenda = clinicalItems(
                "tb_adendos_prontuario", "texto_cifrado", "NULL::text", id);
        return new ClinicalDocumentResponse(
                ((Number) row.get("id")).longValue(),
                ((Number) row.get("consulta_id")).longValue(),
                ((Number) row.get("paciente_id")).longValue(),
                (String) row.get("paciente_nome"),
                ((Number) row.get("medico_id")).longValue(),
                (String) row.get("medico_nome"),
                cipher.decrypt((String) row.get("queixa_principal_cifrada")),
                cipher.decrypt((String) row.get("anamnese_cifrada")),
                cipher.decrypt((String) row.get("exame_fisico_cifrado")),
                cipher.decrypt((String) row.get("diagnostico_cid10_cifrado")),
                cipher.decrypt((String) row.get("conduta_medica_cifrada")),
                (Boolean) row.get("finalizado"),
                asOffset((java.sql.Timestamp) row.get("criado_em")),
                row.get("finalizado_em") == null ? null : asOffset((java.sql.Timestamp) row.get("finalizado_em")),
                prescriptions,
                exams,
                addenda);
    }

    private void scheduleRagIndex(ClinicalDocumentResponse document) {
        RagIndexRequest request = RagIndexRequest.from(document);
        clinicalChunkFtsIndexer.index(request);
        outboxService.enqueue(document.id(), request);
    }

    @Transactional(readOnly = true)
    RagIndexRequest ragIndexRequestForBackfill(long recordId) {
        return RagIndexRequest.from(clinicalDocument(recordId, null, null));
    }

    private List<ClinicalItemResponse> clinicalItems(
            String table,
            String titleColumn,
            String detailColumn,
            long recordId) {
        String sql = "SELECT id, " + titleColumn + " AS titulo, " + detailColumn
                + " AS detalhes, criado_em FROM " + table
                + " WHERE prontuario_id = ? ORDER BY criado_em, id";
        return jdbc.query(sql, (rs, row) -> new ClinicalItemResponse(
                rs.getLong("id"),
                cipher.decrypt(rs.getString("titulo")),
                cipher.decrypt(rs.getString("detalhes")),
                timestamp(rs, "criado_em")), recordId);
    }

    private ClinicalItemResponse clinicalItem(String table, long id, String title, String detail) {
        OffsetDateTime created = jdbc.queryForObject(
                "SELECT criado_em FROM " + table + " WHERE id = ?",
                (rs, row) -> timestamp(rs, "criado_em"), id);
        return new ClinicalItemResponse(id, title, detail, created);
    }

    private void authorizeClinicalAccess(long recordId, UserAccount actor) {
        List<Map<String, Object>> records = jdbc.queryForList(
                "SELECT medico_id, paciente_id FROM tb_prontuarios WHERE id = ?", recordId);
        if (records.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Prontuário não encontrado.");
        }
        Map<String, Object> record = records.getFirst();
        long patientId = ((Number) record.get("paciente_id")).longValue();
        if (actor.getRole() == Role.ROLE_MEDICO || actor.getRole() == Role.ROLE_DEV) {
            Long doctorUserId = jdbc.queryForObject(
                    "SELECT usuario_id FROM tb_medicos WHERE id = ?", Long.class, record.get("medico_id"));
            if (!actor.getId().equals(doctorUserId)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Prontuário de outro médico.");
            }
        } else if (actor.getRole() == Role.ROLE_PACIENTE) {
            if (actor.getPacienteId() == null || actor.getPacienteId() != patientId) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Prontuário de outro paciente.");
            }
        } else {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Perfil sem acesso ao prontuário clínico.");
        }
    }

    private long requireOwningDoctor(long recordId, UserAccount actor) {
        if (actor.getRole() != Role.ROLE_MEDICO && actor.getRole() != Role.ROLE_DEV) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Somente o médico responsável pode editar dados clínicos.");
        }
        authorizeClinicalAccess(recordId, actor);
        Map<String, Object> record = jdbc.queryForMap(
                "SELECT medico_id, finalizado FROM tb_prontuarios WHERE id = ? FOR UPDATE", recordId);
        if (!Boolean.TRUE.equals(record.get("finalizado"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "O prontuário não está finalizado.");
        }
        return ((Number) record.get("medico_id")).longValue();
    }

    private long clinicalPatientId(long recordId) {
        return jdbc.queryForObject("SELECT paciente_id FROM tb_prontuarios WHERE id = ?", Long.class, recordId);
    }

    private OffsetDateTime asOffset(java.sql.Timestamp timestamp) {
        return timestamp.toInstant().atZone(clinicZone).toOffsetDateTime();
    }

    private RowMapper<PaymentResponse> paymentMapper() {
        return (rs, row) -> new PaymentResponse(
                rs.getLong("id"),
                rs.getLong("consulta_id"),
                rs.getString("forma_pagamento"),
                rs.getBigDecimal("valor"),
                timestamp(rs, "recebido_em"));
    }

    private record PatientSummary(long id, boolean active, boolean consentAccepted) {
    }

    private record HistoryRecordAccess(
            long patientId, long doctorUserId, boolean patientActive, boolean assigned) {
    }

    private static boolean onHalfHour(LocalTime time) {
        return time.getMinute() % 30 == 0 && time.getSecond() == 0 && time.getNano() == 0;
    }

    private static LocalTime asLocalTime(Object value) {
        return value instanceof LocalTime time ? time : LocalTime.parse(value.toString());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private boolean hasOutstandingPrivateDebt(long patientId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM tb_consultas c
                    LEFT JOIN (
                        SELECT consulta_id, SUM(valor) AS recebido
                        FROM tb_pagamentos GROUP BY consulta_id
                    ) pagamento ON pagamento.consulta_id = c.id
                    WHERE c.paciente_id = ? AND c.tipo_atendimento = 'PARTICULAR'
                      AND c.status <> 'CANCELADA'
                      AND COALESCE(pagamento.recebido, 0) < c.valor_consulta
                )
                """, Boolean.class, patientId));
    }

    private void ensureAppointmentAccess(AppointmentResponse appointment, UserAccount actor) {
        if (actor.getRole() == Role.ROLE_MEDICO || actor.getRole() == Role.ROLE_DEV) {
            Long doctorUserId = jdbc.queryForObject(
                    "SELECT usuario_id FROM tb_medicos WHERE id = ?", Long.class, appointment.medicoId());
            if (!actor.getId().equals(doctorUserId)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Consulta fora da agenda deste médico.");
            }
        } else if (actor.getRole() == Role.ROLE_PACIENTE
                && (actor.getPacienteId() == null || actor.getPacienteId() != appointment.pacienteId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Consulta fora do cadastro deste paciente.");
        }
    }

    private UserAccount requireActor(String email) {
        return users.findByEmailIgnoreCase(email)
                .filter(UserAccount::isAtivo)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sessão inválida."));
    }

    private DoctorResponse requireDoctor(long doctorId) {
        List<DoctorResponse> results = jdbc.query("""
                SELECT m.id, m.usuario_id, u.nome, m.crm, m.especialidade,
                       m.valor_consulta, m.percentual_repasse
                FROM tb_medicos m JOIN tb_usuarios u ON u.id = m.usuario_id
                WHERE m.id = ? AND u.ativo = TRUE AND u.role = 'ROLE_MEDICO'
                """, doctorMapper(), doctorId);
        if (results.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Médico ativo não encontrado.");
        }
        return results.getFirst();
    }

    private AppointmentResponse appointment(long appointmentId) {
        List<AppointmentResponse> results = jdbc.query("""
                SELECT c.*, p.nome AS paciente_nome, u.nome AS medico_nome
                FROM tb_consultas c
                JOIN tb_pacientes p ON p.id = c.paciente_id
                JOIN tb_medicos m ON m.id = c.medico_id
                JOIN tb_usuarios u ON u.id = m.usuario_id
                WHERE c.id = ?
                """, appointmentMapper(), appointmentId);
        if (results.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Consulta não encontrada.");
        }
        return results.getFirst();
    }

    private static RowMapper<DoctorResponse> doctorMapper() {
        return (rs, row) -> new DoctorResponse(
                rs.getLong("id"),
                rs.getLong("usuario_id"),
                rs.getString("nome"),
                rs.getString("crm"),
                rs.getString("especialidade"),
                rs.getBigDecimal("valor_consulta"),
                rs.getBigDecimal("percentual_repasse"));
    }

    private RowMapper<AppointmentResponse> appointmentMapper() {
        return (rs, row) -> new AppointmentResponse(
                rs.getLong("id"),
                rs.getLong("paciente_id"),
                rs.getString("paciente_nome"),
                rs.getLong("medico_id"),
                rs.getString("medico_nome"),
                timestamp(rs, "data_hora_inicio"),
                timestamp(rs, "data_hora_fim"),
                rs.getString("status"),
                rs.getString("tipo_atendimento"),
                rs.getBigDecimal("valor_consulta"),
                rs.getString("observacoes_recepcao"),
                rs.getString("justificativa_cancelamento"),
                rs.getBoolean("cancelamento_tardio"));
    }

    private OffsetDateTime timestamp(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toInstant().atZone(clinicZone).toOffsetDateTime();
    }

    private void audit(long userId, long patientId, String action, String ipAddress) {
        if (ipAddress == null || ipAddress.isBlank() || ipAddress.length() > 45) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Origem de auditoria inválida.");
        }
        jdbc.update("""
                INSERT INTO tb_auditoria_lgpd (usuario_id, paciente_id, acao, ip_origem, data_hora)
                VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP)
                """, userId, patientId, action, ipAddress);
    }
}
