package com.fraud.detection.backend.model.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record MlScoreResponse(

        String status,

        Integer total,

        @JsonProperty("model_version")
        String modelVersion,

        @JsonProperty("threshold_used")
        Double thresholdUsed,

        @JsonProperty("correlation_id")
        String correlationId,

        @JsonProperty("latency_ms")
        Double latencyMs,

        List<MlScoreResult> results

) {
    public MlScoreResponse(
            String status,
            Integer total,
            String modelVersion,
            List<MlScoreResult> results
    ) {
        this(status, total, modelVersion, null, null, null, results);
    }
}
