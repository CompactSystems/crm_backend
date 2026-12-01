package com.compact.crm.repository;

import com.compact.crm.entity.Prospect;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ProspectRepository extends JpaRepository<Prospect, Long>, JpaSpecificationExecutor<Prospect> {

    // Row lock for conversion and edits: concurrent requests on one prospect
    // are serialised, and the second one sees the first one's result.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Prospect p WHERE p.id = :id")
    Optional<Prospect> findLockedById(@Param("id") Long id);

    // ---- duplicate candidates (pass a non-empty collection) ----

    @Query("SELECT p FROM Prospect p WHERE p.emailKey IN :keys OR p.secondaryEmailKey IN :keys")
    List<Prospect> findByEmailKeys(@Param("keys") Collection<String> keys);

    @Query("SELECT p FROM Prospect p WHERE p.linkedinKey IN :keys")
    List<Prospect> findByLinkedinKeys(@Param("keys") Collection<String> keys);

    @Query("SELECT p FROM Prospect p WHERE p.workPhoneKey IN :keys OR p.mobilePhoneKey IN :keys")
    List<Prospect> findByPhoneKeys(@Param("keys") Collection<String> keys);

    @Query("SELECT p FROM Prospect p WHERE p.companyKey IN :keys")
    List<Prospect> findByCompanyKeys(@Param("keys") Collection<String> keys);

    long countByImportBatch_Id(Long batchId);

    // ---- filter options and summary ----

    @Query("SELECT DISTINCT p.provider FROM Prospect p WHERE p.provider IS NOT NULL ORDER BY p.provider")
    List<String> findDistinctProviders();

    @Query("SELECT DISTINCT p.emailStatus FROM Prospect p WHERE p.emailStatus IS NOT NULL ORDER BY p.emailStatus")
    List<String> findDistinctEmailStatuses();

    @Query("SELECT DISTINCT p.seniority FROM Prospect p WHERE p.seniority IS NOT NULL ORDER BY p.seniority")
    List<String> findDistinctSeniorities();

    // Rows are [outreach status, converted (0 / 1), count].
    @Query("""
        SELECT p.outreachStatus, CASE WHEN p.convertedAt IS NULL THEN 0 ELSE 1 END, COUNT(p)
        FROM Prospect p
        GROUP BY p.outreachStatus, CASE WHEN p.convertedAt IS NULL THEN 0 ELSE 1 END
    """)
    List<Object[]> countByStatusAndConversion();
}
