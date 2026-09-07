/*
package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.wms.operation.dto.WmsInvTransactionSerialResponse;
import com.xdp.inv.wms.operation.dto.WmsSerialByHeaderResponse;
import com.xdp.inv.wms.operation.model.WmsInvTransactionSerial;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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

    @Query("""
        SELECT NEW com.xdp.inv.wms.operation.dto.WmsInvTransactionSerialResponse(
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
        )
        FROM WmsSerial serial
        JOIN WmsInvTransactionSerial transaction ON transaction.serialId = serial.id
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
    List<WmsInvTransactionSerialResponse> getTransactionBySerialId(@Param("companyId") Long companyId, @Param("serialId") Long serialId);

    @Query("""
            SELECT DISTINCT wts.transactionId
            FROM WmsInvTransactionSerial wts
            WHERE wts.companyId = :companyId
              AND wts.headerId = :headerId
            """)
    List<Long> findByCompanyIdAndHeaderId(@Param("companyId")Long companyId, @Param("headerId")Long headerId);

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

}*/
