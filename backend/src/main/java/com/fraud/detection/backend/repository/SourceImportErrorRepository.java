package com.fraud.detection.backend.repository;

import com.fraud.detection.backend.model.entity.SourceImportError;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SourceImportErrorRepository
        extends JpaRepository<SourceImportError, Long> {

    Optional<SourceImportError> findBySourceSystemAndSourceTransactionId(
            String sourceSystem,
            String sourceTransactionId
    );

    long deleteBySourceSystemAndSourceTransactionId(
            String sourceSystem,
            String sourceTransactionId
    );
}
