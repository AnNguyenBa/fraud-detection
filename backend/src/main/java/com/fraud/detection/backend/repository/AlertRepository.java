package com.fraud.detection.backend.repository;

import com.fraud.detection.backend.model.entity.Alert;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AlertRepository extends JpaRepository<Alert, Long>, JpaSpecificationExecutor<Alert> {

    Optional<Alert> findByScoreId(Long scoreId);

    List<Alert> findByScoreIdIn(Collection<Long> scoreIds);

    List<Alert> findByScoreTxnIdIn(Collection<Long> txnIds);

    List<Alert> findByScoreTxnIdInOrderByCreatedAtDescIdDesc(Collection<Long> txnIds);

    List<Alert> findByStatusOrderByCreatedAtDesc(String status);

    List<Alert> findAllByOrderByCreatedAtDesc();

    long countByStatus(String status);

    @EntityGraph(attributePaths = {"score", "score.txn", "score.modelVersion"})
    Page<Alert> findAll(Specification<Alert> spec, Pageable pageable);

    @EntityGraph(attributePaths = {"score", "score.txn", "score.modelVersion"})
    Optional<Alert> findWithDetailsById(Long id);

    @Query("select a.score.riskLevel, count(a) from Alert a group by a.score.riskLevel")
    List<Object[]> countGroupedByRiskLevel();

    @Query("select a.status, count(a) from Alert a group by a.status")
    List<Object[]> countGroupedByStatus();
}
