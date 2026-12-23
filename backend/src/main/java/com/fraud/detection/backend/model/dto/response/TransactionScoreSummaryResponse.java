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
        BigDecimal thresholdUsed,
        BigDecimal latencyMs,
        String correlationId,
        String explanationMethod,
        List<MlScoreFeature> topFeatures,
        List<LocalExplanationFeature> localExplanations,
        List<RuleHitResponse> ruleHits,
        LocalDateTime scoredAt
) {
}
