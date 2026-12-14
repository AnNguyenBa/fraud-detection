package com.fraud.detection.backend.service;

import com.fraud.detection.backend.config.OracleImportProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OracleImportRunService {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(OracleImportRunService.class);

    private final OracleImportProperties properties;
    private final OracleImportService importService;

    public OracleImportRunService(
            OracleImportProperties properties,
            OracleImportService importService
    ) {
        this.properties = properties;
        this.importService = importService;
    }

    public OracleImportRunResult runPages(int maxPages) {
        if (properties.getMaxPagesPerPoll() < 1
                || maxPages < 1
                || maxPages > properties.getMaxPagesPerPoll()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "maxPages must be between 1 and oracle-import.max-pages-per-poll"
            );
        }

        int pagesProcessed = 0;
        int readCount = 0;
        int importedCount = 0;
        int duplicateCount = 0;
        int invalidCount = 0;
        String cursor = null;
        boolean hasMore = true;

        while (pagesProcessed < maxPages && hasMore) {
            OracleImportPageResult page = importService.importNextPage();
            pagesProcessed++;
            readCount += page.readCount();
            importedCount += page.importedCount();
            duplicateCount += page.duplicateCount();
            invalidCount += page.invalidCount();
            cursor = page.nextCursor();
            hasMore = page.hasMore();

            LOGGER.info(
                    "Oracle manual import page completed: sourceSystem={}, page={}, read={}, imported={}, duplicates={}, invalid={}, cursor={}, hasMore={}",
                    properties.getSourceSystem(),
                    pagesProcessed,
                    page.readCount(),
                    page.importedCount(),
                    page.duplicateCount(),
                    page.invalidCount(),
                    cursor,
                    hasMore
            );
        }

        OracleImportRunResult result = new OracleImportRunResult(
                pagesProcessed,
                readCount,
                importedCount,
                duplicateCount,
                invalidCount,
                cursor,
                hasMore
        );
        LOGGER.info(
                "Oracle manual import run finished: sourceSystem={}, pages={}, read={}, imported={}, duplicates={}, invalid={}, cursor={}, hasMore={}",
                properties.getSourceSystem(),
                pagesProcessed,
                readCount,
                importedCount,
                duplicateCount,
                invalidCount,
                cursor,
                hasMore
        );
        return result;
    }
}
