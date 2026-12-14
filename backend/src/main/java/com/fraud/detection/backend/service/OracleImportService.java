package com.fraud.detection.backend.service;

import com.fraud.detection.backend.config.OracleImportProperties;
import com.fraud.detection.backend.model.entity.SourceImportError;
import com.fraud.detection.backend.model.entity.SourceImportState;
import com.fraud.detection.backend.model.entity.Txn;
import com.fraud.detection.backend.repository.SourceImportErrorRepository;
import com.fraud.detection.backend.repository.SourceImportStateRepository;
import com.fraud.detection.backend.repository.TxnRepository;
import com.fraud.detection.backend.source.oracle.OracleTransactionSource;
import com.fraud.detection.backend.source.oracle.SourcePage;
import com.fraud.detection.backend.source.oracle.SourceTransaction;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class OracleImportService {

    private static final String ORACLE_SOURCE = "ORACLE";
    private static final String WAITING_STATUS = "CHO_CHAM";
    private static final int MAX_SOURCE_ID_LENGTH = 256;

    private final ObjectProvider<OracleTransactionSource> sourceProvider;
    private final OracleImportProperties properties;
    private final SourceImportStateRepository stateRepository;
    private final SourceImportErrorRepository errorRepository;
    private final TxnRepository txnRepository;

    public OracleImportService(
            ObjectProvider<OracleTransactionSource> sourceProvider,
            OracleImportProperties properties,
            SourceImportStateRepository stateRepository,
            SourceImportErrorRepository errorRepository,
            TxnRepository txnRepository
    ) {
        this.sourceProvider = sourceProvider;
        this.properties = properties;
        this.stateRepository = stateRepository;
        this.errorRepository = errorRepository;
        this.txnRepository = txnRepository;
    }

    @Transactional
    public OracleImportPageResult importNextPage() {
        properties.validateWhenEnabled();
        if (properties.getBatchSize() < 1 || properties.getBatchSize() > 1000) {
            throw new IllegalStateException(
                    "Oracle import batch-size must be between 1 and 1000"
            );
        }
        String sourceSystem = properties.getSourceSystem();
        if (sourceSystem == null || sourceSystem.isBlank()) {
            throw new IllegalStateException(
                    "Oracle import source-system is not configured"
            );
        }

        OracleTransactionSource source = sourceProvider.getIfAvailable();
        if (source == null) {
            throw new IllegalStateException(
                    "No OracleTransactionSource adapter is configured"
            );
        }

        SourceImportState state = getOrCreateLockedState(sourceSystem);
        String currentCursor = state.getCursorValue();
        SourcePage page = source.fetchPage(currentCursor, properties.getBatchSize());
        validatePage(page, currentCursor, properties.getBatchSize());

        Set<String> pageIds = getStableIds(page.transactions(), sourceSystem);
        Set<String> existingIds = findExistingIds(sourceSystem, pageIds);
        Set<String> seenIds = new HashSet<>();
        List<Txn> newTransactions = new ArrayList<>();
        int duplicateCount = 0;
        int invalidCount = 0;

        for (SourceTransaction sourceTransaction : page.transactions()) {
            String transactionId = sourceTransaction.stableSourceTransactionId();
            String validationError = validateTransaction(sourceTransaction);

            if (existingIds.contains(transactionId) || !seenIds.add(transactionId)) {
                duplicateCount++;
                continue;
            }

            if (validationError != null) {
                recordImportError(
                        sourceSystem,
                        transactionId,
                        validationError
                );
                invalidCount++;
                continue;
            }

            errorRepository.deleteBySourceSystemAndSourceTransactionId(
                    sourceSystem,
                    transactionId
            );
            newTransactions.add(toTxn(sourceTransaction));
        }

        if (!newTransactions.isEmpty()) {
            txnRepository.saveAll(newTransactions);
        }

        LocalDateTime now = LocalDateTime.now();
        String nextCursor = page.nextCursor() == null
                ? currentCursor
                : page.nextCursor();
        state.setCursorValue(nextCursor);
        state.setUpdatedAt(now);
        state.setLastSuccessAt(now);
        stateRepository.save(state);

        return new OracleImportPageResult(
                page.transactions().size(),
                newTransactions.size(),
                duplicateCount,
                invalidCount,
                nextCursor,
                page.hasMore()
        );
    }

    public boolean isSourceConfigured() {
        return sourceProvider.getIfAvailable() != null;
    }

    private SourceImportState getOrCreateLockedState(String sourceSystem) {
        Optional<SourceImportState> existing =
                stateRepository.findBySourceSystemForUpdate(sourceSystem);
        if (existing.isPresent()) {
            return existing.get();
        }

        SourceImportState initialState = new SourceImportState();
        initialState.setSourceSystem(sourceSystem);
        initialState.setUpdatedAt(LocalDateTime.now());
        try {
            return stateRepository.saveAndFlush(initialState);
        } catch (DataIntegrityViolationException exception) {
            throw new IllegalStateException(
                    "Concurrent Oracle import initialized the source cursor; retry the next poll",
                    exception
            );
        }
    }

    private void validatePage(
            SourcePage page,
            String currentCursor,
            int batchSize
    ) {
        if (page == null) {
            throw new IllegalStateException(
                    "OracleTransactionSource returned no page"
            );
        }
        if (page.transactions().size() > batchSize) {
            throw new IllegalStateException(
                    "OracleTransactionSource returned more rows than the requested limit"
            );
        }
        if ((page.hasMore() || !page.transactions().isEmpty())
                && (page.nextCursor() == null || page.nextCursor().isBlank())) {
            throw new IllegalStateException(
                    "OracleTransactionSource must provide a cursor when data is returned"
            );
        }
        if ((page.hasMore() || !page.transactions().isEmpty())
                && page.nextCursor().equals(currentCursor)) {
            throw new IllegalStateException(
                    "OracleTransactionSource did not advance the cursor"
            );
        }
    }

    private Set<String> getStableIds(
            Collection<SourceTransaction> transactions,
            String expectedSourceSystem
    ) {
        Set<String> ids = new HashSet<>();
        for (SourceTransaction transaction : transactions) {
            if (transaction == null) {
                throw new IllegalStateException(
                        "OracleTransactionSource returned a null transaction"
                );
            }
            if (!expectedSourceSystem.equals(transaction.sourceSystem())) {
                throw new IllegalStateException(
                        "OracleTransactionSource returned an unexpected source system"
                );
            }
            String transactionId = transaction.stableSourceTransactionId();
            if (transactionId == null || transactionId.isBlank()
                    || transactionId.length() > MAX_SOURCE_ID_LENGTH) {
                throw new IllegalStateException(
                        "OracleTransactionSource returned a missing or oversized stable transaction ID"
                );
            }
            ids.add(transactionId);
        }
        return ids;
    }

    private Set<String> findExistingIds(
            String sourceSystem,
            Set<String> sourceTransactionIds
    ) {
        if (sourceTransactionIds.isEmpty()) {
            return Set.of();
        }
        return txnRepository
                .findBySourceSystemAndSourceTransactionIdIn(
                        sourceSystem,
                        sourceTransactionIds
                )
                .stream()
                .map(Txn::getSourceTransactionId)
                .collect(Collectors.toSet());
    }

    private String validateTransaction(
            SourceTransaction transaction
    ) {
        if (transaction.time() == null || transaction.time().signum() < 0) {
            return "time must be a non-negative number";
        }
        BigDecimal normalizedTime = transaction.time().stripTrailingZeros();
        long integerDigits = (long) normalizedTime.precision()
                - normalizedTime.scale();
        if (normalizedTime.precision() > 38 || integerDigits > 38
                || normalizedTime.scale() > 38
                || !Double.isFinite(transaction.time().doubleValue())) {
            return "time exceeds the supported numeric range";
        }
        if (transaction.amount() == null || transaction.amount().signum() < 0) {
            return "amount must be a non-negative number";
        }
        try {
            transaction.amount().setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException exception) {
            return "amount cannot have more than two decimal places";
        }
        if (transaction.amount().setScale(2, RoundingMode.UNNECESSARY).precision() > 14) {
            return "amount exceeds the TXN column precision";
        }
        if (!Double.isFinite(transaction.amount().doubleValue())) {
            return "amount exceeds the supported numeric range";
        }

        Double[] features = {
                transaction.v1(), transaction.v2(), transaction.v3(),
                transaction.v4(), transaction.v5(), transaction.v6(),
                transaction.v7(), transaction.v8(), transaction.v9(),
                transaction.v10(), transaction.v11(), transaction.v12(),
                transaction.v13(), transaction.v14(), transaction.v15(),
                transaction.v16(), transaction.v17(), transaction.v18(),
                transaction.v19(), transaction.v20(), transaction.v21(),
                transaction.v22(), transaction.v23(), transaction.v24(),
                transaction.v25(), transaction.v26(), transaction.v27(),
                transaction.v28()
        };
        for (int i = 0; i < features.length; i++) {
            if (features[i] == null || !Double.isFinite(features[i])) {
                return "v" + (i + 1) + " must be a finite number";
            }
        }
        return null;
    }

    private void recordImportError(
            String sourceSystem,
            String sourceTransactionId,
            String message
    ) {
        SourceImportError error = errorRepository
                .findBySourceSystemAndSourceTransactionId(
                        sourceSystem,
                        sourceTransactionId
                )
                .orElseGet(SourceImportError::new);
        error.setSourceSystem(sourceSystem);
        error.setSourceTransactionId(sourceTransactionId);
        error.setMessage(message);
        error.setOccurredAt(LocalDateTime.now());
        errorRepository.save(error);
    }

    private Txn toTxn(SourceTransaction sourceTransaction) {
        Txn transaction = new Txn();
        transaction.setSource(ORACLE_SOURCE);
        transaction.setSourceSystem(sourceTransaction.sourceSystem());
        transaction.setSourceTransactionId(
                sourceTransaction.stableSourceTransactionId()
        );
        transaction.setTimeSec(sourceTransaction.time());
        transaction.setAmount(
                sourceTransaction.amount().setScale(2, RoundingMode.UNNECESSARY)
        );
        transaction.setV1(sourceTransaction.v1());
        transaction.setV2(sourceTransaction.v2());
        transaction.setV3(sourceTransaction.v3());
        transaction.setV4(sourceTransaction.v4());
        transaction.setV5(sourceTransaction.v5());
        transaction.setV6(sourceTransaction.v6());
        transaction.setV7(sourceTransaction.v7());
        transaction.setV8(sourceTransaction.v8());
        transaction.setV9(sourceTransaction.v9());
        transaction.setV10(sourceTransaction.v10());
        transaction.setV11(sourceTransaction.v11());
        transaction.setV12(sourceTransaction.v12());
        transaction.setV13(sourceTransaction.v13());
        transaction.setV14(sourceTransaction.v14());
        transaction.setV15(sourceTransaction.v15());
        transaction.setV16(sourceTransaction.v16());
        transaction.setV17(sourceTransaction.v17());
        transaction.setV18(sourceTransaction.v18());
        transaction.setV19(sourceTransaction.v19());
        transaction.setV20(sourceTransaction.v20());
        transaction.setV21(sourceTransaction.v21());
        transaction.setV22(sourceTransaction.v22());
        transaction.setV23(sourceTransaction.v23());
        transaction.setV24(sourceTransaction.v24());
        transaction.setV25(sourceTransaction.v25());
        transaction.setV26(sourceTransaction.v26());
        transaction.setV27(sourceTransaction.v27());
        transaction.setV28(sourceTransaction.v28());
        transaction.setStatus(WAITING_STATUS);
        transaction.setCreatedAt(LocalDateTime.now());
        return transaction;
    }
}
