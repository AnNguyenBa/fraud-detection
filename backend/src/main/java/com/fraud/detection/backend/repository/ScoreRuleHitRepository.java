package com.fraud.detection.backend.repository;

import com.fraud.detection.backend.model.entity.ScoreRuleHit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ScoreRuleHitRepository
        extends JpaRepository<ScoreRuleHit, Long> {

    List<ScoreRuleHit> findByScoreId(Long scoreId);

    List<ScoreRuleHit> findByScoreIdIn(Collection<Long> scoreIds);

    List<ScoreRuleHit> findByRuleCode(String ruleCode);

    void deleteByScoreId(Long scoreId);

    @Modifying
    @Query("delete from ScoreRuleHit h where h.score.id in :scoreIds")
    void deleteByScoreIdIn(@Param("scoreIds") Collection<Long> scoreIds);
}
