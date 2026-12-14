package com.fraud.detection.backend.service.csvimport;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CreditCardCsvParserTest {

    private final CreditCardCsvParser parser = new CreditCardCsvParser();

    @Test
    void parsesDatasetHeaderAndMapsColumns() {
        CreditCardCsvParser.Header header = parser.parseHeader(headerLine());

        CreditCardCsvRow row = parser.parseRow(
                dataLine(),
                1L,
                header
        );

        assertEquals(1L, row.sourceTransactionId());
        assertEquals(new BigDecimal("1000"), row.timeSec());
        assertEquals(new BigDecimal("250000.50"), row.amount());
        assertEquals(1, row.classLabel());
        assertEquals(28, row.features().size());
        assertEquals(new BigDecimal("0.14"), row.features().get(0));
        assertEquals(new BigDecimal("0.41"), row.features().get(27));
    }

    @Test
    void mapsColumnsByHeaderNameWhenOrderDiffers() {
        CreditCardCsvParser.Header header = parser.parseHeader(
                "\"Class\",\"Amount\",\"Time\","
                        + "\"V1\",\"V2\",\"V3\",\"V4\",\"V5\",\"V6\","
                        + "\"V7\",\"V8\",\"V9\",\"V10\",\"V11\",\"V12\","
                        + "\"V13\",\"V14\",\"V15\",\"V16\",\"V17\",\"V18\","
                        + "\"V19\",\"V20\",\"V21\",\"V22\",\"V23\",\"V24\","
                        + "\"V25\",\"V26\",\"V27\",\"V28\""
        );
        CreditCardCsvRow row = parser.parseRow(
                "\"1\",\"250000.50\",\"1000\","
                        + "0.14,0.15,0.16,0.17,0.18,0.19,0.20,0.21,0.22,0.23,"
                        + "0.24,0.25,0.26,0.27,0.28,0.29,0.30,0.31,0.32,0.33,"
                        + "0.34,0.35,0.36,0.37,0.38,0.39,0.40,0.41",
                9L,
                header
        );

        assertEquals(new BigDecimal("1000"), row.timeSec());
        assertEquals(new BigDecimal("250000.50"), row.amount());
        assertEquals(1, row.classLabel());
        assertEquals(new BigDecimal("0.14"), row.features().get(0));
    }

    @Test
    void rejectsHeaderWithWrongColumnCount() {
        assertThrows(
                IllegalArgumentException.class,
                () -> parser.parseHeader("\"Time\",\"Amount\",\"Class\"")
        );
    }

    @Test
    void rejectsHeaderWithMissingFeature() {
        assertThrows(
                IllegalArgumentException.class,
                () -> parser.parseHeader(headerLine().replace(",\"V28\"", ""))
        );
    }

    @Test
    void rejectsRowsWithWrongColumnCountOrInvalidLabels() {
        CreditCardCsvParser.Header header = parser.parseHeader(headerLine());

        assertThrows(
                IllegalArgumentException.class,
                () -> parser.parseRow("1,2,3", 1L, header)
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> parser.parseRow(dataLine().replace(",\"1\"", ",\"2\""), 1L, header)
        );
    }

    @Test
    void acceptsQuotedFieldsAndEscapedQuotes() {
        assertEquals(
                "A \"quoted\" value",
                parser.parseRecord("\"A \"\"quoted\"\" value\"").get(0)
        );
    }

    private String headerLine() {
        StringBuilder line = new StringBuilder("\"Time\"");
        for (int i = 1; i <= 28; i++) {
            line.append(",\"V").append(i).append('"');
        }
        return line.append(",\"Amount\",\"Class\"").toString();
    }

    private String dataLine() {
        StringBuilder line = new StringBuilder("1000");
        for (int i = 1; i <= 28; i++) {
            line.append(",0.").append(i + 13);
        }
        return line.append(",250000.50,\"1\"").toString();
    }
}
