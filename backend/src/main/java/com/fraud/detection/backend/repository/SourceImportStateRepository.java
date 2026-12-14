package com.fraud.detection.backend.repository;

import com.fraud.detection.backend.model.entity.SourceImportState;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SourceImportStateRepository
        extends JpaRepository<SourceImportState, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select state
            from SourceImportState state
            where state.sourceSystem = :sourceSystem
            """)
    Optional<SourceImportState> findBySourceSystemForUpdate(
            @Param("sourceSystem") String sourceSystem
    );
}
