package com.fraud.detection.backend.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AlertReviewCreateRequest(
        @NotBlank(message = "Kết luận rà soát không được để trống")
        String verdict,

        @Size(max = 1000, message = "Ghi chú tối đa 1000 ký tự")
        String note,

        String nextAlertStatus
) {
}
