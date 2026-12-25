package com.fraud.detection.backend.repository;

import com.fraud.detection.backend.model.entity.AbExperiment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AbExperimentRepository extends JpaRepository<AbExperiment, Long> {

    Optional<AbExperiment> findTopByActiveOrderByUpdatedAtDescIdDesc(Integer active);

    Optional<AbExperiment> findTopByOrderByUpdatedAtDescIdDesc();
}
