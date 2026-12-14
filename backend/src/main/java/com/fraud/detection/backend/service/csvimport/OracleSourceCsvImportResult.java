package com.fraud.detection.backend.service.csvimport;

public record OracleSourceCsvImportResult(
        long rowsRead,
        long rowsImported,
        long rowsWithErrors,
        boolean completed,
        String message
) {
}
