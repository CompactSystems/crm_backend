package com.compact.crm.repository;

import com.compact.crm.entity.ProspectImportBatch;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProspectImportBatchRepository extends JpaRepository<ProspectImportBatch, Long> {

    List<ProspectImportBatch> findByFileSha256OrderByCreatedAtDesc(String fileSha256);

    boolean existsBySubmissionId(String submissionId);

    Page<ProspectImportBatch> findAllByOrderByCreatedAtDescIdDesc(Pageable pageable);
}
