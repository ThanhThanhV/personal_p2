package com.xdp.inv.repository;

import com.xdp.inv.model.ItemWarehouseHistory;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseHistoryDTO;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.time.Instant;

@Repository
public interface ItemWarehouseHistoryRepo extends BaseRepo<ItemWarehouseHistory, Long> {

    @Query(value = """
            SELECT
                iwh.item_id,
                iwh.site_id,
                iwh.warehouse_id,
                SUM(CASE WHEN iwh.command = 'INCREASE' THEN COALESCE(iwh.quantity, 0)
                         ELSE -COALESCE(iwh.quantity, 0) END) AS on_hand
            FROM scm_inv_service.item_warehouse_history iwh
            WHERE iwh.company_id = :companyId
              AND iwh.status = 1
              AND iwh.trans_date < :asOf
              AND (:itemIdsEmpty = true OR iwh.item_id IN (:itemIds))
              AND (:siteIdsEmpty = true OR iwh.site_id IN (:siteIds))
              AND (:warehouseIdsEmpty = true OR iwh.warehouse_id IN (:warehouseIds))
            GROUP BY iwh.item_id, iwh.site_id, iwh.warehouse_id
            """, nativeQuery = true)
    List<Object[]> findOnHandSnapshotBefore(
            @Param("companyId") Long companyId,
            @Param("asOf") Instant asOf,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty,
            @Param("warehouseIds") List<Long> warehouseIds,
            @Param("warehouseIdsEmpty") boolean warehouseIdsEmpty
    );

    Optional<ItemWarehouseHistory> findByCompanyIdAndId(Long companyId, Long id);

    List<ItemWarehouseHistory> findByCompanyId(Long companyId);

    List<ItemWarehouseHistory> findByCompanyIdAndIdIn(Long companyId, List<Long> ids);

