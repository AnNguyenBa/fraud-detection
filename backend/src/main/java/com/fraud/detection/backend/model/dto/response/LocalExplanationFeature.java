package com.fraud.detection.backend.model.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;

public record LocalExplanationFeature(
        String feature,
        Double value,
        @JsonProperty("shap_value")
        Double shapValue,
        String impact
) {
}
