package com.microclinicplus.api.clinic;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public final class ClinicContracts {

    public static final int MAX_AUTHORIZED_RECORD_IDS = 1000;

    private ClinicContracts() {
    }

    public record DoctorRequest(
            @NotNull @Positive Long usuarioId,
            @NotBlank @Size(max = 20) String crm,
            @NotBlank @Size(max = 100) String especialidade,
            @NotNull @DecimalMin("0.00") @DecimalMax("99999999.99") @Digits(integer = 8, fraction = 2) BigDecimal valorConsulta,
            @NotNull @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal percentualRepasse) {
    }

    public record AvailabilitySlotRequest(
            @NotNull @Min(1) @Max(7) Integer diaSemana,
            @NotNull LocalTime horaInicio,
            @NotNull LocalTime horaFim) {
    }

    public record AvailabilityRequest(@NotNull @Size(max = 21) List<@Valid AvailabilitySlotRequest> horarios) {
    }

    public record AppointmentRequest(
            @NotNull @Positive Long pacienteId,
            @NotNull @Positive Long medicoId,
            @NotNull OffsetDateTime inicio,
            @NotBlank @Pattern(regexp = "PARTICULAR|CONVENIO") String modalidade,
            @Size(max = 2000) String observacoes) {
    }

    public record CancellationRequest(@NotBlank @Size(max = 1000) String justificativa) {
    }

    public record AppointmentStatusRequest(
            @NotBlank @Pattern(regexp = "CONFIRMADA|REALIZADA|FALTA") String status) {
    }

    public record MedicalRecordRequest(
            @NotNull @Positive Long consultaId,
            @NotBlank @Size(max = 3000) String queixaPrincipal,
            @NotBlank @Size(max = 12000) String anamnese,
            @Size(max = 12000) String exameFisico,
            @Pattern(regexp = "(|[A-Za-z][0-9][A-Za-z0-9](\\.[A-Za-z0-9]{1,4})?)")
            @Size(max = 10) String diagnosticoCid10,
            @NotBlank @Size(max = 12000) String condutaMedica) {
    }

    public record SemanticHistorySearchRequest(
            @NotBlank @Size(max = 2000) String pergunta) {
    }

    public record RagCandidateRequest(
            @NotBlank @Size(max = 2000) String pergunta,
            @NotNull @Size(max = MAX_AUTHORIZED_RECORD_IDS) List<@NotNull @Positive Long> prontuarioIds) {
    }

    public record SemanticHistoryCandidate(
            @NotNull @Positive Long prontuarioId,
            @NotNull @Min(0) Integer chunkIndex) {
    }

    public record RagCandidateResponse(List<SemanticHistoryCandidate> candidatos) {
    }

    public record SemanticHistoryChunk(String texto) {
    }

    public record RagSynthesisRequest(String pergunta, List<SemanticHistoryChunk> trechos) {
    }

    public record RagSynthesisResponse(String resposta) {
    }

    public record SemanticHistorySource(long consultaId, LocalDate dataConsulta, String medicoNome) {
    }

    public record SemanticHistorySearchResponse(String resposta, List<SemanticHistorySource> fontes) {
    }

    public record AddendumRequest(@NotBlank @Size(max = 12000) String texto) {
    }

    public record PrescriptionRequest(
            @NotBlank @Size(max = 300) String medicamento,
            @NotBlank @Size(max = 3000) String instrucoes) {
    }

    public record ExamRequest(
            @NotBlank @Size(max = 300) String exame,
            @Size(max = 3000) String indicacao) {
    }

    public record PaymentRequest(
            @NotNull @Positive Long consultaId,
            @NotBlank @Pattern(regexp = "PIX|CARTAO_CREDITO|CARTAO_DEBITO|DINHEIRO|CONVENIO") String formaPagamento,
            @NotNull @DecimalMin(value = "0.01") @DecimalMax("99999999.99") @Digits(integer = 8, fraction = 2) BigDecimal valor,
            @Size(max = 1000) String observacoes) {
    }

    public record DoctorResponse(
            long id,
            long usuarioId,
            String nome,
            String crm,
            String especialidade,
            BigDecimal valorConsulta,
            BigDecimal percentualRepasse) {
    }

    public record AppointmentResponse(
            long id,
            long pacienteId,
            String pacienteNome,
            long medicoId,
            String medicoNome,
            OffsetDateTime inicio,
            OffsetDateTime fim,
            String status,
            String modalidade,
            BigDecimal valorConsulta,
            String observacoes,
            String justificativaCancelamento,
            boolean cancelamentoTardio) {
    }

    public record TimeSlotResponse(
            OffsetDateTime inicio,
            OffsetDateTime fim,
            boolean disponivel,
            AppointmentResponse consulta) {
    }

    public record ClinicalDocumentResponse(
            long id,
            long consultaId,
            long pacienteId,
            String pacienteNome,
            long medicoId,
            String medicoNome,
            String queixaPrincipal,
            String anamnese,
            String exameFisico,
            String diagnosticoCid10,
            String condutaMedica,
            boolean finalizado,
            OffsetDateTime criadoEm,
            OffsetDateTime finalizadoEm,
            List<ClinicalItemResponse> prescricoes,
            List<ClinicalItemResponse> exames,
            List<ClinicalItemResponse> adendos) {
    }

    public record ClinicalItemResponse(long id, String titulo, String detalhes, OffsetDateTime criadoEm) {
    }

    public record PaymentResponse(
            long id,
            long consultaId,
            String formaPagamento,
            BigDecimal valor,
            OffsetDateTime recebidoEm) {
    }

    public record CashSummaryResponse(
            LocalDate data,
            BigDecimal pix,
            BigDecimal cartaoCredito,
            BigDecimal cartaoDebito,
            BigDecimal dinheiro,
            BigDecimal convenio,
            BigDecimal total) {
    }

    public record PayoutResponse(
            long medicoId,
            String medicoNome,
            long consultasRealizadas,
            BigDecimal valorBruto,
            BigDecimal percentualRepasse,
            BigDecimal valorRepasse) {
    }

    public record DashboardResponse(
            LocalDate data,
            long consultasHoje,
            long pendenciasConsentimento,
            BigDecimal ocupacaoPercentual,
            BigDecimal faturamentoRecebido,
            List<AppointmentResponse> proximasConsultas) {
    }
}