    @Deprecated
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseHistoryDTO(
                iwh.id, iwh.itemWarehouseId, iwh.warehouseId, iwh.locationId, iwh.siteId, iwh.itemId,
                wh.code, wh.name,
                lc.code, lc.type, lc.name, site.code, item.code,
                iwh.invHeaderId, iwh.invTransactionId, iwh.lotTransactionId, iwh.unit, iwh.transDate,
                iwh.quantity, iwh.available, iwh.onHand, iwh.allocated, iwh.allocatedSo, iwh.allocatedGi,
                iwh.cancelled, iwh.week, iwh.action, iwh.command, iwh.oldData,
                iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                iwh.updateBy, iwh.version, iwh.status
            )
            FROM ItemWarehouseHistory iwh
            LEFT JOIN Warehouse wh ON wh.id = iwh.warehouseId
            LEFT JOIN WarehouseLocation lc ON lc.id = iwh.locationId
            JOIN Site site ON site.id = iwh.siteId
            JOIN Item item ON item.id = iwh.itemId
            WHERE iwh.companyId = :companyId
              AND (site.code IN :siteCodes)
              AND (wh.code IN :warehouseCodes)
              AND (item.code IN :itemCodes)
              AND (iwh.unit IN :units)
              AND (iwh.status = 1)
            """)
    List<ItemWarehouseHistoryDTO> getItemWareHouseHistoryDTOsBy(
            @Param("companyId") Long companyId,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("units") Set<String> units
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseHistoryDTO(
                iwh.id, iwh.itemWarehouseId, iwh.warehouseId, iwh.locationId, iwh.siteId, iwh.itemId,
                wh.code, wh.name,
                lc.code, lc.type, lc.name, site.code, item.code,
                iwh.invHeaderId, iwh.invTransactionId, iwh.lotTransactionId, iwh.unit, iwh.transDate,
                iwh.quantity, iwh.available, iwh.onHand, iwh.allocated, iwh.allocatedSo, iwh.allocatedGi,
                iwh.cancelled, iwh.week, iwh.action, iwh.command, iwh.oldData,
                iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                iwh.updateBy, iwh.version, iwh.status
            )
            FROM ItemWarehouseHistory iwh
            LEFT JOIN Warehouse wh ON wh.id = iwh.warehouseId AND wh.companyId = :companyId
            LEFT JOIN WarehouseLocation lc ON lc.id = iwh.locationId AND lc.companyId = :companyId
            JOIN Site site ON site.id = iwh.siteId
            JOIN Item item ON item.id = iwh.itemId
            WHERE iwh.companyId   = :companyId
              AND (site.code IN :siteCodes)
              AND (wh.code IN :warehouseCodes)
              AND (item.code IN :itemCodes)
              AND (iwh.unit IN :units)
              AND (iwh.status = 1)
            """)
    List<ItemWarehouseHistoryDTO> getItemWareHouseHistoryDTOsByCode(
            @Param("companyId") Long companyId,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("units") Set<String> units
    );

    @Query(value = """
            SELECT
                iwh.item_id,
                iwh.site_id,
                iwh.warehouse_id,
                SUM(CASE WHEN iwh.command = 'INCREASE' THEN COALESCE(iwh.quantity, 0)
                         ELSE -COALESCE(iwh.quantity, 0) END) AS net_qty
            FROM scm_inv_service.item_warehouse_history iwh
            WHERE iwh.company_id = :companyId
              AND iwh.status = 1
              AND iwh.trans_date >= :fromDate
              AND iwh.trans_date < :toDate
              AND (:itemIdsEmpty = true OR iwh.item_id IN (:itemIds))
              AND (:warehouseIdsEmpty = true OR iwh.warehouse_id IN (:warehouseIds))
            GROUP BY iwh.item_id, iwh.site_id, iwh.warehouse_id
            """, nativeQuery = true)
    List<Object[]> findNetQtyInRange(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("warehouseIds") List<Long> warehouseIds,
            @Param("warehouseIdsEmpty") boolean warehouseIdsEmpty
    );

    /**
     * Tính net amount (nhập - xuất) từ đầu đến toDate dựa trên lot_history.total_amount.
     * Dùng cho FIFO items: giá trị tồn cuối = SUM(INCREASE) - SUM(DECREASE).
     * command INCREASE → cộng, DECREASE → trừ (lot_history ghi đúng chiều theo từng action GR/GI/ADJ/TRN/SPLIT/MERGE).
     * TODO: xác nhận action code của ADJ-IN, ADJ-OUT, TRN, SPLIT, MERGE với team nếu cần lọc theo action cụ thể.
     */
    @Query(value = """
            SELECT
                lh.item_id,
                lh.site_id,
                lh.warehouse_id,
                SUM(CASE WHEN lh.command = 'INCREASE' THEN COALESCE(lh.total_amount, 0)
                         ELSE -COALESCE(lh.total_amount, 0) END) AS net_amount
            FROM scm_inv_service.lot_history lh
            JOIN scm_inv_service.inv_header ih ON ih.id = lh.inv_header_id
            WHERE lh.company_id = :companyId
              AND lh.status = 1
              AND ih.status = 1
              AND ih.trans_date < :toDate
              AND (:itemIdsEmpty = true OR lh.item_id IN (:itemIds))
              AND (:warehouseIdsEmpty = true OR lh.warehouse_id IN (:warehouseIds))
            GROUP BY lh.item_id, lh.site_id, lh.warehouse_id
            """, nativeQuery = true)
    List<Object[]> findNetAmountUpTo(
            @Param("companyId") Long companyId,
            @Param("toDate") Instant toDate,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("warehouseIds") List<Long> warehouseIds,
            @Param("warehouseIdsEmpty") boolean warehouseIdsEmpty
    );

    // --- Site-level queries (no warehouse grouping) ---

    @Query(value = """
            SELECT iwh.item_id, iwh.site_id,
              SUM(CASE WHEN iwh.command = 'INCREASE' THEN COALESCE(iwh.quantity, 0)
                       ELSE -COALESCE(iwh.quantity, 0) END) AS net_qty
            FROM scm_inv_service.item_warehouse_history iwh
            WHERE iwh.company_id = :companyId AND iwh.status = 1
              AND iwh.trans_date >= :fromDate AND iwh.trans_date < :toDate
              AND (:itemIdsEmpty = true OR iwh.item_id IN (:itemIds))
              AND (:siteIdsEmpty = true OR iwh.site_id IN (:siteIds))
            GROUP BY iwh.item_id, iwh.site_id
            """, nativeQuery = true)
    List<Object[]> findNetQtyBySiteInRange(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty
    );

    @Query(value = """
            SELECT iwh.item_id, iwh.site_id,
              SUM(CASE WHEN iwh.command = 'INCREASE' THEN COALESCE(iwh.quantity, 0) ELSE 0 END) AS inbound_qty,
              SUM(CASE WHEN iwh.command = 'DECREASE' THEN COALESCE(iwh.quantity, 0) ELSE 0 END) AS outbound_qty
            FROM scm_inv_service.item_warehouse_history iwh
            WHERE iwh.company_id = :companyId AND iwh.status = 1
              AND iwh.trans_date >= :fromDate AND iwh.trans_date < :toDate
              AND (:itemIdsEmpty = true OR iwh.item_id IN (:itemIds))
              AND (:siteIdsEmpty = true OR iwh.site_id IN (:siteIds))
            GROUP BY iwh.item_id, iwh.site_id
            """, nativeQuery = true)
    List<Object[]> findInboundOutboundQtyBySiteInRange(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty
    );

    @Query(value = """
            SELECT iwh.item_id, iwh.site_id,
              SUM(CASE WHEN iwh.command = 'INCREASE' THEN COALESCE(iwh.quantity, 0)
                       ELSE -COALESCE(iwh.quantity, 0) END) AS net_qty
            FROM scm_inv_service.item_warehouse_history iwh
            WHERE iwh.company_id = :companyId AND iwh.status = 1
              AND iwh.trans_date < :asOf
              AND (:itemIdsEmpty = true OR iwh.item_id IN (:itemIds))
              AND (:siteIdsEmpty = true OR iwh.site_id IN (:siteIds))
            GROUP BY iwh.item_id, iwh.site_id
            """, nativeQuery = true)
    List<Object[]> findNetQtyBySiteBefore(
            @Param("companyId") Long companyId,
            @Param("asOf") Instant asOf,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty
    );

}
