package com.fraud.detection.backend.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ModelVersionActionRequest(
        @NotBlank(message = "Phiên bản mô hình không được để trống")
        String version,

        @Size(max = 500)
        String reason
) {
}
