package com.xdp.inv.repository;

import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.dto.projection.GiDoHoldDetail;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseAllocationDTO;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface ItemWarehouseAllocationRepo extends BaseRepo<ItemWarehouseAllocation, Long> {

    @Query("""
            SELECT NEW com.xdp.inv.dto.projection.GiDoHoldDetail(
                a.itemWarehouseId, a.type, a.headerId, a.remainingQuantity, h.code, r.code)
            FROM ItemWarehouseAllocation a
            LEFT JOIN InvHeader h ON h.companyId = a.companyId AND h.id = a.headerId AND a.type = 'GI'
            LEFT JOIN WmsRequestHeader r ON r.companyId = a.companyId AND r.id = a.headerId
                AND a.type IN ('REQ_GI', 'REQ_TRANSFER')
            WHERE a.companyId = :cid AND a.itemWarehouseId IN :stockIds
              AND a.status = 1 AND a.state IN ('HOLD', 'CONFIRMED') AND a.remainingQuantity > 0
            ORDER BY a.itemWarehouseId, a.type, a.headerId, a.id
            """)
    Stream<GiDoHoldDetail> streamGiDoHoldDetails(@Param("cid") Long cid, @Param("stockIds") Set<Long> stockIds);

    List<ItemWarehouseAllocation> findAllByCompanyIdAndTypeAndHeaderIdAndStatus(
            Long companyId, String type, Long headerId, Integer status);

    Stream<ItemWarehouseAllocation> streamAllByCompanyIdAndTypeAndHeaderIdAndStatus(
            Long companyId,
            String type,
            Long headerId,
            Integer status
    );

    Stream<ItemWarehouseAllocation> findByCompanyIdAndHeaderIdAndState(Long cid, Long sourceHeaderId, String state);

    @Query("""
                SELECT r
                FROM ItemWarehouseAllocation r
                WHERE r.companyId = :cid
                  AND (-1 IN :headerIds OR r.headerId IN :headerIds)
                  AND (r.transactionId IN :transactionIds)
                  AND (r.type = :type)
                  AND ('#' IN :ignoreStates OR r.state NOT IN :ignoreStates)
                """)
    Stream<ItemWarehouseAllocation> findData(
            @Param("cid") Long cid,
            @Param("headerIds") Set<Long> headerIds,
            @Param("transactionIds") Set<Long> transactionIds,
            @Param("type") String type,
            @Param("ignoreStates") Set<String> ignoreStates
    );

    Stream<ItemWarehouseAllocation> findByCompanyIdAndIdIn(Long cid, Set<Long> ids);

    // Cùng quy tắc tổng hợp cho caller cũ và workflow đọc trực tiếp từ cursor.
    String ACTIVE_REMAINING_BY_LOT = """
            SELECT allocation.lotId, COALESCE(SUM(allocation.remainingQuantity), 0)
            FROM ItemWarehouseAllocation allocation
            WHERE allocation.companyId = :companyId
              AND allocation.lotId IN :lotIds
              AND allocation.type = :type
              AND allocation.status = 1
              AND allocation.state IN :states
            GROUP BY allocation.lotId
            """;

    @Query(ACTIVE_REMAINING_BY_LOT)
    List<Object[]> sumActiveRemainingByLot(
            @Param("companyId") Long companyId,
            @Param("lotIds") Set<Long> lotIds,
            @Param("type") String type,
            @Param("states") Set<String> states
    );

    /**
     * Caller phải có transaction và đóng stream; fetch theo lô 500 kết quả.
     */
    @Query(ACTIVE_REMAINING_BY_LOT)
    @QueryHints(
            @QueryHint(name = "org.hibernate.fetchSize", value = "500"))
    Stream<Object[]> streamSumActiveRemainingByLot(
            @Param("companyId") Long companyId,
            @Param("lotIds") Set<Long> lotIds,
            @Param("type") String type,
            @Param("states") Set<String> states
    );

    /** Giai đoạn 2: query cũ dùng danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseAllocationDTO(
                iwhr.id, iwhr.refId, iwhr.itemWarehouseId,
                iwhr.siteId, iwhr.warehouseId, iwhr.locationId, iwhr.itemId, site.code,
                warehouse.code, location.code, iwhr.locationType,
                item.code, iwhr.type, iwhr.headerId, iwhr.transactionId,
                iwhr.reservedQuantity, iwhr.executedQuantity, iwhr.remainingQuantity, iwhr.state,
                iwhr.companyId, iwhr.createDate, iwhr.createBy, iwhr.modifiedDate,
                iwhr.updateBy, iwhr.version, iwhr.status
            )
            FROM ItemWarehouseAllocation iwhr
            JOIN Site site ON site.id = iwhr.siteId
            JOIN Warehouse warehouse ON warehouse.id = iwhr.warehouseId
            LEFT JOIN WarehouseLocation location ON location.id = iwhr.locationId
            JOIN Item item ON item.id = iwhr.itemId
            WHERE iwhr.companyId = :cid
              AND (iwhr.transactionId IN :transactionIds)
              AND ('#' = :type OR iwhr.type = :type)
              AND ('#' IN :ignoreStates OR iwhr.state NOT IN :ignoreStates)
              AND (iwhr.status = 1)
            """)
    Stream<ItemWarehouseAllocationDTO> getItemWarehouseAllocationDTOsBy(
            @Param("cid") Long cid,
            @Param("transactionIds") Set<Long> transactionIds,
            @Param("type") String type,
            @Param("ignoreStates") Set<String> ignoreStates
    );
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseAllocationDTO(
                iwhr.id,
                iwhr.refId,
                iwhr.itemWarehouseId,
                iwhr.siteId,
                iwhr.warehouseId,
                iwhr.locationId,
                iwhr.itemId,
                iwhr.locationType,
                iwhr.type,
                iwhr.headerId,
                iwhr.transactionId,
                iwhr.reservedQuantity,
                iwhr.executedQuantity,
                iwhr.remainingQuantity,
                iwhr.state,
                iwhr.companyId,
                iwhr.createDate,
                iwhr.createBy,
                iwhr.modifiedDate,
                iwhr.updateBy,
                iwhr.version,
                iwhr.status
            )
            FROM ItemWarehouseAllocation iwhr
            WHERE iwhr.companyId = :cid
              AND (iwhr.transactionId IN :transactionIds)
              AND ('#' = :type OR iwhr.type = :type)
              AND ('#' IN :ignoreStates OR iwhr.state NOT IN :ignoreStates)
              AND (iwhr.status = 1)
            """)
    Stream<ItemWarehouseAllocationDTO> getItemWarehouseAllocationDTOsBy(
            @Param("cid") Long cid,
            @Param("transactionIds") Set<Long> transactionIds,
            @Param("type") String type,
            @Param("ignoreStates") Set<String> ignoreStates
    );

    /** Giai đoạn 2: query cũ dùng danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseAllocationDTO(
                iwhr.id, iwhr.refId, iwhr.itemWarehouseId,
                iwhr.siteId, iwhr.warehouseId, iwhr.locationId, iwhr.itemId, site.code,
                warehouse.code, location.code, iwhr.locationType,
                item.code, iwhr.type, iwhr.headerId, iwhr.transactionId,
                iwhr.reservedQuantity, iwhr.executedQuantity, iwhr.remainingQuantity, iwhr.state,
                iwhr.companyId, iwhr.createDate, iwhr.createBy, iwhr.modifiedDate,
                iwhr.updateBy, iwhr.version, iwhr.status
            )
            FROM ItemWarehouseAllocation iwhr
            JOIN Site site ON site.id = iwhr.siteId
            JOIN Warehouse warehouse ON warehouse.id = iwhr.warehouseId
            LEFT JOIN WarehouseLocation location ON location.id = iwhr.locationId
            JOIN Item item ON item.id = iwhr.itemId
            WHERE iwhr.companyId = :cid
              AND (iwhr.id IN :ids)
              AND ('#' = :type OR iwhr.type = :type)
              AND ('#' IN :ignoreStates OR iwhr.state NOT IN :ignoreStates)
              AND (iwhr.status = 1)
            """)
    Stream<ItemWarehouseAllocationDTO> getItemWarehouseAllocationDTOsByIDs(
            @Param("cid") Long cid,
            @Param("ids") Set<Long> ids,
            @Param("type") String type,
            @Param("ignoreStates") Set<String> ignoreStates
    );
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseAllocationDTO(
                iwhr.id,
                iwhr.refId,
                iwhr.itemWarehouseId,
                iwhr.siteId,
                iwhr.warehouseId,
                iwhr.locationId,
                iwhr.itemId,
                iwhr.locationType,
                iwhr.type,
                iwhr.headerId,
                iwhr.transactionId,
                iwhr.reservedQuantity,
                iwhr.executedQuantity,
                iwhr.remainingQuantity,
                iwhr.state,
                iwhr.companyId,
                iwhr.createDate,
                iwhr.createBy,
                iwhr.modifiedDate,
                iwhr.updateBy,
                iwhr.version,
                iwhr.status
            )
            FROM ItemWarehouseAllocation iwhr
            WHERE iwhr.companyId = :cid
              AND (iwhr.id IN :ids)
              AND ('#' = :type OR iwhr.type = :type)
              AND ('#' IN :ignoreStates OR iwhr.state NOT IN :ignoreStates)
              AND (iwhr.status = 1)
            """)
    Stream<ItemWarehouseAllocationDTO> getItemWarehouseAllocationDTOsByIDs(
            @Param("cid") Long cid,
            @Param("ids") Set<Long> ids,
            @Param("type") String type,
            @Param("ignoreStates") Set<String> ignoreStates
    );

    /** Giai đoạn 2: query cũ dùng danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseAllocationDTO(
                iwhr.id, iwhr.refId, iwhr.itemWarehouseId,
                iwhr.siteId, iwhr.warehouseId, iwhr.locationId, iwhr.itemId, site.code,
                warehouse.code, location.code, iwhr.locationType,
                item.code, iwhr.type, iwhr.headerId, iwhr.transactionId,
                iwhr.reservedQuantity, iwhr.executedQuantity, iwhr.remainingQuantity, iwhr.state,
                iwhr.companyId, iwhr.createDate, iwhr.createBy, iwhr.modifiedDate,
                iwhr.updateBy, iwhr.version, iwhr.status
            )
            FROM ItemWarehouseAllocation iwhr
            JOIN Site site ON site.id = iwhr.siteId
            JOIN Warehouse warehouse ON warehouse.id = iwhr.warehouseId
            LEFT JOIN WarehouseLocation location ON location.id = iwhr.locationId
            JOIN Item item ON item.id = iwhr.itemId
            WHERE iwhr.companyId = :cid
              AND (site.code IN :siteCodes)
              AND (warehouse.code IN :warehouseCodes)
              AND (item.code IN :itemCodes)
              AND ('#' IN :states OR iwhr.state IN :states)
              AND (iwhr.status = 1)
            """)
    Stream<ItemWarehouseAllocationDTO> getItemWarehouseAllocationDTOsBy(
            @Param("cid") Long cid,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("states") Set<String> states
    );
     */


}
