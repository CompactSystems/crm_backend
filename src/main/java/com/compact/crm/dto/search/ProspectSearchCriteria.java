package com.compact.crm.dto.search;

import com.compact.crm.enums.ProspectStatus;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.List;

// Bound from query parameters. Every filter is optional; different filters are
// AND-ed, the values within a multi-value filter are OR-ed.
@Getter
@Setter
public class ProspectSearchCriteria {

    private String search;
    private List<ProspectStatus> outreachStatus;
    // CONVERTED or NOT_CONVERTED
    private String conversion;
    private List<Long> assignedEmployeeId;
    private List<String> provider;
    private List<Long> importBatchId;
    // YES or NO
    private String hasEmail;
    private String hasLinkedin;
    private List<String> emailStatus;
    private List<String> seniority;
    private String company;
    private String jobTitle;
    private String department;
    // matches the person's city, state or country
    private String location;
    // industry / sector
    private String industry;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate createdFrom;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate createdTo;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate lastContactedFrom;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate lastContactedTo;
}
