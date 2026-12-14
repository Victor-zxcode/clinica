package com.microclinicplus.api.patient;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "tb_auditoria_lgpd")
public class PatientAudit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "usuario_id", nullable = false)
    private Long usuarioId;

    @Column(name = "papel", length = 30, insertable = false, updatable = false)
    private String papel;

    @Column(name = "paciente_id", nullable = false)
    private Long pacienteId;

    @Column(nullable = false, length = 50)
    private String acao;

    @Column(columnDefinition = "text")
    private String detalhes;

    @Column(name = "ip_origem", nullable = false, length = 45)
    private String ipOrigem;

    @Column(name = "data_hora", nullable = false)
    private Instant dataHora;

    protected PatientAudit() {
    }

    public PatientAudit(
            Long usuarioId,
            Long pacienteId,
            String acao,
            String detalhes,
            String ipOrigem,
            Instant dataHora) {
        this.usuarioId = usuarioId;
        this.pacienteId = pacienteId;
        this.acao = acao;
        this.detalhes = detalhes;
        this.ipOrigem = ipOrigem;
        this.dataHora = dataHora;
    }

    public Long getId() {
        return id;
    }

    public Long getUsuarioId() {
        return usuarioId;
    }

    public String getPapel() {
        return papel;
    }

    public Long getPacienteId() {
        return pacienteId;
    }

    public String getAcao() {
        return acao;
    }

    public String getDetalhes() {
        return detalhes;
    }

    public String getIpOrigem() {
        return ipOrigem;
    }

    public Instant getDataHora() {
        return dataHora;
    }
}
