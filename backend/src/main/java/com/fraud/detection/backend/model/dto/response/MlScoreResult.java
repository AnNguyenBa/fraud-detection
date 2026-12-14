package com.fraud.detection.backend.model.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record MlScoreResult(

        @JsonProperty("anomaly_score")
        Double anomalyScore,

        @JsonProperty("fraud_probability")
        Double fraudProbability,

        @JsonProperty("top_features")
        List<MlScoreFeature> topFeatures,

        @JsonProperty("model_version")
        String modelVersion

) {
}
