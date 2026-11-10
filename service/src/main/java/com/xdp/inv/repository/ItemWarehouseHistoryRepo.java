package com.xdp.inv.repository;

import com.xdp.inv.model.ItemWarehouseHistory;
import com.xdp.lib.repo.BaseRepo;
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

    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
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
     */


    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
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
     */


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
              AND ih.trans_date >= :fromDate
              AND ih.trans_date < :toDate
              AND (:itemIdsEmpty = true OR lh.item_id IN (:itemIds))
              AND (:warehouseIdsEmpty = true OR lh.warehouse_id IN (:warehouseIds))
            GROUP BY lh.item_id, lh.site_id, lh.warehouse_id
            """, nativeQuery = true)
    List<Object[]> findNetAmountInRange(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("warehouseIds") List<Long> warehouseIds,
            @Param("warehouseIdsEmpty") boolean warehouseIdsEmpty
    );

    /**
    @Deprecated(forRemoval = true)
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

    --- Site-level queries (no warehouse grouping) ---
     */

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

    /**
     * Lấy toàn bộ giao dịch trong kỳ [fromDate, toDate) kèm amount từ lot_history.
     * Kết quả: (item_id, site_id, action, command, qty, amount, header_id, code, description, trans_date)
     * Filter ngày được đẩy vào trong CTE để DB dùng index trên trans_date trước, tránh full scan.
     */
    @Query(value = """
            WITH tx_qty AS (
                SELECT iwh.inv_header_id, iwh.item_id, iwh.site_id,
                       iwh.action, iwh.command,
                       SUM(iwh.quantity) AS qty,
                       ih.code, ih.description, ih.trans_date
                FROM scm_inv_service.item_warehouse_history iwh
                JOIN scm_inv_service.inv_header ih
                     ON ih.id = iwh.inv_header_id
                    AND ih.company_id = :companyId AND ih.status = 1
                    AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                WHERE iwh.company_id = :companyId AND iwh.status = 1
                  AND (:itemIdsEmpty = true OR iwh.item_id IN (:itemIds))
                  AND (:siteIdsEmpty = true OR iwh.site_id IN (:siteIds))
                GROUP BY iwh.inv_header_id, iwh.item_id, iwh.site_id, iwh.action, iwh.command,
                         ih.code, ih.description, ih.trans_date
            ),
            tx_amt AS (
                SELECT lh.inv_header_id, lh.item_id, lh.site_id,
                       lh.command,
                       SUM(COALESCE(lh.total_amount, 0)) AS amount
                FROM scm_inv_service.lot_history lh
                JOIN scm_inv_service.inv_header ih
                     ON ih.id = lh.inv_header_id
                    AND ih.company_id = :companyId AND ih.status = 1
                    AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                WHERE lh.company_id = :companyId AND lh.status = 1
                  AND (:itemIdsEmpty = true OR lh.item_id IN (:itemIds))
                  AND (:siteIdsEmpty = true OR lh.site_id IN (:siteIds))
                GROUP BY lh.inv_header_id, lh.item_id, lh.site_id, lh.command
            )
            SELECT q.item_id, q.site_id, q.action, q.command,
                   q.qty, COALESCE(a.amount, 0) AS amount,
                   q.inv_header_id AS header_id, q.code, q.description, q.trans_date
            FROM tx_qty q
            LEFT JOIN tx_amt a
                 ON a.inv_header_id = q.inv_header_id
                AND a.item_id = q.item_id AND a.site_id = q.site_id
                AND a.command = q.command
            ORDER BY q.item_id ASC, q.site_id ASC, q.trans_date ASC, q.inv_header_id ASC
            """, nativeQuery = true)
    List<Object[]> findTransactionsBySiteInRange(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty
    );

}
