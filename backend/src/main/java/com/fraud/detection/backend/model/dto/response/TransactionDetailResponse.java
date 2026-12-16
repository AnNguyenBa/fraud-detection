package com.fraud.detection.backend.model.dto.response;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public record TransactionDetailResponse(
        Long id,
        String source,
        String sourceSystem,
        String sourceTransactionId,
        BigDecimal timeSec,
        BigDecimal amount,
        String status,
        Integer classLabel,
        LocalDateTime createdAt,
        Map<String, Double> features,
        TransactionScoreSummaryResponse latestScore,
        List<TransactionScoreSummaryResponse> scoreHistory,
        AlertSummaryResponse alert
) {
}
