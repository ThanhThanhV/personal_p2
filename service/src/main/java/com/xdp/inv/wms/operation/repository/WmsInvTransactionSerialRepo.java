package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.wms.operation.model.WmsInvTransactionSerial;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Repository
public interface WmsInvTransactionSerialRepo extends BaseRepo<WmsInvTransactionSerial, Long> {

    List<WmsInvTransactionSerial> findByCompanyIdAndTransactionIdAndState(Long companyId,
                                                                          Long transactionId,
                                                                          String state);

    List<WmsInvTransactionSerial> findByCompanyIdAndTransactionIdIn(Long companyId, List<Long> transactionIds);

    List<WmsInvTransactionSerial> findByCompanyIdAndHeaderIdAndState(Long companyId, Long headerId, String state);

    boolean existsByTransactionIdAndSerialId(Long transactionId, Long serialId);

    List<WmsInvTransactionSerial> findAllByTransactionId(Long transactionId);

    @Query("""
            SELECT DISTINCT wts.transactionId
            FROM WmsInvTransactionSerial wts
            WHERE wts.companyId = :companyId
              AND wts.headerId = :headerId
            """)
    List<Long> findByCompanyIdAndHeaderId(@Param("companyId")Long companyId,
                                          @Param("headerId")Long headerId);

    @Modifying
    @Transactional
    @Query("""
        DELETE FROM WmsInvTransactionSerial wts
        WHERE wts.companyId = :companyId
          AND wts.transactionId IN :transactionIds
        """)
    void deleteByCompanyIdAndTransactionIdIn(@Param("companyId") Long companyId,
                                             @Param("transactionIds") List<Long> transactionIds);

    @Modifying
    @Transactional
    @Query("""
        DELETE FROM WmsInvTransactionSerial wts
        WHERE wts.companyId = :companyId
          AND wts.headerId = :headerId
          AND wts.state = :state
        """)
    void deleteByCompanyIdAndHeaderIdAndState(@Param("companyId") Long companyId,
                                              @Param("headerId") Long headerId,
                                              @Param("state") String state);

    @Query(value = """
        SELECT wts
        FROM WmsInvTransactionSerial wts
        WHERE wts.transactionId = :transactionId
        ORDER BY wts.id DESC
        LIMIT :limit
        """)
    List<WmsInvTransactionSerial> findTopByTransactionIdOrderByIdDesc(@Param("transactionId") Long transactionId,
                                                                      @Param("limit") int limit);

    @Query("""
    SELECT wts.itemId AS itemId,
           COUNT(wts.id) AS count
    FROM WmsInvTransactionSerial wts
    WHERE wts.companyId = :companyId
      AND wts.headerId = :headerId
      AND wts.state = 'DRAFT'
    GROUP BY wts.itemId
""")
    List<Object[]> countDraftSerialByHeaderIdAndCompanyId(
            @Param("companyId") Long companyId,
            @Param("headerId") Long headerId
    );

}