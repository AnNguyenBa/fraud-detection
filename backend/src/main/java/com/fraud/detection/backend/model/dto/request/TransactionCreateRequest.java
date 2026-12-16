package com.fraud.detection.backend.model.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record TransactionCreateRequest(
        @NotNull(message = "time không được để trống")
        @DecimalMin(value = "0.0", message = "time không được âm")
        BigDecimal time,

        @NotNull(message = "amount không được để trống")
        @DecimalMin(value = "0.0", message = "amount không được âm")
        BigDecimal amount,

        @NotNull Double v1,
        @NotNull Double v2,
        @NotNull Double v3,
        @NotNull Double v4,
        @NotNull Double v5,
        @NotNull Double v6,
        @NotNull Double v7,
        @NotNull Double v8,
        @NotNull Double v9,
        @NotNull Double v10,
        @NotNull Double v11,
        @NotNull Double v12,
        @NotNull Double v13,
        @NotNull Double v14,
        @NotNull Double v15,
        @NotNull Double v16,
        @NotNull Double v17,
        @NotNull Double v18,
        @NotNull Double v19,
        @NotNull Double v20,
        @NotNull Double v21,
        @NotNull Double v22,
        @NotNull Double v23,
        @NotNull Double v24,
        @NotNull Double v25,
        @NotNull Double v26,
        @NotNull Double v27,
        @NotNull Double v28,

        Boolean scoreImmediately
) {
    public boolean shouldScoreImmediately() {
        return scoreImmediately == null || scoreImmediately;
    }
}
