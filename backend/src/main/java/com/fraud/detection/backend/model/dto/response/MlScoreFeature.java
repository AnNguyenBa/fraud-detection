package com.fraud.detection.backend.model.dto.response;

public record MlScoreFeature(
        String feature,
        Double importance
) {
}
