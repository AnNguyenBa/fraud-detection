package com.fraud.detection.backend.model.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record MlScoreResponse(

        String status,

        Integer total,

        @JsonProperty("model_version")
        String modelVersion,

        List<MlScoreResult> results

) {
}
