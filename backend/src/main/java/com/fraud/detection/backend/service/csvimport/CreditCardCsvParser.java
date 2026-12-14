package com.fraud.detection.backend.service.csvimport;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class CreditCardCsvParser {

    private static final int FEATURE_COUNT = 28;
    private static final int COLUMN_COUNT = FEATURE_COUNT + 3;

    public Header parseHeader(String line) {
        List<String> columns = parseRecord(line);
        if (!columns.isEmpty() && columns.get(0).startsWith("\uFEFF")) {
            columns.set(0, columns.get(0).substring(1));
        }
        if (columns.size() != COLUMN_COUNT) {
            throw new IllegalArgumentException(
                    "CSV header must contain exactly 31 columns"
            );
        }

        Map<String, Integer> indexes = new HashMap<>();
        for (int i = 0; i < columns.size(); i++) {
            String name = columns.get(i).trim().toUpperCase(Locale.ROOT);
            if (indexes.putIfAbsent(name, i) != null) {
                throw new IllegalArgumentException(
                        "CSV header contains a duplicate column"
                );
            }
        }

        List<Integer> featureIndexes = new ArrayList<>(FEATURE_COUNT);
        Integer timeIndex = indexes.get("TIME");
        Integer amountIndex = indexes.get("AMOUNT");
        Integer classIndex = indexes.get("CLASS");
        if (timeIndex == null || amountIndex == null || classIndex == null) {
            throw new IllegalArgumentException(
                    "CSV header must include Time, Amount and Class"
            );
        }
        for (int feature = 1; feature <= FEATURE_COUNT; feature++) {
            Integer index = indexes.get("V" + feature);
            if (index == null) {
                throw new IllegalArgumentException(
                        "CSV header must include V1 through V28"
                );
            }
            featureIndexes.add(index);
        }

        return new Header(timeIndex, featureIndexes, amountIndex, classIndex);
    }

    public CreditCardCsvRow parseRow(
            String line,
            long sourceTransactionId,
            Header header
    ) {
        List<String> fields = parseRecord(line);
        if (fields.size() != COLUMN_COUNT) {
            throw new IllegalArgumentException(
                    "CSV data row must contain exactly 31 columns"
            );
        }

        BigDecimal time = parseDecimal(fields.get(header.timeIndex()), "Time");
        List<BigDecimal> features = new ArrayList<>(FEATURE_COUNT);
        for (int i = 0; i < FEATURE_COUNT; i++) {
            features.add(parseDecimal(
                    fields.get(header.featureIndexes().get(i)),
                    "V" + (i + 1)
            ));
        }
        BigDecimal amount = parseDecimal(
                fields.get(header.amountIndex()),
                "Amount"
        );
        int classLabel = parseClassLabel(fields.get(header.classIndex()));

        return new CreditCardCsvRow(
                sourceTransactionId,
                time,
                List.copyOf(features),
                amount,
                classLabel
        );
    }

    private BigDecimal parseDecimal(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    field + " must be a valid number"
            );
        }
    }

    private int parseClassLabel(String value) {
        BigDecimal label = parseDecimal(value, "Class");
        try {
            int classLabel = label.intValueExact();
            if (classLabel != 0 && classLabel != 1) {
                throw new IllegalArgumentException(
                        "Class must be 0 or 1"
                );
            }
            return classLabel;
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException(
                    "Class must be an integer"
            );
        }
    }

    List<String> parseRecord(String line) {
        if (line == null) {
            throw new IllegalArgumentException("CSV record is missing");
        }
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        boolean closedQuote = false;

        for (int i = 0; i < line.length(); i++) {
            char current = line.charAt(i);
            if (quoted) {
                if (current == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                        closedQuote = true;
                    }
                } else {
                    field.append(current);
                }
            } else if (current == ',') {
                fields.add(field.toString());
                field.setLength(0);
                closedQuote = false;
            } else if (current == '"' && field.isEmpty() && !closedQuote) {
                quoted = true;
            } else if (closedQuote) {
                throw new IllegalArgumentException(
                        "Unexpected characters after a quoted CSV field"
                );
            } else {
                field.append(current);
            }
        }
        if (quoted) {
            throw new IllegalArgumentException(
                    "CSV record contains an unterminated quoted field"
            );
        }
        fields.add(field.toString());
        return fields;
    }

    public record Header(
            int timeIndex,
            List<Integer> featureIndexes,
            int amountIndex,
            int classIndex
    ) {
        public Header {
            featureIndexes = List.copyOf(featureIndexes);
        }
    }
}
