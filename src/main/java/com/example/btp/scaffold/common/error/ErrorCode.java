package com.example.btp.scaffold.common.error;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public enum ErrorCode {

    JOB_NOT_FOUND(HttpStatus.NOT_FOUND, "Document job not found"),
    DOCUMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "Document not found"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "Resource not found"),
    JOB_NOT_RETRYABLE(HttpStatus.CONFLICT, "Only FAILED jobs can be retried"),
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Request validation failed"),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "Authentication required"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "Access denied"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "HTTP method not supported"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Content type not supported"),
    MALWARE_DETECTED(HttpStatus.UNPROCESSABLE_ENTITY, "Uploaded document failed malware scanning"),
    BTP_BINDING_MISSING(HttpStatus.SERVICE_UNAVAILABLE, "Required BTP service binding is missing"),
    BTP_INTEGRATION_FAILED(HttpStatus.BAD_GATEWAY, "External BTP service call failed"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected server error");

    private final HttpStatus status;
    private final String defaultMessage;

    ErrorCode(HttpStatus status, String defaultMessage) {
        this.status = status;
        this.defaultMessage = defaultMessage;
    }
}
