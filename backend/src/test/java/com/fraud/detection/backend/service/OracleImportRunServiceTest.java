package com.fraud.detection.backend.service;

import com.fraud.detection.backend.config.OracleImportProperties;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OracleImportRunServiceTest {

    @Test
    void runsOnlyRequestedPagesAndAggregatesCounts() {
        OracleImportProperties properties = new OracleImportProperties();
        properties.setSourceSystem("source-a");
        properties.setMaxPagesPerPoll(3);
        OracleImportService importService = mock(OracleImportService.class);
        when(importService.importNextPage())
                .thenReturn(
                        new OracleImportPageResult(100, 98, 1, 1, "100", true),
                        new OracleImportPageResult(100, 100, 0, 0, "200", true)
                );
        OracleImportRunService runService =
                new OracleImportRunService(properties, importService);

        OracleImportRunResult result = runService.runPages(2);

        assertEquals(2, result.pagesProcessed());
        assertEquals(200, result.readCount());
        assertEquals(198, result.importedCount());
        assertEquals(1, result.duplicateCount());
        assertEquals(1, result.invalidCount());
        assertEquals("200", result.cursor());
        assertTrue(result.hasMore());
        verify(importService, times(2)).importNextPage();
    }

    @Test
    void stopsWhenSourceHasNoMorePages() {
        OracleImportProperties properties = new OracleImportProperties();
        properties.setMaxPagesPerPoll(5);
        OracleImportService importService = mock(OracleImportService.class);
        when(importService.importNextPage()).thenReturn(
                new OracleImportPageResult(7, 7, 0, 0, "7", false)
        );
        OracleImportRunService runService =
                new OracleImportRunService(properties, importService);

        OracleImportRunResult result = runService.runPages(5);

        assertEquals(1, result.pagesProcessed());
        assertFalse(result.hasMore());
        verify(importService).importNextPage();
    }

    @Test
    void rejectsPageLimitAboveConfiguredMaximum() {
        OracleImportProperties properties = new OracleImportProperties();
        properties.setMaxPagesPerPoll(2);
        OracleImportRunService runService = new OracleImportRunService(
                properties,
                mock(OracleImportService.class)
        );

        assertThrows(
                ResponseStatusException.class,
                () -> runService.runPages(3)
        );
    }
}
