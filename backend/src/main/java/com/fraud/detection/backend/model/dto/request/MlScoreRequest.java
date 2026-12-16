package com.fraud.detection.backend.model.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

public record MlScoreRequest(

        @NotEmpty(message = "Danh sách giao dịch không được để trống")
        @Size(max = 1000, message = "Tối đa 1000 giao dịch mỗi lần")
        List<Map<String, Object>> transactions

) {
}
