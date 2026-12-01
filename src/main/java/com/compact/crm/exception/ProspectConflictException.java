package com.compact.crm.exception;

// A prospect request that conflicts with the current state: stale edit, a
// changed or repeated import, or an action a converted prospect does not allow.
// Mapped to 409 in GlobalExceptionHandler; the code is the ApiError "error".
public class ProspectConflictException extends RuntimeException {

    public static final String STALE = "PROSPECT_CHANGED";
    public static final String CONVERTED = "PROSPECT_CONVERTED";
    public static final String PREVIEW_OUTDATED = "IMPORT_PREVIEW_OUTDATED";
    public static final String ALREADY_SUBMITTED = "IMPORT_ALREADY_SUBMITTED";
    public static final String REPEAT_UPLOAD = "IMPORT_REPEAT_UPLOAD";

    private final String code;

    public ProspectConflictException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
