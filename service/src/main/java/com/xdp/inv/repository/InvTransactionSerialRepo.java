package com.xdp.inv.repository;

import com.xdp.inv.dto.response.InvTransactionSerialResponse;
import com.xdp.inv.dto.response.SerialByHeaderResponse;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

@Repository
public interface InvTransactionSerialRepo extends BaseRepo<InvTransactionSerial, Long> {

    List<InvTransactionSerial> findByCompanyIdAndTransactionIdAndState(Long companyId,
                                                                          Long transactionId,
                                                                          String state);

    List<InvTransactionSerial> findByCompanyIdAndTransactionIdInAndState(
            Long companyId, Set<Long> transactionIds, String state);

    List<InvTransactionSerial> findByCompanyIdAndTransactionIdIn(Long companyId, Set<Long> transactionIds);

    List<InvTransactionSerial> findByCompanyIdAndHeaderIdAndState(Long companyId, Long headerId, String state);

    List<InvTransactionSerial> findByCompanyIdAndHeaderIdInAndState(
            Long companyId, Set<Long> headerIds, String state);

    @Query("""
        SELECT NEW com.xdp.inv.dto.response.InvTransactionSerialResponse(
            serial.id,
            serial.serialCode,
            ih.code,
            ih.transaction,
            ih.transDate,
            i.id,
            i.code,
            lot.id,
            lot.code,
            site.id,
            site.code,
            w.id,
            w.code,
            transaction.locationId,
            transaction.toSiteId,
            toSite.code,
            transaction.toWarehouseId,
            toW.code,
            transaction.toLocationId,
            transaction.toLotId,
            toLot.code
            , transaction.headerId
            , ih.transType
            , ih.refCode
            , ih.refType
            , transaction.state
            , ih.status
        )
        FROM Serial serial
        JOIN InvTransactionSerial transaction ON transaction.serialId = serial.id
        JOIN InvHeader ih ON transaction.headerId = ih.id
        LEFT JOIN Item i ON i.id = serial.itemId
        LEFT JOIN Warehouse w ON w.id = transaction.warehouseId
        LEFT JOIN Site site ON site.id = transaction.siteId
        LEFT JOIN LotMaster lot ON lot.id = transaction.lotId
        LEFT JOIN Warehouse toW ON toW.id = transaction.toWarehouseId
        LEFT JOIN Site toSite ON toSite.id = transaction.toSiteId
        LEFT JOIN LotMaster toLot ON toLot.id = transaction.toLotId
        WHERE serial.companyId = :companyId
          AND serial.id = :serialId
        ORDER BY transaction.createDate DESC
        """)
    List<InvTransactionSerialResponse> getTransactionBySerialId(@Param("companyId") Long companyId, @Param("serialId") Long serialId);

    @Query("""
            SELECT DISTINCT wts.transactionId
            FROM InvTransactionSerial wts
            WHERE wts.companyId = :companyId
              AND wts.headerId = :headerId
            """)
    List<Long> findByCompanyIdAndHeaderId(@Param("companyId")Long companyId, @Param("headerId")Long headerId);

    @Modifying
    @Transactional
    @Query("""
        DELETE FROM InvTransactionSerial wts
        WHERE wts.companyId = :companyId
          AND wts.transactionId IN :transactionIds
        """)
    void deleteByCompanyIdAndTransactionIdIn(@Param("companyId") Long companyId,
                                             @Param("transactionIds") Set<Long> transactionIds);

    @Modifying
    @Transactional
    @Query("""
        DELETE FROM InvTransactionSerial wts
        WHERE wts.companyId = :companyId
          AND wts.headerId = :headerId
          AND wts.state = :state
        """)
    void deleteByCompanyIdAndHeaderIdAndState(@Param("companyId") Long companyId,
                                              @Param("headerId") Long headerId,
                                              @Param("state") String state);

    @Modifying
    @Transactional
    @Query("""
        DELETE FROM InvTransactionSerial serial
        WHERE serial.companyId = :companyId
          AND serial.id IN :ids
        """)
    void deleteByCompanyIdAndIdIn(
            @Param("companyId") Long companyId,
            @Param("ids") Set<Long> ids);

}
