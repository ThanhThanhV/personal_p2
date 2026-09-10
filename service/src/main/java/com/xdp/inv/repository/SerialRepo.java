package com.xdp.inv.repository;

import com.xdp.inv.dto.response.SerialByHeaderResponse;
import com.xdp.inv.dto.response.SerialSummaryResponse;
import com.xdp.inv.model.Serial;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;


@Repository
public interface SerialRepo extends BaseRepo<Serial, Long> {

    Optional<Serial> findByCompanyIdAndId(Long companyId, Long id);

    @Query("""
        SELECT serial
        FROM Serial serial
        WHERE serial.companyId = :companyId
          AND UPPER(TRIM(serial.serialCode)) IN :serialCodes
        """)
    List<Serial> findByCompanyIdAndNormalizedSerialCodeIn(
            @Param("companyId") Long companyId,
            @Param("serialCodes") Set<String> serialCodes);

    @Query("""
        SELECT serial
        FROM Serial serial
        WHERE serial.companyId = :companyId
          AND serial.id IN :serialIds
        """)
    List<Serial> findAllByCompanyIdAndIdIn(
            @Param("companyId") Long companyId,
            @Param("serialIds") Set<Long> serialIds);

    @Query("""
        SELECT NEW com.xdp.inv.dto.response.SerialSummaryResponse(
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
            serial.state,
            CASE
                WHEN serial.state = 'CANCELLED' THEN 'CANCELLED'
                WHEN serial.state = 'DRAFT' AND serial.sourceTransactionId IS NULL THEN 'PRE_REGISTERED'
                WHEN serial.state = 'DRAFT' THEN 'PENDING_RECEIPT'
                WHEN inventory.id IS NOT NULL AND reservation.id IS NOT NULL THEN 'RESERVED'
                WHEN inventory.id IS NOT NULL THEN 'IN_STOCK'
                WHEN serial.state = 'ACTIVE' THEN 'OUT_OF_STOCK'
                ELSE 'INCONSISTENT'
            END,
            CASE WHEN inventory.id IS NOT NULL THEN true ELSE false END,
            CASE WHEN reservation.id IS NOT NULL THEN true ELSE false END,
            serial.sourceTransactionId
        )
        FROM Serial serial
        LEFT JOIN SerialInventory inventory ON inventory.serialId = serial.id
            AND inventory.companyId = serial.companyId
        LEFT JOIN SerialTransaction reservation ON reservation.serialId = serial.id
            AND reservation.companyId = serial.companyId AND reservation.state = 'DRAFT'
        LEFT JOIN Item i ON i.id = serial.itemId
            AND i.companyId = serial.companyId
        LEFT JOIN Warehouse w ON w.id = inventory.warehouseId
            AND w.companyId = serial.companyId
        LEFT JOIN Site site ON site.id = inventory.siteId
            AND site.companyId = serial.companyId
        LEFT JOIN LotMaster lot ON lot.id = inventory.lotId
            AND lot.companyId = serial.companyId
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
    Page<SerialSummaryResponse> search(@Param("companyId") Long companyId,
                                          @Param("keyword") String keyword,
                                          @Param("state") String state,
                                          Pageable pageable);

    @Query("""
        SELECT NEW com.xdp.inv.dto.response.SerialByHeaderResponse(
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
        FROM Serial serial
        JOIN SerialTransaction transaction ON transaction.serialId = serial.id
        LEFT JOIN Item i ON i.id = serial.itemId
            AND i.companyId = serial.companyId
        LEFT JOIN Warehouse w ON w.id = transaction.warehouseId
            AND w.companyId = serial.companyId
        LEFT JOIN Site site ON site.id = transaction.siteId
            AND site.companyId = serial.companyId
        LEFT JOIN LotMaster lot ON lot.id = transaction.lotId
            AND lot.companyId = serial.companyId
        LEFT JOIN Warehouse toW ON toW.id = transaction.toWarehouseId
            AND toW.companyId = serial.companyId
        LEFT JOIN Site toSite ON toSite.id = transaction.toSiteId
            AND toSite.companyId = serial.companyId
        LEFT JOIN LotMaster toLot ON toLot.id = transaction.toLotId
            AND toLot.companyId = serial.companyId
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
    Page<SerialByHeaderResponse> searchByHeader(@Param("companyId") Long companyId,
                                                   @Param("keyword") String keyword,
                                                   @Param("transactionIds") List<Long> transactionIds,
                                                   @Param("headerId") Long headerId,
                                                   Pageable pageable);

    List<Serial> findByCompanyIdAndSourceTransactionIdAndState(Long companyId, Long transactionId, String state);

    List<Serial> findByCompanyIdAndSourceTransactionIdInAndState(
            Long companyId, Set<Long> transactionIds, String state);

    long countByCompanyIdAndIdInAndState(Long companyId, Set<Long> ids, String state);

    @Modifying
    @Transactional
    @Query("""
        UPDATE Serial serial
        SET serial.state = :targetState
        WHERE serial.companyId = :companyId
          AND serial.id IN :serialIds
          AND serial.state = :sourceState
        """)
    int updateStateByCompanyIdAndIds(
            @Param("companyId") Long companyId,
            @Param("serialIds") Set<Long> serialIds,
            @Param("sourceState") String sourceState,
            @Param("targetState") String targetState
    );

    @Modifying
    @Transactional
    @Query("DELETE FROM Serial serial WHERE serial.companyId = :companyId AND serial.id IN :ids")
    void deleteByCompanyIdAndIdIn(
            @Param("companyId") Long companyId,
            @Param("ids") Set<Long> ids);

    @Modifying
    @Transactional
    @Query("""
        DELETE FROM Serial ws
        WHERE ws.companyId = :companyId
          AND ws.sourceTransactionId IN :transactionIds
        """)
    void deleteByCompanyIdAndTransactionIdIn(@Param("companyId") Long companyId,
                                             @Param("transactionIds") Set<Long> transactionIds);

    @Query("""
        SELECT wts.transactionId, COUNT(wts)
        FROM SerialTransaction wts
        WHERE wts.companyId = :companyId
          AND wts.transactionId IN :transactionIds
        GROUP BY wts.transactionId
        """)
    List<Object[]> countGroupByTransactionId(@Param("companyId") Long companyId,
                                             @Param("transactionIds") Set<Long> transactionIds);

    @Query("""
    SELECT s
    FROM SerialTransaction its
    JOIN Serial s ON s.id = its.serialId
    WHERE its.companyId = :companyId
      AND its.headerId = :headerId
""")
    List<Serial> findSerialsByHeaderId(
            @Param("companyId") Long companyId,
            @Param("headerId") Long headerId
    );

    @Query(value = """
            SELECT s.serial_code
            FROM scm_inv_service.serial s
            JOIN unnest(CAST(:serialCodes AS text[])) AS x(serial_code)
                ON UPPER(BTRIM(x.serial_code)) = UPPER(BTRIM(s.serial_code))
            WHERE s.company_id = :companyId
              AND NOT EXISTS (
                  SELECT 1
                  FROM scm_inv_service.serial_transaction its
                  WHERE its.company_id = s.company_id
                    AND its.header_id = :headerId
                    AND its.serial_id = s.id
                    AND its.state = :draftState
              )
            """, nativeQuery = true)
    Set<String> findExistingSerialCodes(
            @Param("companyId") Long companyId,
            @Param("headerId") Long headerId,
            @Param("serialCodes") String[] serialCodes,
            @Param("draftState") String draftState
    );

}
