package com.fraud.detection.backend.source.oracle;

import com.fraud.detection.backend.config.OracleImportProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Component
public class JdbcOracleTransactionSource implements OracleTransactionSource {

    private static final int FEATURE_COUNT = 28;
    private static final String SELECT_COLUMNS = buildSelectColumns();
    private static final String SELECT_PAGE_SQL =
            "SELECT " + SELECT_COLUMNS
                    + " FROM FRAUD_DEV.ORACLE_SOURCE_TXN"
                    + " WHERE SOURCE_TXN_ID > ?"
                    + " ORDER BY SOURCE_TXN_ID"
                    + " FETCH FIRST ? ROWS ONLY";

    private final JdbcTemplate jdbcTemplate;
    private final OracleImportProperties properties;

    public JdbcOracleTransactionSource(
            JdbcTemplate jdbcTemplate,
            OracleImportProperties properties
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.properties = properties;
    }

    @Override
    public SourcePage fetchPage(String cursor, int limit) {
        if (limit < 1 || limit > 1000) {
            throw new IllegalArgumentException(
                    "Oracle source page size must be between 1 and 1000"
            );
        }
        if (properties.getSourceSystem() == null
                || properties.getSourceSystem().isBlank()) {
            throw new IllegalStateException(
                    "Oracle import source-system is not configured"
            );
        }

        BigDecimal cursorValue = parseCursor(cursor);
        int queryLimit = limit + 1;
        List<SourceTransaction> fetched = jdbcTemplate.query(
                SELECT_PAGE_SQL,
                pageStatement(cursorValue, queryLimit),
                sourceTransactionRowMapper()
        );

        Set<String> pageIds = new HashSet<>();
        for (SourceTransaction transaction : fetched) {
            if (!pageIds.add(transaction.stableSourceTransactionId())) {
                throw new IllegalStateException(
                        "Oracle source returned a duplicate SOURCE_TXN_ID"
                );
            }
        }

        boolean hasMore = fetched.size() > limit;
        List<SourceTransaction> transactions = new ArrayList<>(
                fetched.subList(0, Math.min(fetched.size(), limit))
        );
        String nextCursor = transactions.isEmpty()
                ? cursor
                : transactions.get(transactions.size() - 1)
                        .stableSourceTransactionId();
        return new SourcePage(transactions, nextCursor, hasMore);
    }

    private PreparedStatementSetter pageStatement(
            BigDecimal cursor,
            int queryLimit
    ) {
        return statement -> {
            statement.setBigDecimal(1, cursor);
            statement.setInt(2, queryLimit);
        };
    }

    private RowMapper<SourceTransaction> sourceTransactionRowMapper() {
        return (ResultSet resultSet, int rowNumber) -> {
            BigDecimal sourceId = readDecimal(resultSet, "SOURCE_TXN_ID");
            if (sourceId == null) {
                throw new SQLException(
                        "Oracle source row has a null SOURCE_TXN_ID"
                );
            }

            String stableId;
            try {
                stableId = sourceId.toBigIntegerExact().toString();
            } catch (ArithmeticException exception) {
                throw new SQLException(
                        "Oracle source row has a non-integer SOURCE_TXN_ID",
                        exception
                );
            }

            return new SourceTransaction(
                    properties.getSourceSystem(),
                    stableId,
                    readDecimal(resultSet, "TIME_SEC"),
                    readDecimal(resultSet, "AMOUNT"),
                    readFeature(resultSet, "V1"),
                    readFeature(resultSet, "V2"),
                    readFeature(resultSet, "V3"),
                    readFeature(resultSet, "V4"),
                    readFeature(resultSet, "V5"),
                    readFeature(resultSet, "V6"),
                    readFeature(resultSet, "V7"),
                    readFeature(resultSet, "V8"),
                    readFeature(resultSet, "V9"),
                    readFeature(resultSet, "V10"),
                    readFeature(resultSet, "V11"),
                    readFeature(resultSet, "V12"),
                    readFeature(resultSet, "V13"),
                    readFeature(resultSet, "V14"),
                    readFeature(resultSet, "V15"),
                    readFeature(resultSet, "V16"),
                    readFeature(resultSet, "V17"),
                    readFeature(resultSet, "V18"),
                    readFeature(resultSet, "V19"),
                    readFeature(resultSet, "V20"),
                    readFeature(resultSet, "V21"),
                    readFeature(resultSet, "V22"),
                    readFeature(resultSet, "V23"),
                    readFeature(resultSet, "V24"),
                    readFeature(resultSet, "V25"),
                    readFeature(resultSet, "V26"),
                    readFeature(resultSet, "V27"),
                    readFeature(resultSet, "V28")
            );
        };
    }

    private BigDecimal readDecimal(
            ResultSet resultSet,
            String column
    ) throws SQLException {
        Object value = resultSet.getObject(column);
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof BigInteger integer) {
            return new BigDecimal(integer);
        }
        if (value instanceof Number number) {
            double numericValue = number.doubleValue();
            if (!Double.isFinite(numericValue)) {
                return null;
            }
            return BigDecimal.valueOf(numericValue);
        }
        try {
            return new BigDecimal(value.toString());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private Double readFeature(
            ResultSet resultSet,
            String column
    ) throws SQLException {
        Object value = resultSet.getObject(column);
        if (value == null) {
            return null;
        }
        if (!(value instanceof Number number)) {
            try {
                double parsed = Double.parseDouble(value.toString());
                return Double.isFinite(parsed) ? parsed : null;
            } catch (NumberFormatException exception) {
                return null;
            }
        }
        double numericValue = number.doubleValue();
        return Double.isFinite(numericValue) ? numericValue : null;
    }

    private BigDecimal parseCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return BigDecimal.ZERO;
        }
        try {
            BigDecimal value = new BigDecimal(cursor);
            value.toBigIntegerExact();
            if (value.signum() < 0) {
                throw new IllegalArgumentException(
                        "Oracle import cursor cannot be negative"
                );
            }
            return value;
        } catch (NumberFormatException | ArithmeticException exception) {
            throw new IllegalArgumentException(
                    "Oracle import cursor must be an integer SOURCE_TXN_ID",
                    exception
            );
        }
    }

    private static String buildSelectColumns() {
        StringBuilder columns = new StringBuilder(
                "SOURCE_TXN_ID, TIME_SEC, AMOUNT"
        );
        for (int feature = 1; feature <= FEATURE_COUNT; feature++) {
            columns.append(", V").append(feature);
        }
        return columns.toString();
    }
}
