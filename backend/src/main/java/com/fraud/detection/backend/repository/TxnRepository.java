package com.fraud.detection.backend.repository;

import com.fraud.detection.backend.model.entity.Txn;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;

public interface TxnRepository extends JpaRepository<Txn, Long>, JpaSpecificationExecutor<Txn> {

    List<Txn> findByUploadId(Long uploadId);

    List<Txn> findByStatus(String status);

    long countByStatus(String status);

    long countByUploadId(Long uploadId);

    List<Txn> findBySourceSystemAndSourceTransactionIdIn(
            String sourceSystem,
            Collection<String> sourceTransactionIds
    );

    @Query("select t.status, count(t) from Txn t group by t.status")
    List<Object[]> countGroupedByStatus();

    @Query("select t.source, count(t) from Txn t group by t.source")
    List<Object[]> countGroupedBySource();

    @Query("""
            select floor(t.timeSec / 3600) as bucket,
                   count(t) as totalCount,
                   coalesce(sum(case when s.isFraud = 1 or s.riskLevel = 'CAO' then 1 else 0 end), 0) as fraudCount
            from Txn t
            left join TxnScore s on s.txn.id = t.id
                and s.id = (select max(s2.id) from TxnScore s2 where s2.txn.id = t.id)
            group by floor(t.timeSec / 3600)
            order by floor(t.timeSec / 3600)
            """)
    List<Object[]> aggregateByHourBucket();
}
