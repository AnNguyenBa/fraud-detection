package com.fraud.detection.backend.model.dto.response;

public record TimeSeriesPointResponse(
        long bucket,
        String label,
        long totalTransactions,
        long fraudTransactions,
        long normalTransactions
) {
}
