package com.fraud.detection.backend.model.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record AbExperimentUpdateRequest(
        @NotBlank(message = "Control version không được để trống")
        String controlVersion,

        @NotBlank(message = "Candidate version không được để trống")
        String candidateVersion,

        @Min(0)
        @Max(100)
        int trafficPercent,

        @Min(10)
        int minSamplesRequired,

        boolean active,

        String name
) {
}
