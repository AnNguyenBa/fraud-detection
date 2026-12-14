package com.fraud.detection.backend.service;

import com.fraud.detection.backend.config.OracleImportProperties;
import com.fraud.detection.backend.model.entity.SourceImportState;
import com.fraud.detection.backend.model.entity.Txn;
import com.fraud.detection.backend.repository.SourceImportErrorRepository;
import com.fraud.detection.backend.repository.SourceImportStateRepository;
import com.fraud.detection.backend.repository.TxnRepository;
import com.fraud.detection.backend.source.oracle.OracleTransactionSource;
import com.fraud.detection.backend.source.oracle.SourcePage;
import com.fraud.detection.backend.source.oracle.SourceTransaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OracleImportServiceTest {

    private static final String SOURCE_SYSTEM = "source-a";

    private ObjectProvider<OracleTransactionSource> sourceProvider;
    private OracleTransactionSource source;
    private OracleImportProperties properties;
    private SourceImportStateRepository stateRepository;
    private SourceImportErrorRepository errorRepository;
    private TxnRepository txnRepository;
    private OracleImportService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        sourceProvider = mock(ObjectProvider.class);
        source = mock(OracleTransactionSource.class);
        properties = new OracleImportProperties();
        properties.setEnabled(true);
        properties.setSourceSystem(SOURCE_SYSTEM);
        properties.setBatchSize(100);
        stateRepository = mock(SourceImportStateRepository.class);
        errorRepository = mock(SourceImportErrorRepository.class);
        txnRepository = mock(TxnRepository.class);
        when(sourceProvider.getIfAvailable()).thenReturn(source);
        service = new OracleImportService(
                sourceProvider,
                properties,
                stateRepository,
                errorRepository,
                txnRepository
        );
    }

    @Test
    void importsFirstPageAndPersistsNextCursor() {
        SourceImportState state = state(null);
        when(stateRepository.findBySourceSystemForUpdate(SOURCE_SYSTEM))
                .thenReturn(Optional.of(state));
        when(source.fetchPage(null, 100))
                .thenReturn(new SourcePage(
                        List.of(transaction("txn-1"), transaction("txn-2")),
                        "cursor-2",
                        false
                ));
        when(txnRepository.findBySourceSystemAndSourceTransactionIdIn(
                eq(SOURCE_SYSTEM),
                anyCollection()
        )).thenReturn(List.of());

        OracleImportPageResult result = service.importNextPage();

        assertEquals(2, result.readCount());
        assertEquals(2, result.importedCount());
        assertEquals(0, result.duplicateCount());
        assertEquals(0, result.invalidCount());
        assertEquals("cursor-2", state.getCursorValue());
        verify(txnRepository).saveAll(anyIterable());
        verify(stateRepository).save(state);
    }

    @Test
    void usesPersistedCursorToFetchNextPage() {
        SourceImportState state = state("cursor-1");
        when(stateRepository.findBySourceSystemForUpdate(SOURCE_SYSTEM))
                .thenReturn(Optional.of(state));
        when(source.fetchPage("cursor-1", 100))
                .thenReturn(new SourcePage(List.of(), "cursor-1", false));

        OracleImportPageResult result = service.importNextPage();

        assertEquals("cursor-1", result.nextCursor());
        assertEquals(0, result.readCount());
        verify(source).fetchPage("cursor-1", 100);
        verify(txnRepository, never()).saveAll(anyIterable());
    }

    @Test
    void createsInitialStateAndHandlesAnEmptySourcePageWhenSchedulerIsDisabled() {
        properties.setEnabled(false);
        SourceImportState initialState = state(null);
        when(stateRepository.findBySourceSystemForUpdate(SOURCE_SYSTEM))
                .thenReturn(Optional.empty());
        when(stateRepository.saveAndFlush(any(SourceImportState.class)))
                .thenReturn(initialState);
        when(source.fetchPage(null, 100))
                .thenReturn(new SourcePage(List.of(), null, false));

        OracleImportPageResult result = service.importNextPage();

        assertEquals(0, result.readCount());
        assertEquals(0, result.importedCount());
        org.junit.jupiter.api.Assertions.assertNull(result.nextCursor());
        verify(stateRepository).saveAndFlush(any(SourceImportState.class));
        verify(stateRepository).save(initialState);
        verify(txnRepository, never()).saveAll(anyIterable());
    }

    @Test
    void skipsTransactionsAlreadyImportedBySourceIdentity() {
        SourceImportState state = state("cursor-1");
        Txn existing = new Txn();
        existing.setSourceTransactionId("txn-1");
        when(stateRepository.findBySourceSystemForUpdate(SOURCE_SYSTEM))
                .thenReturn(Optional.of(state));
        when(source.fetchPage("cursor-1", 100))
                .thenReturn(new SourcePage(
                        List.of(transaction("txn-1")),
                        "cursor-2",
                        false
                ));
        when(txnRepository.findBySourceSystemAndSourceTransactionIdIn(
                eq(SOURCE_SYSTEM),
                anyCollection()
        )).thenReturn(List.of(existing));

        OracleImportPageResult result = service.importNextPage();

        assertEquals(0, result.importedCount());
        assertEquals(1, result.duplicateCount());
        verify(txnRepository, never()).saveAll(anyIterable());
        verify(stateRepository).save(state);
    }

    @Test
    void recordsInvalidTransactionAndContinuesThePage() {
        SourceImportState state = state("cursor-1");
        when(stateRepository.findBySourceSystemForUpdate(SOURCE_SYSTEM))
                .thenReturn(Optional.of(state));
        when(source.fetchPage("cursor-1", 100))
                .thenReturn(new SourcePage(
                        List.of(transactionWithInvalidFeature("txn-invalid")),
                        "cursor-2",
                        false
                ));
        when(txnRepository.findBySourceSystemAndSourceTransactionIdIn(
                eq(SOURCE_SYSTEM),
                anyCollection()
        )).thenReturn(List.of());
        when(errorRepository.findBySourceSystemAndSourceTransactionId(
                SOURCE_SYSTEM,
                "txn-invalid"
        )).thenReturn(Optional.empty());

        OracleImportPageResult result = service.importNextPage();

        assertEquals(1, result.invalidCount());
        assertEquals(0, result.importedCount());
        assertEquals("cursor-2", state.getCursorValue());
        verify(errorRepository).save(any());
        verify(txnRepository, never()).saveAll(anyIterable());
    }

    @Test
    void databaseFailureDoesNotAdvanceCursor() {
        SourceImportState state = state("cursor-1");
        when(stateRepository.findBySourceSystemForUpdate(SOURCE_SYSTEM))
                .thenReturn(Optional.of(state));
        when(source.fetchPage("cursor-1", 100))
                .thenReturn(new SourcePage(
                        List.of(transaction("txn-1")),
                        "cursor-2",
                        false
                ));
        when(txnRepository.findBySourceSystemAndSourceTransactionIdIn(
                eq(SOURCE_SYSTEM),
                anyCollection()
        )).thenReturn(List.of());
        org.mockito.Mockito.doThrow(new DataIntegrityViolationException(
                "database write failed"
        )).when(txnRepository).saveAll(anyIterable());

        assertThrows(
                DataIntegrityViolationException.class,
                () -> service.importNextPage()
        );

        assertEquals("cursor-1", state.getCursorValue());
        verify(stateRepository, never()).save(state);
    }

    @Test
    void importingTheSamePageAgainDoesNotCreateAnotherTransaction() {
        SourceImportState state = state("cursor-1");
        Txn existing = new Txn();
        existing.setSourceTransactionId("txn-1");
        when(stateRepository.findBySourceSystemForUpdate(SOURCE_SYSTEM))
                .thenReturn(Optional.of(state));
        when(source.fetchPage("cursor-1", 100))
                .thenReturn(new SourcePage(
                        List.of(transaction("txn-1")),
                        "cursor-2",
                        false
                ));
        when(txnRepository.findBySourceSystemAndSourceTransactionIdIn(
                eq(SOURCE_SYSTEM),
                anyCollection()
        ))
                .thenReturn(List.of())
                .thenReturn(List.of(existing));

        OracleImportPageResult first = service.importNextPage();
        state.setCursorValue("cursor-1");
        OracleImportPageResult replay = service.importNextPage();

        assertEquals(1, first.importedCount());
        assertEquals(1, replay.duplicateCount());
        verify(txnRepository).saveAll(anyIterable());
    }

    @Test
    void rejectsPageThatDoesNotAdvanceCursor() {
        SourceImportState state = state("cursor-1");
        when(stateRepository.findBySourceSystemForUpdate(SOURCE_SYSTEM))
                .thenReturn(Optional.of(state));
        when(source.fetchPage("cursor-1", 100))
                .thenReturn(new SourcePage(
                        List.of(transaction("txn-1")),
                        "cursor-1",
                        true
                ));

        assertThrows(
                IllegalStateException.class,
                () -> service.importNextPage()
        );

        verify(txnRepository, never()).saveAll(anyIterable());
        verify(stateRepository, never()).save(state);
    }

    private SourceImportState state(String cursor) {
        SourceImportState state = new SourceImportState();
        state.setSourceSystem(SOURCE_SYSTEM);
        state.setCursorValue(cursor);
        return state;
    }

    private SourceTransaction transaction(String id) {
        return new SourceTransaction(
                SOURCE_SYSTEM, id, BigDecimal.valueOf(1000),
                new BigDecimal("250.00"),
                0.1, 0.2, 0.3, 0.1, 0.2, 0.1, 0.1, 0.2,
                0.1, 0.2, 0.1, 0.1, 0.2, 0.1, 0.2, 0.1,
                0.1, 0.2, 0.1, 0.1, 0.2, 0.1, 0.1, 0.2,
                0.1, 0.2, 0.1, 0.2
        );
    }

    private SourceTransaction transactionWithInvalidFeature(String id) {
        SourceTransaction valid = transaction(id);
        return new SourceTransaction(
                valid.sourceSystem(),
                valid.stableSourceTransactionId(),
                valid.time(),
                valid.amount(),
                null,
                valid.v2(), valid.v3(), valid.v4(), valid.v5(), valid.v6(),
                valid.v7(), valid.v8(), valid.v9(), valid.v10(), valid.v11(),
                valid.v12(), valid.v13(), valid.v14(), valid.v15(), valid.v16(),
                valid.v17(), valid.v18(), valid.v19(), valid.v20(), valid.v21(),
                valid.v22(), valid.v23(), valid.v24(), valid.v25(), valid.v26(),
                valid.v27(), valid.v28()
        );
    }
}
