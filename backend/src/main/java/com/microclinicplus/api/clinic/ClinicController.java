package com.microclinicplus.api.clinic;

import static com.microclinicplus.api.clinic.ClinicContracts.*;

import java.time.LocalDate;
import java.util.List;

import com.microclinicplus.api.auth.Role;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@Tag(name = "Operação Clínica", description = "Agenda, prontuários e financeiro da clínica")
public class ClinicController {

    private final ClinicService clinic;
    private final IaSearchStreamingService iaSearchStreaming;

    public ClinicController(ClinicService clinic, IaSearchStreamingService iaSearchStreaming) {
        this.clinic = clinic;
        this.iaSearchStreaming = iaSearchStreaming;
    }

    @GetMapping("/api/v1/medicos")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_MEDICO', 'ROLE_RECEPCAO')")
    @Operation(summary = "Lista médicos ativos e seus dados de atendimento")
    public List<DoctorResponse> doctors(Authentication actor) {
        return clinic.doctors(actor.getName(), role(actor));
    }

    @PostMapping("/api/v1/medicos")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    @Operation(summary = "Cadastra ou atualiza o perfil profissional de um médico")
    public DoctorResponse saveDoctor(@Valid @RequestBody DoctorRequest body) {
        return clinic.saveDoctor(body);
    }

    @PutMapping("/api/v1/medicos/{doctorId}/disponibilidade")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    @Operation(summary = "Define os horários semanais de atendimento do médico")
    public ResponseEntity<Void> setAvailability(
            @PathVariable long doctorId,
            @Valid @RequestBody AvailabilityRequest body) {
        clinic.replaceAvailability(doctorId, body);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/v1/medicos/{doctorId}/disponibilidade")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_MEDICO', 'ROLE_RECEPCAO')")
    @Operation(summary = "Lista os horários disponíveis e ocupados de um médico na data")
    public List<TimeSlotResponse> availability(
            @PathVariable long doctorId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate data,
            Authentication actor,
            HttpServletRequest request) {
        return clinic.availability(
                doctorId, data, actor.getName(), role(actor), request.getRemoteAddr());
    }

    @GetMapping("/api/v1/consultas")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_MEDICO', 'ROLE_RECEPCAO', 'ROLE_PACIENTE')")
    @Operation(summary = "Lista consultas no período permitido pelo perfil")
    public List<AppointmentResponse> appointments(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim,
            @RequestParam(required = false) Long medicoId,
            Authentication actor,
            HttpServletRequest request) {
        return clinic.appointments(inicio, fim, medicoId, actor.getName(), role(actor), request.getRemoteAddr());
    }

    @PostMapping("/api/v1/consultas")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_RECEPCAO')")
    @Operation(summary = "Agenda uma consulta em horário disponível")
    public ResponseEntity<AppointmentResponse> book(
            @Valid @RequestBody AppointmentRequest body,
            Authentication actor,
            HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(clinic.book(body, actor.getName(), request.getRemoteAddr()));
    }

    @PostMapping("/api/v1/consultas/{appointmentId}/cancelamento")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_RECEPCAO', 'ROLE_PACIENTE')")
    @Operation(summary = "Cancela uma consulta com justificativa e sinaliza cancelamento tardio")
    public AppointmentResponse cancel(
            @PathVariable long appointmentId,
            @Valid @RequestBody CancellationRequest body,
            Authentication actor,
            HttpServletRequest request) {
        return clinic.cancel(appointmentId, body.justificativa(), actor.getName(), request.getRemoteAddr());
    }

    @PatchMapping("/api/v1/consultas/{appointmentId}/status")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_MEDICO', 'ROLE_RECEPCAO')")
    @Operation(summary = "Confirma consulta ou registra atendimento/falta")
    public AppointmentResponse updateAppointmentStatus(
            @PathVariable long appointmentId,
            @Valid @RequestBody AppointmentStatusRequest body,
            Authentication actor,
            HttpServletRequest request) {
        return clinic.updateAppointmentStatus(
                appointmentId, body.status(), actor.getName(), role(actor), request.getRemoteAddr());
    }

    @PostMapping("/api/v1/prontuarios")
    @PreAuthorize("hasAuthority('ROLE_MEDICO')")
    @Operation(summary = "Registra e finaliza o prontuário da consulta")
    public ResponseEntity<ClinicalDocumentResponse> createRecord(
            @Valid @RequestBody MedicalRecordRequest body,
            Authentication actor,
            HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(clinic.createClinicalRecord(body, actor.getName(), request.getRemoteAddr()));
    }

    @GetMapping("/api/v1/prontuarios")
    @PreAuthorize("hasAnyAuthority('ROLE_MEDICO', 'ROLE_PACIENTE')")
    @Operation(summary = "Lista prontuários próprios do médico ou paciente")
    public List<ClinicalDocumentResponse> clinicalRecords(Authentication actor, HttpServletRequest request) {
        return clinic.clinicalRecords(actor.getName(), request.getRemoteAddr());
    }

