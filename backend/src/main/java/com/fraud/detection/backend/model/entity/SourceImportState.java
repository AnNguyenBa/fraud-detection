package com.fraud.detection.backend.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "SOURCE_IMPORT_STATE")
@Getter
@Setter
@NoArgsConstructor
public class SourceImportState {

    @Id
    @Column(name = "SOURCE_SYSTEM", length = 100, nullable = false)
    private String sourceSystem;

    @Lob
    @Column(name = "CURSOR_VALUE")
    private String cursorValue;

    @Column(name = "UPDATED_AT", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "LAST_SUCCESS_AT")
    private LocalDateTime lastSuccessAt;
}
