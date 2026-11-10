package com.xdp.inv.repository;

import com.xdp.inv.model.Serial;
import com.xdp.lib.repo.BaseRepo;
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

    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    @Query("""
        SELECT serial.id AS serialId,
               serial.serialCode AS serialCode,
               serial.supplierSerialCode AS supplierSerialCode,
               serial.sourceType AS sourceType,
               serial.state AS masterState,
               serial.sourceTransactionId AS sourceTransactionId,
               item.id AS itemId,
               item.code AS itemCode,
               item.name AS itemName,
               inventory.id AS inventoryId,
               inventory.lotId AS lotId,
               lot.code AS lotCode,
               inventory.siteId AS siteId,
               site.code AS siteCode,
               site.name AS siteName,
               inventory.warehouseId AS warehouseId,
               warehouse.code AS warehouseCode,
               warehouse.name AS warehouseName,
               inventory.locationId AS locationId,
               location.code AS locationCode,
               location.name AS locationName,
               inventory.state AS inventoryState,
               inventory.quantity AS quantity
        FROM Serial serial
        LEFT JOIN Item item ON item.id = serial.itemId
            AND item.companyId = serial.companyId
        LEFT JOIN SerialInventory inventory ON inventory.serialId = serial.id
            AND inventory.companyId = serial.companyId
        LEFT JOIN LotMaster lot ON lot.id = inventory.lotId
            AND lot.companyId = serial.companyId
        LEFT JOIN Site site ON site.id = inventory.siteId
            AND site.companyId = serial.companyId
        LEFT JOIN Warehouse warehouse ON warehouse.id = inventory.warehouseId
            AND warehouse.companyId = serial.companyId
        LEFT JOIN WarehouseLocation location ON location.id = inventory.locationId
            AND location.companyId = serial.companyId
        WHERE serial.companyId = :companyId
          AND serial.id = :serialId
        """)
    Optional<SerialDetailsView> findDetailsView(
            @Param("companyId") Long companyId,
            @Param("serialId") Long serialId);
     */
    @Query("""
        SELECT serial.id AS serialId,
               serial.serialCode AS serialCode,
               serial.supplierSerialCode AS supplierSerialCode,
               serial.sourceType AS sourceType,
               serial.state AS masterState,
               serial.sourceTransactionId AS sourceTransactionId,
               serial.itemId AS itemId,
               inventory.id AS inventoryId,
               inventory.lotId AS lotId,
               lot.code AS lotCode,
               inventory.siteId AS siteId,
               inventory.warehouseId AS warehouseId,
               inventory.locationId AS locationId,
               inventory.state AS inventoryState,
               inventory.quantity AS quantity
        FROM Serial serial
        LEFT JOIN SerialInventory inventory ON inventory.serialId = serial.id
            AND inventory.companyId = serial.companyId
        LEFT JOIN LotMaster lot ON lot.id = inventory.lotId
            AND lot.companyId = serial.companyId
        WHERE serial.companyId = :companyId
          AND serial.id = :serialId
        """)
    Optional<SerialDetailsView> findDetailsView(
            @Param("companyId") Long companyId,
            @Param("serialId") Long serialId);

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
          AND UPPER(TRIM(serial.supplierSerialCode)) IN :supplierSerialCodes
        """)
    List<Serial> findByCompanyIdAndNormalizedSupplierSerialCodeIn(
            @Param("companyId") Long companyId,
            @Param("supplierSerialCodes") Set<String> supplierSerialCodes);

    @Query("""
        SELECT serial
        FROM Serial serial
        WHERE serial.companyId = :companyId
          AND (UPPER(TRIM(serial.serialCode)) IN :codes
            OR UPPER(TRIM(serial.supplierSerialCode)) IN :codes)
        """)
    List<Serial> findByCompanyIdAndNormalizedAnySerialCodeIn(
            @Param("companyId") Long companyId,
            @Param("codes") Set<String> codes);

    @Query("""
        SELECT serial
        FROM Serial serial
        WHERE serial.companyId = :companyId
          AND serial.id IN :serialIds
        """)
    List<Serial> findAllByCompanyIdAndIdIn(
            @Param("companyId") Long companyId,
            @Param("serialIds") Set<Long> serialIds);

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
    @Query("""
        UPDATE Serial serial
        SET serial.state = :targetState
        WHERE serial.companyId = :companyId
          AND serial.id = :serialId
          AND serial.state = :sourceState
          AND serial.version = :version
        """)
    int updateStateBySnapshot(
            @Param("companyId") Long companyId,
            @Param("serialId") Long serialId,
            @Param("sourceState") String sourceState,
            @Param("targetState") String targetState,
            @Param("version") Long version);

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
