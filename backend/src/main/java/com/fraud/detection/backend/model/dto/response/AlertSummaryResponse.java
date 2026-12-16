package com.fraud.detection.backend.model.dto.response;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record AlertSummaryResponse(
        Long id,
        Long scoreId,
        Long txnId,
        BigDecimal txnAmount,
        BigDecimal txnTimeSec,
        String txnStatus,
        String status,
        String riskLevel,
        BigDecimal fraudProbability,
        BigDecimal anomalyScore,
        BigDecimal finalScore,
        String prediction,
        String modelVersion,
        LocalDateTime createdAt,
        AlertReviewResponse latestReview
) {
}
