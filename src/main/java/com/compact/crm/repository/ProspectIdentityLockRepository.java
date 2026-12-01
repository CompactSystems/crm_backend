package com.compact.crm.repository;

import com.compact.crm.entity.ProspectIdentityLock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ProspectIdentityLockRepository extends JpaRepository<ProspectIdentityLock, Integer> {

    // Always locked in id order, so two imports cannot deadlock each other.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT l FROM ProspectIdentityLock l WHERE l.id IN :ids ORDER BY l.id")
    List<ProspectIdentityLock> lockAll(@Param("ids") Collection<Integer> ids);
}
