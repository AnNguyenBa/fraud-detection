package com.fraud.detection.backend.service;

import com.fraud.detection.backend.config.OracleImportProperties;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OracleImportSchedulerTest {

    @Test
    void doesNotPollWhenDisabled() {
        OracleImportProperties properties = new OracleImportProperties();
        properties.setEnabled(false);
        OracleImportService service = mock(OracleImportService.class);
        OracleImportScheduler scheduler =
                new OracleImportScheduler(properties, service);

        scheduler.poll();

        verify(service, never()).importNextPage();
    }

    @Test
    void continuesAcrossPagesUntilSourceIsExhausted() {
        OracleImportProperties properties = new OracleImportProperties();
        properties.setEnabled(true);
        properties.setSourceSystem("source-a");
        properties.setMaxPagesPerPoll(5);
        OracleImportService service = mock(OracleImportService.class);
        when(service.isSourceConfigured()).thenReturn(true);
        when(service.importNextPage())
                .thenReturn(
                        new OracleImportPageResult(2, 2, 0, 0, "cursor-1", true),
                        new OracleImportPageResult(1, 1, 0, 0, "cursor-2", false)
                );
        OracleImportScheduler scheduler =
                new OracleImportScheduler(properties, service);

        scheduler.poll();

        verify(service, org.mockito.Mockito.times(2)).importNextPage();
    }

    @Test
    void stopsAfterConfiguredPageLimit() {
        OracleImportProperties properties = new OracleImportProperties();
        properties.setEnabled(true);
        properties.setSourceSystem("source-a");
        properties.setMaxPagesPerPoll(2);
        OracleImportService service = mock(OracleImportService.class);
        when(service.isSourceConfigured()).thenReturn(true);
        when(service.importNextPage()).thenReturn(
                new OracleImportPageResult(1, 1, 0, 0, "cursor-1", true)
        );
        OracleImportScheduler scheduler =
                new OracleImportScheduler(properties, service);

        scheduler.poll();

        verify(service, org.mockito.Mockito.times(2)).importNextPage();
    }

    @Test
    void doesNotPollWhenAdapterIsMissing() {
        OracleImportProperties properties = new OracleImportProperties();
        properties.setEnabled(true);
        properties.setSourceSystem("source-a");
        OracleImportService service = mock(OracleImportService.class);
        when(service.isSourceConfigured()).thenReturn(false);
        OracleImportScheduler scheduler =
                new OracleImportScheduler(properties, service);

        scheduler.poll();

        verify(service, never()).importNextPage();
    }
}
