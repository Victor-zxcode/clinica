package com.microclinicplus.api.auth;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select user from UserAccount user where lower(user.email) = lower(:email)")
    Optional<UserAccount> findByEmailForUpdate(@Param("email") String email);

    boolean existsByEmailIgnoreCase(String email);

    Optional<UserAccount> findByEmailIgnoreCase(String email);

    @Query(value = "SELECT EXISTS (SELECT 1 FROM tb_usuarios "
            + "WHERE regexp_replace(cpf, '[^0-9]', '', 'g') = :cpf)", nativeQuery = true)
    boolean existsByNormalizedCpf(@Param("cpf") String cpf);

    @Query(value = "SELECT EXISTS (SELECT 1 FROM tb_usuarios "
            + "WHERE regexp_replace(cpf, '[^0-9]', '', 'g') = :cpf AND role <> 'ROLE_PACIENTE')",
            nativeQuery = true)
    boolean existsByNormalizedCpfAndNonPatientRole(@Param("cpf") String cpf);

    @Query(value = "SELECT * FROM tb_usuarios WHERE regexp_replace(cpf, '[^0-9]', '', 'g') = :cpf "
            + "AND role = 'ROLE_PACIENTE'", nativeQuery = true)
    Optional<UserAccount> findPatientAccountByNormalizedCpf(@Param("cpf") String cpf);

    boolean existsByRole(Role role);
}
