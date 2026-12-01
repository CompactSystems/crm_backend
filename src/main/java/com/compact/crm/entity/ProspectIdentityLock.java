package com.compact.crm.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

// A fixed lock row used by the prospect import (service.prospect.ProspectIdentityLocks).
// Holds no data.
@Entity
@Table(name = "prospect_identity_locks")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ProspectIdentityLock {

    @Id
    private Integer id;
}
