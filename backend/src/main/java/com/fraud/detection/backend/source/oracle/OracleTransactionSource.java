package com.fraud.detection.backend.source.oracle;

/**
 * Reads a stable, ordered Oracle source page.
 *
 * Implementations must use keyset or source-native cursor pagination and must
 * not assume a source table or column mapping until that metadata is supplied.
 */
public interface OracleTransactionSource {

    SourcePage fetchPage(String cursor, int limit);
}
