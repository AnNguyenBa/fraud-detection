package com.fraud.detection.backend.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(
        name = "SOURCE_IMPORT_ERROR",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "UQ_SOURCE_IMPORT_ERROR",
                        columnNames = {"SOURCE_SYSTEM", "SOURCE_TRANSACTION_ID"}
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
public class SourceImportError {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "ID")
    private Long id;

    @Column(name = "SOURCE_SYSTEM", length = 100, nullable = false)
    private String sourceSystem;

    @Column(name = "SOURCE_TRANSACTION_ID", length = 256, nullable = false)
    private String sourceTransactionId;

    @Column(name = "MESSAGE", length = 1000, nullable = false)
    private String message;

    @Column(name = "OCCURRED_AT", nullable = false)
    private LocalDateTime occurredAt;
}
