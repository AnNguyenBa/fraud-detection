package com.fraud.detection.backend.service;

public record OracleImportPageResult(
        int readCount,
        int importedCount,
        int duplicateCount,
        int invalidCount,
        String nextCursor,
        boolean hasMore
) {
}
