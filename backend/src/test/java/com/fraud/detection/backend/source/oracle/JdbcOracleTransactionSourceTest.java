package com.fraud.detection.backend.source.oracle;

import com.fraud.detection.backend.config.OracleImportProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcOracleTransactionSourceTest {

    private JdbcTemplate jdbcTemplate;
    private OracleImportProperties properties;
    private JdbcOracleTransactionSource source;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        properties = new OracleImportProperties();
        properties.setSourceSystem("FRAUD_DEV.ORACLE_SOURCE_TXN");
        source = new JdbcOracleTransactionSource(jdbcTemplate, properties);
    }

    @Test
    void readsFirstPageWithoutSelectingClassLabel() throws Exception {
        when(jdbcTemplate.query(
                anyString(),
                any(PreparedStatementSetter.class),
                any(RowMapper.class)
        )).thenAnswer(invocation -> List.of(
                mapRow(invocation.getArgument(2), rowValues(1, false)),
                mapRow(invocation.getArgument(2), rowValues(2, false)),
                mapRow(invocation.getArgument(2), rowValues(3, false))
        ));

        SourcePage page = source.fetchPage(null, 2);

        assertEquals(List.of("1", "2"), page.transactions().stream()
                .map(SourceTransaction::stableSourceTransactionId)
                .toList());
        assertEquals("2", page.nextCursor());
        assertTrue(page.hasMore());

        String sql = captureQuerySql();
        assertTrue(sql.contains("WHERE SOURCE_TXN_ID > ?"));
        assertTrue(sql.contains("ORDER BY SOURCE_TXN_ID"));
        assertTrue(sql.contains("FETCH FIRST ? ROWS ONLY"));
        assertFalse(sql.contains("OFFSET"));
        assertFalse(sql.contains("CLASS_LABEL"));
    }

    @Test
    void usesLastIdAsKeysetCursorForNextPage() throws Exception {
        when(jdbcTemplate.query(
                anyString(),
                any(PreparedStatementSetter.class),
                any(RowMapper.class)
        )).thenAnswer(invocation -> List.of(
                mapRow(invocation.getArgument(2), rowValues(3, false))
        ));

        SourcePage page = source.fetchPage("2", 100);

        assertEquals("3", page.transactions().get(0)
                .stableSourceTransactionId());
        assertEquals("3", page.nextCursor());
        assertFalse(page.hasMore());

        PreparedStatementSetter setter = captureStatementSetter();
        PreparedStatement statement = mock(PreparedStatement.class);
        setter.setValues(statement);
        verify(statement).setBigDecimal(1, new BigDecimal("2"));
        verify(statement).setInt(2, 101);
    }

    @Test
    void preservesNullFeaturesForExistingValidationToRecord() throws Exception {
        when(jdbcTemplate.query(
                anyString(),
                any(PreparedStatementSetter.class),
                any(RowMapper.class)
        )).thenAnswer(invocation -> List.of(
                mapRow(invocation.getArgument(2), rowValues(1, true))
        ));

        SourcePage page = source.fetchPage(null, 100);
        SourceTransaction transaction = page.transactions().get(0);

        assertNull(transaction.v1());
        assertEquals(0.2, transaction.v2());
        assertEquals(
                0,
                transaction.time().compareTo(BigDecimal.valueOf(1000))
        );
        assertEquals(
                0,
                transaction.amount().compareTo(BigDecimal.valueOf(250))
        );
    }

    @Test
    void rejectsDuplicateIdsReturnedByTheSource() {
        SourceTransaction duplicate = transaction("7");
        when(jdbcTemplate.query(
                anyString(),
                any(PreparedStatementSetter.class),
                any(RowMapper.class)
        )).thenReturn(List.of(duplicate, duplicate));

        assertThrows(
                IllegalStateException.class,
                () -> source.fetchPage(null, 1)
        );
    }

    @Test
    void rejectsInvalidCursorAndPageSize() {
        assertThrows(
                IllegalArgumentException.class,
                () -> source.fetchPage("1.5", 10)
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> source.fetchPage(null, 0)
        );
    }

    @SuppressWarnings("unchecked")
    private SourceTransaction mapRow(
            Object mapper,
            Map<String, Object> values
    ) throws Exception {
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.getObject(anyString())).thenAnswer(invocation ->
                values.get(invocation.getArgument(0))
        );
        return ((RowMapper<SourceTransaction>) mapper).mapRow(resultSet, 0);
    }

    private Map<String, Object> rowValues(
            int id,
            boolean nullFirstFeature
    ) {
        Map<String, Object> values = new HashMap<>();
        values.put("SOURCE_TXN_ID", BigDecimal.valueOf(id));
        values.put("TIME_SEC", 1000.0d);
        values.put("AMOUNT", 250.0d);
        for (int feature = 1; feature <= 28; feature++) {
            values.put(
                    "V" + feature,
                    feature == 1 && nullFirstFeature
                            ? null
                            : feature / 10.0d
            );
        }
        return values;
    }

    private String captureQuerySql() {
        org.mockito.ArgumentCaptor<String> captor =
                org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).query(
                captor.capture(),
                any(PreparedStatementSetter.class),
                any(RowMapper.class)
        );
        return captor.getValue();
    }

    private PreparedStatementSetter captureStatementSetter() {
        org.mockito.ArgumentCaptor<PreparedStatementSetter> captor =
                org.mockito.ArgumentCaptor.forClass(
                        PreparedStatementSetter.class
                );
        verify(jdbcTemplate).query(
                anyString(),
                captor.capture(),
                any(RowMapper.class)
        );
        return captor.getValue();
    }

    private SourceTransaction transaction(String id) {
        List<Double> features = new ArrayList<>();
        for (int i = 0; i < 28; i++) {
            features.add(0.1d);
        }
        return new SourceTransaction(
                properties.getSourceSystem(),
                id,
                BigDecimal.valueOf(1000),
                BigDecimal.valueOf(250),
                features.get(0), features.get(1), features.get(2),
                features.get(3), features.get(4), features.get(5),
                features.get(6), features.get(7), features.get(8),
                features.get(9), features.get(10), features.get(11),
                features.get(12), features.get(13), features.get(14),
                features.get(15), features.get(16), features.get(17),
                features.get(18), features.get(19), features.get(20),
                features.get(21), features.get(22), features.get(23),
                features.get(24), features.get(25), features.get(26),
                features.get(27)
        );
    }
}
