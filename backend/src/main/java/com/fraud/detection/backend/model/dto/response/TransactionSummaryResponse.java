package com.fraud.detection.backend.model.dto.response;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record TransactionSummaryResponse(
        Long id,
        String source,
        String sourceSystem,
        String sourceTransactionId,
        BigDecimal timeSec,
        BigDecimal amount,
        String status,
        LocalDateTime createdAt,
        TransactionScoreSummaryResponse latestScore,
        Long alertId,
        String alertStatus
) {
}
