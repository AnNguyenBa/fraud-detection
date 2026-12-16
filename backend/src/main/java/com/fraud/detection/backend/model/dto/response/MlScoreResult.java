package com.fraud.detection.backend.model.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record MlScoreResult(

        @JsonProperty("anomaly_score")
        Double anomalyScore,

        @JsonProperty("fraud_probability")
        Double fraudProbability,

        @JsonProperty("is_fraud")
        Boolean isFraud,

        @JsonProperty("is_anomaly")
        Boolean isAnomaly,

        @JsonProperty("risk_level")
        String riskLevel,

        String prediction,

        @JsonProperty("top_features")
        List<MlScoreFeature> topFeatures,

        @JsonProperty("model_version")
        String modelVersion,

        @JsonProperty("txn_id")
        Long txnId,

        @JsonProperty("score_id")
        Long scoreId,

        @JsonProperty("alert_id")
        Long alertId,

        @JsonProperty("rule_score")
        BigDecimal ruleScore,

        @JsonProperty("final_score")
        BigDecimal finalScore,

        @JsonProperty("scored_at")
        LocalDateTime scoredAt

) {
    public MlScoreResult(
            Double anomalyScore,
            Double fraudProbability,
            List<MlScoreFeature> topFeatures,
            String modelVersion
    ) {
        this(
                anomalyScore,
                fraudProbability,
                null,
                null,
                null,
                null,
                topFeatures,
                modelVersion,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }
}
