package com.fraud.detection.backend.service;

public record OracleImportRunResult(
        int pagesProcessed,
        int readCount,
        int importedCount,
        int duplicateCount,
        int invalidCount,
        String cursor,
        boolean hasMore
) {
}
