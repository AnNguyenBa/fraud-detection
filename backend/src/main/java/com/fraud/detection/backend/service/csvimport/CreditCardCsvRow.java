package com.fraud.detection.backend.service.csvimport;

import java.math.BigDecimal;
import java.util.List;

public record CreditCardCsvRow(
        long sourceTransactionId,
        BigDecimal timeSec,
        List<BigDecimal> features,
        BigDecimal amount,
        int classLabel
) {
}
