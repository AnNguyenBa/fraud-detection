package com.fraud.detection.backend.model.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

public record MlScoreRequest(

        @NotEmpty(message = "Danh sách giao dịch không được để trống")
        @Size(max = 1000, message = "Tối đa 1000 giao dịch mỗi lần")
        List<JsonNode> transactions

) {
}
