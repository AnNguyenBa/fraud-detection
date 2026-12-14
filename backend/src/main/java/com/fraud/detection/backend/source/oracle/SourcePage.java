package com.fraud.detection.backend.source.oracle;

import java.util.List;
import java.util.Objects;

public record SourcePage(
        List<SourceTransaction> transactions,
        String nextCursor,
        boolean hasMore
) {

    public SourcePage {
        transactions = List.copyOf(
                Objects.requireNonNull(transactions, "transactions")
        );
        if (hasMore && (nextCursor == null || nextCursor.isBlank())) {
            throw new IllegalArgumentException(
                    "A page with more data must provide a next cursor"
            );
        }
    }
}
