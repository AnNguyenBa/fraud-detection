package com.fraud.detection.backend.exception;

import com.fraud.detection.backend.service.csvimport.OracleSourceCsvImportResult;
import org.springframework.http.HttpStatus;

public class OracleSourceCsvImportException extends RuntimeException {

    private final HttpStatus status;
    private final OracleSourceCsvImportResult partialResult;

    public OracleSourceCsvImportException(
            HttpStatus status,
            String message
    ) {
        this(status, message, null, null);
    }

    public OracleSourceCsvImportException(
            HttpStatus status,
            String message,
            Throwable cause
    ) {
        this(status, message, null, cause);
    }

    public OracleSourceCsvImportException(
            HttpStatus status,
            String message,
            OracleSourceCsvImportResult partialResult,
            Throwable cause
    ) {
        super(message, cause);
        this.status = status;
        this.partialResult = partialResult;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public OracleSourceCsvImportResult getPartialResult() {
        return partialResult;
    }
}
