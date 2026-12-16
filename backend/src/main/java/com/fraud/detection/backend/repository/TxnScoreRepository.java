package com.fraud.detection.backend.repository;

import com.fraud.detection.backend.model.entity.TxnScore;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TxnScoreRepository
        extends JpaRepository<TxnScore, Long> {

    Optional<TxnScore> findByTxnIdAndModelVersionId(
            Long txnId,
            Long modelVersionId
    );

    List<TxnScore> findByModelVersionId(Long modelVersionId);

    List<TxnScore> findByRiskLevel(String riskLevel);

    List<TxnScore> findByTxnIdOrderByScoredAtDescIdDesc(Long txnId);

    Optional<TxnScore> findTopByTxnIdOrderByScoredAtDescIdDesc(Long txnId);

    List<TxnScore> findByTxnIdInOrderByScoredAtDescIdDesc(Collection<Long> txnIds);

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
}
