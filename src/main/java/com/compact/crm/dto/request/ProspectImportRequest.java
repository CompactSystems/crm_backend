package com.compact.crm.dto.request;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;
import java.util.Map;

// One request shape for the three import steps (analyze, preview, confirm). The
// file travels as base64 inside the JSON body, so the application's multipart
// upload settings - shared with document uploads - are not touched. The server
// keeps nothing between steps: confirm re-reads and re-checks the same file.
@Getter
@Setter
@NoArgsConstructor
public class ProspectImportRequest {

    private String fileName;
    private byte[] content;

    // ---- preview + confirm ----
    private String sheetName;
    // field key -> column index (0-based); see service.prospect.ProspectField
    private Map<String, Integer> mapping;
    private String companySheetName;
    private Map<String, Integer> companyMapping;
    private String provider;

    // ---- confirm only (the first three are the values preview returned) ----
    private String fileSha256;
    private String reviewToken;
    private String submissionId;
    // row numbers of "possible match" rows the administrator chose to import
    private List<Integer> approvedRows;
    // null = the importing administrator
    private Long assignedEmployeeId;
    // required when this exact file has been imported before
    private boolean acknowledgeRepeat;
}
