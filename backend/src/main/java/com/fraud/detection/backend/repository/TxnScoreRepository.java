package com.fraud.detection.backend.repository;

import com.fraud.detection.backend.model.entity.TxnScore;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TxnScoreRepository
        extends JpaRepository<TxnScore, Long> {

    Optional<TxnScore> findByTxnIdAndModelVersionId(
            Long txnId,
            Long modelVersionId
    );

    List<TxnScore> findByTxnIdInAndModelVersionId(
            Collection<Long> txnIds,
            Long modelVersionId
    );

    List<TxnScore> findByModelVersionId(Long modelVersionId);

    List<TxnScore> findByRiskLevel(String riskLevel);

    List<TxnScore> findByTxnIdOrderByScoredAtDescIdDesc(Long txnId);

    Optional<TxnScore> findTopByTxnIdOrderByScoredAtDescIdDesc(Long txnId);

    List<TxnScore> findByTxnIdInOrderByScoredAtDescIdDesc(Collection<Long> txnIds);

    @Query("""
            select coalesce(sum(case when s.riskLevel = 'THAP' then 1 else 0 end), 0),
                   coalesce(sum(case when s.riskLevel = 'TRUNG_BINH' then 1 else 0 end), 0),
                   coalesce(sum(case when s.riskLevel = 'CAO' then 1 else 0 end), 0),
                   coalesce(sum(case when (s.isFraud = 1 or s.riskLevel = 'CAO') then 1 else 0 end), 0),
                   coalesce(sum(case when ((s.isFraud is null or s.isFraud = 0) and s.riskLevel <> 'CAO') then 1 else 0 end), 0),
                   coalesce(sum(case when (s.isFraud = 1 or s.riskLevel in ('CAO', 'TRUNG_BINH')) then s.txn.amount else 0 end), 0)
            from TxnScore s
            where s.id = (select max(s2.id) from TxnScore s2 where s2.txn.id = s.txn.id)
            """)
    List<Object[]> aggregateLatestScoreMetrics();

    @Query("""
            select s.riskLevel, count(s)
            from TxnScore s
            where s.id = (select max(s2.id) from TxnScore s2 where s2.txn.id = s.txn.id)
            group by s.riskLevel
            """)
    List<Object[]> countLatestGroupedByRiskLevel();

    @Query("""
            select count(s)
            from TxnScore s
            where s.id = (select max(s2.id) from TxnScore s2 where s2.txn.id = s.txn.id)
              and (s.isFraud = 1 or s.riskLevel = 'CAO')
            """)
    long countLatestFraudTransactions();

    @Query("""
            select count(s)
            from TxnScore s
            where s.id = (select max(s2.id) from TxnScore s2 where s2.txn.id = s.txn.id)
              and (s.isFraud is null or s.isFraud = 0)
              and s.riskLevel <> 'CAO'
            """)
    long countLatestNormalTransactions();

    @Query("""
            select coalesce(sum(s.txn.amount), 0)
            from TxnScore s
            where s.id = (select max(s2.id) from TxnScore s2 where s2.txn.id = s.txn.id)
              and (s.isFraud = 1 or s.riskLevel in ('CAO', 'TRUNG_BINH'))
            """)
    BigDecimal sumLatestRiskTransactionAmount();

    @Query("""
            select s.modelVersion.version,
                   count(s),
                   coalesce(sum(case when s.isFraud = 1 then 1 else 0 end), 0),
                   coalesce(sum(case when s.riskLevel = 'CAO' then 1 else 0 end), 0),
                   avg(s.fraudProbability),
                   avg(s.anomalyScore),
                   avg(s.latencyMs)
            from TxnScore s
            group by s.modelVersion.version
            order by s.modelVersion.version
            """)
    List<Object[]> aggregateStatsByModelVersion();

    @Query("""
            select s.modelVersion.version,
                   count(s),
                   coalesce(sum(case when s.txn.classLabel = 1 and s.isFraud = 1 then 1 else 0 end), 0),
                   coalesce(sum(case when s.txn.classLabel = 0 and s.isFraud = 1 then 1 else 0 end), 0),
                   coalesce(sum(case when s.txn.classLabel = 1 and (s.isFraud is null or s.isFraud = 0) then 1 else 0 end), 0),
                   coalesce(sum(case when s.txn.classLabel = 0 and (s.isFraud is null or s.isFraud = 0) then 1 else 0 end), 0)
            from TxnScore s
            where s.txn.classLabel is not null
            group by s.modelVersion.version
            """)
    List<Object[]> aggregateLabeledConfusionByModelVersion();
}
