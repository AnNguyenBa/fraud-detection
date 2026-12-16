package com.fraud.detection.backend.model.dto.response;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record TransactionScoreSummaryResponse(
        Long id,
        String modelVersion,
        BigDecimal anomalyScore,
        BigDecimal fraudProbability,
        BigDecimal ruleScore,
        BigDecimal finalScore,
        String riskLevel,
        boolean isFraud,
        boolean isAnomaly,
        String prediction,
        List<MlScoreFeature> topFeatures,
        List<RuleHitResponse> ruleHits,
        LocalDateTime scoredAt
) {
}
