package com.fraud.detection.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "oracle-import")
public class OracleImportProperties {

    private boolean enabled;
    private long pollInterval = 30_000;
    private int batchSize = 100;
    private String sourceSystem = "";
    private int maxPagesPerPoll = 10;

    public void validateWhenEnabled() {
        if (!enabled) {
            return;
        }
        if (sourceSystem == null || sourceSystem.isBlank()) {
            throw new IllegalStateException(
                    "Oracle import is enabled but source-system is not configured"
            );
        }
        if (sourceSystem.length() > 100) {
            throw new IllegalStateException(
                    "Oracle import source-system must not exceed 100 characters"
            );
        }
        if (pollInterval <= 0) {
            throw new IllegalStateException(
                    "Oracle import poll-interval must be greater than zero"
            );
        }
        if (batchSize < 1 || batchSize > 1000) {
            throw new IllegalStateException(
                    "Oracle import batch-size must be between 1 and 1000"
            );
        }
        if (maxPagesPerPoll < 1) {
            throw new IllegalStateException(
                    "Oracle import max-pages-per-poll must be greater than zero"
            );
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public long getPollInterval() {
        return pollInterval;
    }

    public void setPollInterval(long pollInterval) {
        this.pollInterval = pollInterval;
    }

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public String getSourceSystem() {
        return sourceSystem;
    }

    public void setSourceSystem(String sourceSystem) {
        this.sourceSystem = sourceSystem;
    }

    public int getMaxPagesPerPoll() {
        return maxPagesPerPoll;
    }

    public void setMaxPagesPerPoll(int maxPagesPerPoll) {
        this.maxPagesPerPoll = maxPagesPerPoll;
    }
}
