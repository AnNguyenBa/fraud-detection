package com.fraud.detection.backend.config;

import com.fraud.detection.backend.source.oracle.OracleTransactionSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class OracleImportConfigurationValidator implements ApplicationRunner {

    private final OracleImportProperties properties;
    private final ObjectProvider<OracleTransactionSource> sourceProvider;

    public OracleImportConfigurationValidator(
            OracleImportProperties properties,
            ObjectProvider<OracleTransactionSource> sourceProvider
    ) {
        this.properties = properties;
        this.sourceProvider = sourceProvider;
    }

    @Override
    public void run(ApplicationArguments args) {
        properties.validateWhenEnabled();
        if (properties.isEnabled() && sourceProvider.getIfAvailable() == null) {
            throw new IllegalStateException(
                    "Oracle import is enabled but no OracleTransactionSource adapter is configured"
            );
        }
    }
}
