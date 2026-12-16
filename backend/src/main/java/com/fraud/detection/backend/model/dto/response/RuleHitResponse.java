package com.fraud.detection.backend.model.dto.response;

import java.math.BigDecimal;

public record RuleHitResponse(
        Long id,
        String ruleCode,
        BigDecimal points,
        String detail
) {
}