    @GetMapping("/api/v1/prontuarios/{recordId}")
    @PreAuthorize("hasAnyAuthority('ROLE_MEDICO', 'ROLE_PACIENTE')")
    @Operation(summary = "Consulta prontuário do médico responsável ou do próprio paciente")
    public ClinicalDocumentResponse getRecord(
            @PathVariable long recordId,
            Authentication actor,
            HttpServletRequest request) {
        return clinic.clinicalRecord(recordId, actor.getName(), request.getRemoteAddr());
    }

    @GetMapping("/api/v1/prontuarios/consulta/{appointmentId}")
    @PreAuthorize("hasAnyAuthority('ROLE_MEDICO', 'ROLE_PACIENTE')")
    @Operation(summary = "Consulta prontuário associado à consulta")
    public ClinicalDocumentResponse getRecordByAppointment(
            @PathVariable long appointmentId,
            Authentication actor,
            HttpServletRequest request) {
        return clinic.clinicalRecordByAppointment(appointmentId, actor.getName(), request.getRemoteAddr());
    }

    @PostMapping("/api/v1/pacientes/{patientId}/ia-search")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_MEDICO')")
    @Operation(summary = "Busca informações clínicas anteriores do paciente com citações")
    public SemanticHistorySearchResponse searchPatientHistory(
            @PathVariable @Positive long patientId,
            @Valid @RequestBody SemanticHistorySearchRequest body,
            Authentication actor,
            HttpServletRequest request) {
        return clinic.searchPatientHistory(
                patientId, body.pergunta(), actor.getName(), request.getRemoteAddr());
    }

    @GetMapping(
            value = "/api/v1/pacientes/{patientId}/ia-search/stream",
            produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_MEDICO')")
    @Operation(summary = "Transmite progressivamente a busca do histórico clínico")
    public ResponseEntity<SseEmitter> streamPatientHistory(
            @PathVariable @Positive long patientId,
            @RequestParam("pergunta") @NotBlank @Size(max = 2000) String question,
            Authentication actor,
            HttpServletRequest request) {
        SseEmitter emitter = iaSearchStreaming.stream(
                patientId, question, actor.getName(), request.getRemoteAddr());
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .cacheControl(CacheControl.noStore())
                .body(emitter);
    }

    @PostMapping("/api/v1/prontuarios/{recordId}/adendos")
    @PreAuthorize("hasAuthority('ROLE_MEDICO')")
    @Operation(summary = "Acrescenta correção sem alterar o prontuário finalizado")
    public ClinicalItemResponse addendum(
            @PathVariable long recordId,
            @Valid @RequestBody AddendumRequest body,
            Authentication actor,
            HttpServletRequest request) {
        return clinic.addendum(recordId, body, actor.getName(), request.getRemoteAddr());
    }

    @PostMapping("/api/v1/prontuarios/{recordId}/prescricoes")
    @PreAuthorize("hasAuthority('ROLE_MEDICO')")
    @Operation(summary = "Emite prescrição médica vinculada ao prontuário")
    public ClinicalItemResponse prescription(
            @PathVariable long recordId,
            @Valid @RequestBody PrescriptionRequest body,
            Authentication actor,
            HttpServletRequest request) {
        return clinic.prescription(recordId, body, actor.getName(), request.getRemoteAddr());
    }

    @PostMapping("/api/v1/prontuarios/{recordId}/exames")
    @PreAuthorize("hasAuthority('ROLE_MEDICO')")
    @Operation(summary = "Solicita exame vinculado ao prontuário")
    public ClinicalItemResponse exam(
            @PathVariable long recordId,
            @Valid @RequestBody ExamRequest body,
            Authentication actor,
            HttpServletRequest request) {
        return clinic.exam(recordId, body, actor.getName(), request.getRemoteAddr());
    }

    @GetMapping("/api/v1/financeiro/caixa")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_RECEPCAO')")
    @Operation(summary = "Resume recebimentos do dia por forma de pagamento")
    public CashSummaryResponse cash(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate data) {
        return clinic.cashSummary(data);
    }

    @PostMapping("/api/v1/financeiro/pagamentos")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_RECEPCAO')")
    @Operation(summary = "Registra pagamento de consulta")
    public ResponseEntity<PaymentResponse> payment(
            @Valid @RequestBody PaymentRequest body,
            Authentication actor,
            HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(clinic.payment(body, actor.getName(), request.getRemoteAddr()));
    }

    @GetMapping("/api/v1/financeiro/repasses")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_MEDICO')")
    @Operation(summary = "Calcula repasses por médico no período")
    public List<PayoutResponse> payouts(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim,
            Authentication actor) {
        return clinic.payouts(inicio, fim, actor.getName(), role(actor));
    }

    @GetMapping("/api/v1/dashboard")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_MEDICO', 'ROLE_RECEPCAO')")
    @Operation(summary = "Retorna indicadores e próximas consultas do dia")
    public DashboardResponse dashboard(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate data,
            Authentication actor,
            HttpServletRequest request) {
        return clinic.dashboard(data, actor.getName(), role(actor), request.getRemoteAddr());
    }

    private static Role role(Authentication actor) {
        return Role.valueOf(actor.getAuthorities().iterator().next().getAuthority());
    }
}
