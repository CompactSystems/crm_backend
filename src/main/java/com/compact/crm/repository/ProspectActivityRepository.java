package com.compact.crm.repository;

import com.compact.crm.entity.ProspectActivity;
import com.compact.crm.enums.ProspectActivityType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProspectActivityRepository extends JpaRepository<ProspectActivity, Long> {

    List<ProspectActivity> findByProspect_IdOrderByOccurredAtDescIdDesc(Long prospectId);

    boolean existsByProspect_IdAndActivityType(Long prospectId, ProspectActivityType activityType);
}
