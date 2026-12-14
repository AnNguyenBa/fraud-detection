package com.fraud.detection.backend.service.csvimport;

import com.fraud.detection.backend.config.OracleSourceCsvImportProperties;
import com.fraud.detection.backend.exception.OracleSourceCsvImportException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

@Service
public class OracleSourceCsvImportService {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(OracleSourceCsvImportService.class);
    private static final int FEATURE_COUNT = 28;
    private static final long PROGRESS_INTERVAL = 10_000;
    private static final String INSERT_SQL = buildInsertSql();

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate batchTransaction;
    private final OracleSourceCsvImportProperties properties;
    private final CreditCardCsvParser parser;

    public OracleSourceCsvImportService(
            JdbcTemplate jdbcTemplate,
            PlatformTransactionManager transactionManager,
            OracleSourceCsvImportProperties properties,
            CreditCardCsvParser parser
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.batchTransaction = new TransactionTemplate(transactionManager);
        this.batchTransaction.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );
        this.properties = properties;
        this.parser = parser;
    }

    public synchronized OracleSourceCsvImportResult importCsv() {
        validateConfiguration();
        ensureTargetIsEmpty();

        Path csvPath = Path.of(properties.getFilePath());
        if (!Files.isRegularFile(csvPath) || !Files.isReadable(csvPath)) {
            throw new OracleSourceCsvImportException(
                    HttpStatus.NOT_FOUND,
                    "Configured CSV file does not exist or is not readable"
            );
        }

        long rowsRead = 0;
        long rowsImported = 0;
        long rowsWithErrors = 0;
        long nextSourceId = 0;
        List<CreditCardCsvRow> batch = new ArrayList<>(
                properties.getBatchSize()
        );

        try (BufferedReader reader = Files.newBufferedReader(
                csvPath,
                StandardCharsets.UTF_8
        )) {
            String headerLine = reader.readLine();
            if (headerLine == null) {
                throw new OracleSourceCsvImportException(
                        HttpStatus.BAD_REQUEST,
                        "CSV file is empty"
                );
            }

            CreditCardCsvParser.Header header;
            try {
                header = parser.parseHeader(headerLine);
            } catch (IllegalArgumentException exception) {
                throw new OracleSourceCsvImportException(
                        HttpStatus.BAD_REQUEST,
                        exception.getMessage(),
                        exception
                );
            }

            String line;
            while ((line = reader.readLine()) != null) {
                rowsRead++;
                nextSourceId++;
                try {
                    batch.add(parser.parseRow(line, nextSourceId, header));
                } catch (IllegalArgumentException exception) {
                    rowsWithErrors++;
                    LOGGER.warn(
                            "CSV import rejected row {}: {}",
                            rowsRead,
                            exception.getMessage()
                    );
                }

                if (batch.size() >= properties.getBatchSize()) {
                    rowsImported += persistBatch(
                            batch,
                            rowsRead,
                            rowsImported,
                            rowsWithErrors
                    );
                    batch.clear();
                }
                logProgress(rowsRead, rowsImported, rowsWithErrors);
            }

            if (!batch.isEmpty()) {
                rowsImported += persistBatch(
                        batch,
                        rowsRead,
                        rowsImported,
                        rowsWithErrors
                );
            }
        } catch (OracleSourceCsvImportException exception) {
            throw exception;
        } catch (IOException exception) {
            OracleSourceCsvImportResult partialResult =
                    new OracleSourceCsvImportResult(
                            rowsRead,
                            rowsImported,
                            rowsWithErrors,
                            false,
                            "Import stopped because the CSV file could not be fully read"
                    );
            throw new OracleSourceCsvImportException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    partialResult.message(),
                    partialResult,
                    exception
            );
        }

        OracleSourceCsvImportResult result = new OracleSourceCsvImportResult(
                rowsRead,
                rowsImported,
                rowsWithErrors,
                true,
                "CSV import completed"
        );
        LOGGER.info(
                "CSV import completed: rowsRead={}, rowsImported={}, rowsWithErrors={}",
                rowsRead,
                rowsImported,
                rowsWithErrors
        );
        return result;
    }

    private long persistBatch(
            List<CreditCardCsvRow> batch,
            long rowsRead,
            long rowsImported,
            long rowsWithErrors
    ) {
        List<CreditCardCsvRow> currentBatch = List.copyOf(batch);
        try {
            batchTransaction.executeWithoutResult(status ->
                    jdbcTemplate.batchUpdate(
                            INSERT_SQL,
                            new BatchPreparedStatementSetter() {
                                @Override
                                public void setValues(
                                        PreparedStatement statement,
                                        int index
                                ) throws SQLException {
                                    bindRow(
                                            statement,
                                            currentBatch.get(index)
                                    );
                                }

                                @Override
                                public int getBatchSize() {
                                    return currentBatch.size();
                                }
                            }
                    )
            );
            return currentBatch.size();
        } catch (DataAccessException | TransactionException exception) {
            long failedRows = currentBatch.size();
            OracleSourceCsvImportResult partialResult =
                    new OracleSourceCsvImportResult(
                            rowsRead,
                            rowsImported,
                            rowsWithErrors + failedRows,
                            false,
                            "Import stopped because a database batch failed"
                    );
            throw new OracleSourceCsvImportException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    partialResult.message(),
                    partialResult,
                    exception
            );
        }
    }

    private void bindRow(
            PreparedStatement statement,
            CreditCardCsvRow row
    ) throws SQLException {
        statement.setLong(1, row.sourceTransactionId());
        statement.setBigDecimal(2, row.timeSec());
        for (int i = 0; i < FEATURE_COUNT; i++) {
            statement.setBigDecimal(i + 3, row.features().get(i));
        }
        statement.setBigDecimal(FEATURE_COUNT + 3, row.amount());
        statement.setInt(FEATURE_COUNT + 4, row.classLabel());
    }

    private void ensureTargetIsEmpty() {
        Long count;
        try {
            count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM FRAUD_DEV.ORACLE_SOURCE_TXN",
                    Long.class
            );
        } catch (DataAccessException exception) {
            throw new OracleSourceCsvImportException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Could not verify the Oracle source table before import",
                    exception
            );
        }
        if (count == null) {
            throw new IllegalStateException(
                    "Could not determine whether the Oracle source table is empty"
            );
        }
        if (count > 0) {
            throw new OracleSourceCsvImportException(
                    HttpStatus.CONFLICT,
                    "Oracle source table already contains data; CSV import was not started"
            );
        }
    }

    private void validateConfiguration() {
        if (properties.getFilePath() == null
                || properties.getFilePath().isBlank()) {
            throw new IllegalStateException(
                    "Oracle source CSV file path is not configured"
            );
        }
        if (properties.getBatchSize() < 1
                || properties.getBatchSize() > 10_000) {
            throw new IllegalStateException(
                    "Oracle source CSV batch size must be between 1 and 10000"
            );
        }
    }

    private void logProgress(
            long rowsRead,
            long rowsImported,
            long rowsWithErrors
    ) {
        if (rowsRead % PROGRESS_INTERVAL == 0) {
            LOGGER.info(
                    "CSV import progress: rowsRead={}, rowsImported={}, rowsWithErrors={}",
                    rowsRead,
                    rowsImported,
                    rowsWithErrors
            );
        }
    }

    private static String buildInsertSql() {
        StringBuilder sql = new StringBuilder(
                "INSERT INTO FRAUD_DEV.ORACLE_SOURCE_TXN "
                        + "(SOURCE_TXN_ID, TIME_SEC"
        );
        for (int i = 1; i <= FEATURE_COUNT; i++) {
            sql.append(", V").append(i);
        }
        sql.append(", AMOUNT, CLASS_LABEL) VALUES (");
        for (int i = 0; i < FEATURE_COUNT + 4; i++) {
            if (i > 0) {
                sql.append(", ");
            }
            sql.append('?');
        }
        return sql.append(')').toString();
    }
}
