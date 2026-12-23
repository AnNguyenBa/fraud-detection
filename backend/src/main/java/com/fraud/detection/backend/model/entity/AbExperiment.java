package com.fraud.detection.backend.model.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "AB_EXPERIMENT")
@Getter
@Setter
@NoArgsConstructor
public class AbExperiment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "ID")
    private Long id;

    @Column(name = "NAME", length = 100, nullable = false)
    private String name;

    @Column(name = "CONTROL_VERSION", length = 50, nullable = false)
    private String controlVersion;

    @Column(name = "CANDIDATE_VERSION", length = 50, nullable = false)
    private String candidateVersion;

    @Column(name = "TRAFFIC_PERCENT", nullable = false)
    private Integer trafficPercent = 0;

    @Column(name = "MIN_SAMPLES_REQUIRED", nullable = false)
    private Integer minSamplesRequired = 30;

    @Column(name = "ACTIVE", nullable = false)
    private Integer active = 1;

    @Column(name = "UPDATED_BY", length = 50)
    private String updatedBy;

    @Column(name = "UPDATED_AT", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void onSave() {
        if (updatedAt == null) {
            updatedAt = LocalDateTime.now();
        }
    }
}
