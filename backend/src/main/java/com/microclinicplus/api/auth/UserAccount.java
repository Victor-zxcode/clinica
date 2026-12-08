package com.microclinicplus.api.auth;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;

import com.microclinicplus.api.patient.Patient;
@Entity
@Table(name = "tb_usuarios")
public class UserAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 150)
    private String nome;

    @Column(nullable = false, unique = true, length = 150)
    private String email;

    @Column(nullable = false, unique = true, length = 14)
    private String cpf;

    @Column(name = "senha_hash", nullable = false)
    private String senhaHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Role role;

    @Column(nullable = false)
    private boolean ativo = true;

    @Column(name = "exige_2fa", nullable = false)
    private boolean exige2fa;

    @Column(name = "segredo_totp_2fa", length = 255)
    private String segredoTotp2fa;

    @Column(name = "tentativas_login_falhas", nullable = false)
    private int tentativasLoginFalhas;

    @Column(name = "bloqueado_ate")
    private Instant bloqueadoAte;

    @ManyToOne
    @JoinColumn(name = "paciente_id")
    private Patient paciente;

    public UserAccount() {
    }

    public Long getId() {
        return id;
    }

    public String getNome() {
        return nome;
    }

    public void setNome(String nome) {
        this.nome = nome;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getCpf() {
        return cpf;
    }

    public void setCpf(String cpf) {
        this.cpf = cpf;
    }

    public String getSenhaHash() {
        return senhaHash;
    }

    public void setSenhaHash(String senhaHash) {
        this.senhaHash = senhaHash;
    }

    public Role getRole() {
        return role;
    }

    public void setRole(Role role) {
        this.role = role;
    }

    public boolean isAtivo() {
        return ativo;
    }

    public void setAtivo(boolean ativo) {
        this.ativo = ativo;
    }

    public boolean isExige2fa() {
        return exige2fa;
    }

    public void setExige2fa(boolean exige2fa) {
        this.exige2fa = exige2fa;
    }

    public String getSegredoTotp2fa() {
        return segredoTotp2fa;
    }

    public void setSegredoTotp2fa(String segredoTotp2fa) {
        this.segredoTotp2fa = segredoTotp2fa;
    }

    public int getTentativasLoginFalhas() {
        return tentativasLoginFalhas;
    }

    public void setTentativasLoginFalhas(int tentativasLoginFalhas) {
        this.tentativasLoginFalhas = tentativasLoginFalhas;
    }

    public Instant getBloqueadoAte() {
        return bloqueadoAte;
    }

    public void setBloqueadoAte(Instant bloqueadoAte) {
        this.bloqueadoAte = bloqueadoAte;
    }

    public Long getPacienteId() {
        return paciente == null ? null : paciente.getId();
    }

    public void setPaciente(Patient paciente) {
        this.paciente = paciente;
    }
}
