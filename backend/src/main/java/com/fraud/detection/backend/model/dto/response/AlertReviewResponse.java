package com.fraud.detection.backend.model.dto.response;

import java.time.LocalDateTime;

public record AlertReviewResponse(
        Long id,
        Long alertId,
        Long reviewerId,
        String reviewerUsername,
        String verdict,
        String note,
        LocalDateTime reviewedAt
) {
}
