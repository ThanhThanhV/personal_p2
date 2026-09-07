/*
package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.wms.operation.dto.WmsSerialByHeaderResponse;
import com.xdp.inv.wms.operation.dto.WmsSerialSummaryResponse;
import com.xdp.inv.wms.operation.model.WmsSerial;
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
public interface WmsSerialRepo extends BaseRepo<WmsSerial, Long> {

    @Query("""
        SELECT NEW com.xdp.inv.wms.operation.dto.WmsSerialSummaryResponse(
            serial.id,
            serial.serialCode,
            serial.supplierSerialCode,
            i.id,
            i.code,
            lot.id,
            lot.code,
            site.id,
            site.code,
            w.id,
            w.code,
            serial.state
        )
        FROM WmsSerial serial
        LEFT JOIN WmsSerialInventory inventory ON inventory.serialId = serial.id
        LEFT JOIN Item i ON i.id = serial.itemId
        LEFT JOIN Warehouse w ON w.id = inventory.warehouseId
        LEFT JOIN Site site ON site.id = inventory.siteId
        LEFT JOIN LotMaster lot ON lot.id = inventory.lotId
        WHERE serial.companyId = :companyId
          AND (
                :keyword = '#'
                OR LOWER(serial.serialCode) LIKE LOWER(CONCAT('%', :keyword, '%'))
                OR LOWER(serial.supplierSerialCode) LIKE LOWER(CONCAT('%', :keyword, '%'))
                OR LOWER(i.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                OR LOWER(lot.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                OR LOWER(site.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                OR LOWER(w.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
          )
          AND (
                :state = '#'
                OR LOWER(serial.state) LIKE LOWER(CONCAT('%', :state, '%'))
          )
        ORDER BY serial.createDate DESC
        """)
    Page<WmsSerialSummaryResponse> search(@Param("companyId") Long companyId,
                                          @Param("keyword") String keyword,
                                          @Param("state") String state,
                                          Pageable pageable);

    @Query("""
        SELECT NEW com.xdp.inv.wms.operation.dto.WmsSerialByHeaderResponse(
            serial.id,
            serial.serialCode,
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
        LEFT JOIN Item i ON i.id = serial.itemId
        LEFT JOIN Warehouse w ON w.id = transaction.warehouseId
        LEFT JOIN Site site ON site.id = transaction.siteId
        LEFT JOIN LotMaster lot ON lot.id = transaction.lotId
        LEFT JOIN Warehouse toW ON toW.id = transaction.toWarehouseId
        LEFT JOIN Site toSite ON toSite.id = transaction.toSiteId
        LEFT JOIN LotMaster toLot ON toLot.id = transaction.toLotId
        WHERE serial.companyId = :companyId
          AND (-1 IN :transactionIds OR transaction.transactionId IN :transactionIds)
          AND (-1 = :headerId OR transaction.headerId = :headerId)
          AND (
                :keyword = '#'
                OR LOWER(serial.serialCode) LIKE LOWER(CONCAT('%', :keyword, '%'))
                OR LOWER(i.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                OR LOWER(lot.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                OR LOWER(site.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                OR LOWER(w.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
          )
        ORDER BY serial.createDate DESC
        """)
    Page<WmsSerialByHeaderResponse> searchByHeader(@Param("companyId") Long companyId,
                                                   @Param("keyword") String keyword,
                                                   @Param("transactionIds") List<Long> transactionIds,
                                                   @Param("headerId") Long headerId,
                                                   Pageable pageable);

    List<WmsSerial> findByCompanyIdAndSourceTransactionIdAndState(Long companyId, Long transactionId, String state);

    @Modifying
    @Transactional
    @Query("""
        DELETE FROM WmsSerial ws
        WHERE ws.companyId = :companyId
          AND ws.sourceTransactionId IN :transactionIds
        """)
    void deleteByCompanyIdAndTransactionIdIn(@Param("companyId") Long companyId,
                                             @Param("transactionIds") List<Long> transactionIds);

    @Query("""
        SELECT wts.transactionId, COUNT(wts)
        FROM WmsInvTransactionSerial wts
        WHERE wts.companyId = :companyId
          AND wts.transactionId IN :transactionIds
        GROUP BY wts.transactionId
        """)
    List<Object[]> countGroupByTransactionId(@Param("companyId") Long companyId,
                                             @Param("transactionIds") List<Long> transactionIds);

    @Query("""
    SELECT s
    FROM WmsInvTransactionSerial its
    JOIN WmsSerial s ON s.id = its.serialId
    WHERE its.companyId = :companyId
      AND its.headerId = :headerId
""")
    List<WmsSerial> findSerialsByHeaderId(
            @Param("companyId") Long companyId,
            @Param("headerId") Long headerId
    );

    @Query(value = """
    SELECT s.serial_code
    FROM scm_inv_service.wms_serial s
    JOIN unnest(CAST(:serialCodes AS text[])) AS x(serial_code)
        ON x.serial_code = s.supplier_serial_code
    WHERE s.company_id = :companyId
      AND s.state = :state
    """, nativeQuery = true)
    Set<String> findExistingSerialCodesAndState(
            @Param("companyId") Long companyId,
            @Param("serialCodes") String[] serialCodes,
            @Param("state") String state
    );

}*/
