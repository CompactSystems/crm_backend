package com.compact.crm.exception;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.LocalDateTime;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiError> handleResourceNotFound(ResourceNotFoundException ex) {

        ex.printStackTrace();

        ApiError error = new ApiError(
                LocalDateTime.now().toString(),
                HttpStatus.NOT_FOUND.value(),
                HttpStatus.NOT_FOUND.getReasonPhrase(),
                ex.getMessage()
        );

        return new ResponseEntity<>(error, HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiError> handleIllegalArgument(IllegalArgumentException ex) {

        ex.printStackTrace();

        ApiError error = new ApiError(
                LocalDateTime.now().toString(),
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                ex.getMessage()
        );

        return new ResponseEntity<>(error, HttpStatus.BAD_REQUEST);
    }


    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidationException(MethodArgumentNotValidException ex) {

        ex.printStackTrace();

        String message = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .findFirst()
                .map(fieldError -> fieldError.getDefaultMessage())
                .orElse("Please check the entered details.");

        ApiError error = new ApiError(
                LocalDateTime.now().toString(),
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                message
        );

        return new ResponseEntity<>(error, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleDataIntegrityViolation(DataIntegrityViolationException ex) {

        ex.printStackTrace();

        String message = "Unable to save the record.";

        String errorText = "";

        if (ex.getMostSpecificCause() != null) {
            errorText = ex.getMostSpecificCause().getMessage().toLowerCase();
        }

        if (errorText.contains("phone")) {

            message = "A record with this phone number already exists.";

        }
        else if (errorText.contains("email")) {

            message = "A record with this email address already exists.";

        }
        else if (errorText.contains("role")) {

            message = "Please select a valid role.";

        }

        ApiError error = new ApiError(
                LocalDateTime.now().toString(),
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                message
        );

        return new ResponseEntity<>(error, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(InvalidDataAccessApiUsageException.class)
    public ResponseEntity<ApiError> handleInvalidData(InvalidDataAccessApiUsageException ex) {

        ex.printStackTrace();

        ApiError error = new ApiError(
                LocalDateTime.now().toString(),
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                "Please fill in all the required fields."
        );

        return new ResponseEntity<>(error, HttpStatus.BAD_REQUEST);
    }

    // A body that is missing, not valid JSON, or has a value of the wrong type
    // (e.g. an unknown enum constant) is the caller's mistake: 400, not the 500
    // the catch-all below would otherwise produce.
    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadableBody(
            org.springframework.http.converter.HttpMessageNotReadableException ex) {

        ApiError error = new ApiError(
                LocalDateTime.now().toString(),
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                "The request body is missing or malformed."
        );

        return new ResponseEntity<>(error, HttpStatus.BAD_REQUEST);
    }

    // A required query parameter that was not sent is the caller's mistake: 400.
    @ExceptionHandler(org.springframework.web.bind.MissingServletRequestParameterException.class)
    public ResponseEntity<ApiError> handleMissingParameter(
            org.springframework.web.bind.MissingServletRequestParameterException ex) {

        ApiError error = new ApiError(
                LocalDateTime.now().toString(),
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                "The required parameter '" + ex.getParameterName() + "' is missing."
        );

        return new ResponseEntity<>(error, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(TooManyRequestsException.class)
    public ResponseEntity<ApiError> handleTooManyRequests(TooManyRequestsException ex) {

        ApiError error = new ApiError(
                LocalDateTime.now().toString(),
                HttpStatus.TOO_MANY_REQUESTS.value(),
                HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                ex.getMessage()
        );

        ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS);

        if (ex.getRetryAfterSeconds() != null) {
            response.header(org.springframework.http.HttpHeaders.RETRY_AFTER,
                    String.valueOf(Math.max(1, ex.getRetryAfterSeconds())));
        }

        return response.body(error);
    }

    // The caller's own mailbox is missing / needs reconnecting / is not the one
    // the batch was started from: a conflict the user resolves, not a server error.
    @ExceptionHandler(MailboxUnavailableException.class)
    public ResponseEntity<ApiError> handleMailboxUnavailable(MailboxUnavailableException ex) {

        ApiError error = new ApiError(
                LocalDateTime.now().toString(),
                HttpStatus.CONFLICT.value(),
                ex.getCode(),
                ex.getMessage()
        );

        return new ResponseEntity<>(error, HttpStatus.CONFLICT);
    }

    // A prospect or prospect import request that conflicts with the current state.
    @ExceptionHandler(ProspectConflictException.class)
    public ResponseEntity<ApiError> handleProspectConflict(ProspectConflictException ex) {

        ApiError error = new ApiError(
                LocalDateTime.now().toString(),
                HttpStatus.CONFLICT.value(),
                ex.getCode(),
                ex.getMessage()
        );

        return new ResponseEntity<>(error, HttpStatus.CONFLICT);
    }

    // A backup is already running, or the requested backup cannot be downloaded.
    @ExceptionHandler(BackupConflictException.class)
    public ResponseEntity<ApiError> handleBackupConflict(BackupConflictException ex) {

        ApiError error = new ApiError(
                LocalDateTime.now().toString(),
                HttpStatus.CONFLICT.value(),
                ex.getCode(),
                ex.getMessage()
        );

        return new ResponseEntity<>(error, HttpStatus.CONFLICT);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> handleAccessDeniedException(AccessDeniedException ex) {

        ex.printStackTrace();

        ApiError error = new ApiError(
                LocalDateTime.now().toString(),
                HttpStatus.FORBIDDEN.value(),
                HttpStatus.FORBIDDEN.getReasonPhrase(),
                "You do not have permission to perform this action."
        );

        return new ResponseEntity<>(error, HttpStatus.FORBIDDEN);
    }

    // Bad credentials / unknown user at login. Previously uncaught here, so
    // it fell through to the generic 500 handler below - a wrong password
    // is a client error (401), not a server failure. Encountered while
    // wiring AUTH.FAILED_LOGIN activity logging around this exact
    // authenticationManager.authenticate() call in AuthService.
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiError> handleAuthenticationException(AuthenticationException ex) {

        ApiError error = new ApiError(
                LocalDateTime.now().toString(),
                HttpStatus.UNAUTHORIZED.value(),
                HttpStatus.UNAUTHORIZED.getReasonPhrase(),
                "Invalid email or password."
        );

        return new ResponseEntity<>(error, HttpStatus.UNAUTHORIZED);
    }

    // An optional integration this request needs is not configured here (see
    // IntegrationNotConfiguredException) - the feature is unavailable, not
    // broken, so 503 rather than the 502 below. More specific than
    // IllegalStateException, so Spring picks this handler for it.
    @ExceptionHandler(IntegrationNotConfiguredException.class)
    public ResponseEntity<ApiError> handleIntegrationNotConfigured(IntegrationNotConfiguredException ex) {

        ApiError error = new ApiError(
                LocalDateTime.now().toString(),
                HttpStatus.SERVICE_UNAVAILABLE.value(),
                HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase(),
                ex.getMessage()
        );

        return new ResponseEntity<>(error, HttpStatus.SERVICE_UNAVAILABLE);
    }

    // Email compose/send failures (see service.LeadEmailService.sendMail) -
    // a misconfigured or unreachable SMTP provider, or a malformed message.
    // Mapped to 502 (this server, acting as a client to the mail provider,
    // got a bad response) rather than falling through to the generic 500
    // handler below, which would still work but loses the more specific
    // status. The exception's own message is safe to surface here since
    // LeadEmailService only ever sets a user-facing message on it, never the
    // raw provider error.
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ApiError> handleIllegalStateException(IllegalStateException ex) {

        ex.printStackTrace();

        ApiError error = new ApiError(
                LocalDateTime.now().toString(),
                HttpStatus.BAD_GATEWAY.value(),
                HttpStatus.BAD_GATEWAY.getReasonPhrase(),
                ex.getMessage()
        );

        return new ResponseEntity<>(error, HttpStatus.BAD_GATEWAY);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleGeneralException(Exception ex) {

        ex.printStackTrace();

        ApiError error = new ApiError(
                LocalDateTime.now().toString(),
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                HttpStatus.INTERNAL_SERVER_ERROR.getReasonPhrase(),
                "Something went wrong while processing your request. Please try again."
        );

        return new ResponseEntity<>(error, HttpStatus.INTERNAL_SERVER_ERROR);
    }
}