package com.microclinicplus.api.patient;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.Optional;

public interface PatientRepository extends JpaRepository<Patient, Long> {

    @Query(value = "SELECT * FROM tb_pacientes WHERE regexp_replace(cpf, '[^0-9]', '', 'g') = :cpf",
            nativeQuery = true)
    Optional<Patient> findByNormalizedCpf(@Param("cpf") String cpf);

    @Query(value = """
            SELECT * FROM tb_pacientes
            WHERE (:active IS NULL OR ativo = :active)
              AND (:term = ''
                   OR LOWER(nome) LIKE LOWER(CONCAT('%', :term, '%'))
                   OR cpf LIKE CONCAT('%', :term, '%')
                   OR regexp_replace(cpf, '[^0-9]', '', 'g') LIKE CONCAT('%', :cpfDigits, '%')
                   OR LOWER(email) LIKE LOWER(CONCAT('%', :term, '%')))
            """,
            countQuery = """
            SELECT COUNT(*) FROM tb_pacientes
            WHERE (:active IS NULL OR ativo = :active)
              AND (:term = ''
                   OR LOWER(nome) LIKE LOWER(CONCAT('%', :term, '%'))
                   OR cpf LIKE CONCAT('%', :term, '%')
                   OR regexp_replace(cpf, '[^0-9]', '', 'g') LIKE CONCAT('%', :cpfDigits, '%')
                   OR LOWER(email) LIKE LOWER(CONCAT('%', :term, '%')))
            """,
            nativeQuery = true)
    Page<Patient> search(
            @Param("term") String term,
            @Param("cpfDigits") String cpfDigits,
            @Param("active") Boolean active,
            Pageable pageable);

    @Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM tb_pacientes
                WHERE regexp_replace(cpf, '[^0-9]', '', 'g') = :cpf
            )
            """, nativeQuery = true)
    boolean existsByNormalizedCpf(@Param("cpf") String cpf);

    @Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM tb_pacientes
                WHERE regexp_replace(cpf, '[^0-9]', '', 'g') = :cpf
                    AND id <> :excludedId
            )
            """, nativeQuery = true)
    boolean existsByNormalizedCpfAndIdNot(
            @Param("cpf") String cpf,
            @Param("excludedId") Long excludedId);
}
