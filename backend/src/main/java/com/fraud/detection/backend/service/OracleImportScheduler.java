package com.fraud.detection.backend.service;

import com.fraud.detection.backend.config.OracleImportProperties;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "oracle-import",
        name = "enabled",
        havingValue = "true"
)
public class OracleImportScheduler {

    private static final Logger logger =
            LoggerFactory.getLogger(OracleImportScheduler.class);

    private final OracleImportProperties properties;
    private final OracleImportService importService;

    @Scheduled(fixedDelayString = "${oracle-import.poll-interval:30000}")
    public void poll() {
        if (!properties.isEnabled() || !importService.isSourceConfigured()) {
            return;
        }

        properties.validateWhenEnabled();
        for (int pageNumber = 0;
             pageNumber < properties.getMaxPagesPerPoll();
             pageNumber++) {
            OracleImportPageResult result = importService.importNextPage();
            logger.info(
                    "Oracle import page completed: sourceSystem={}, read={}, imported={}, duplicates={}, invalid={}, cursor={}, hasMore={}",
                    properties.getSourceSystem(),
                    result.readCount(),
                    result.importedCount(),
                    result.duplicateCount(),
                    result.invalidCount(),
                    result.nextCursor(),
                    result.hasMore()
            );
            if (!result.hasMore()) {
                return;
            }
        }
    }
}
