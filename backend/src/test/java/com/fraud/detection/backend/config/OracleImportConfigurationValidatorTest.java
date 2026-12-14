package com.fraud.detection.backend.config;

import com.fraud.detection.backend.source.oracle.OracleTransactionSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OracleImportConfigurationValidatorTest {

    @Test
    void disabledImportDoesNotRequireSourceMetadataOrAdapter() {
        OracleImportProperties properties = new OracleImportProperties();
        ObjectProvider<OracleTransactionSource> sourceProvider =
                mock(ObjectProvider.class);
        OracleImportConfigurationValidator validator =
                new OracleImportConfigurationValidator(
                        properties,
                        sourceProvider
                );

        assertDoesNotThrow(() ->
                validator.run(mock(ApplicationArguments.class))
        );
    }

    @Test
    void enabledImportRequiresSourceSystemAndAdapter() {
        OracleImportProperties properties = new OracleImportProperties();
        properties.setEnabled(true);
        properties.setSourceSystem("source-a");
        ObjectProvider<OracleTransactionSource> sourceProvider =
                mock(ObjectProvider.class);
        when(sourceProvider.getIfAvailable()).thenReturn(null);
        OracleImportConfigurationValidator validator =
                new OracleImportConfigurationValidator(
                        properties,
                        sourceProvider
                );

        assertThrows(
                IllegalStateException.class,
                () -> validator.run(mock(ApplicationArguments.class))
        );
    }

    @Test
    void enabledImportRequiresNonBlankSourceSystem() {
        OracleImportProperties properties = new OracleImportProperties();
        properties.setEnabled(true);
        ObjectProvider<OracleTransactionSource> sourceProvider =
                mock(ObjectProvider.class);
        OracleImportConfigurationValidator validator =
                new OracleImportConfigurationValidator(
                        properties,
                        sourceProvider
                );

        assertThrows(
                IllegalStateException.class,
                () -> validator.run(mock(ApplicationArguments.class))
        );
    }
}
