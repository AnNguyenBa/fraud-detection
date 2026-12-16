package com.fraud.detection.backend.model.dto.request;

import jakarta.validation.constraints.NotBlank;

public record AlertStatusUpdateRequest(
        @NotBlank(message = "Trạng thái cảnh báo không được để trống")
        String status
) {
}
