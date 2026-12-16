package com.fraud.detection.backend.model.dto.response;

import java.util.List;

public record AlertDetailResponse(
        AlertSummaryResponse alert,
        TransactionDetailResponse transaction,
        TransactionScoreSummaryResponse score,
        List<AlertReviewResponse> reviews
) {
}
