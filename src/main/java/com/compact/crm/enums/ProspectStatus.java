package com.compact.crm.enums;

// Outreach status of a prospect. Conversion is NOT a status: a prospect is
// converted when Prospect.convertedAt is set.
public enum ProspectStatus {
    UNCONTACTED,
    CONTACTED,
    INTERESTED,
    NOT_INTERESTED,
    UNRESPONSIVE
}
