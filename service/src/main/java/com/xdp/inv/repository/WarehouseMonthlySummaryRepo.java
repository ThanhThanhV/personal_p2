package com.xdp.inv.repository;

import com.xdp.inv.dto.report.projection.WarehouseMonthlyAmountProjection;
import com.xdp.inv.dto.report.projection.WarehouseMonthlyQtyProjection;
import com.xdp.inv.dto.report.projection.WarehouseMonthlyAggregateProjection;
import com.xdp.inv.report.warehouse_monthly.repository.WarehouseMonthlyReportProjection;
import com.xdp.inv.model.WarehouseMonthlySummary;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.stream.Stream;
import java.util.List;

@Repository
public interface WarehouseMonthlySummaryRepo extends JpaRepository<WarehouseMonthlySummary, Long> {

    @Query("""
            SELECT MAX(s.monthDate)
            FROM WarehouseMonthlySummary s
            WHERE s.companyId = :companyId
              AND s.closed = true
            """)
    LocalDate findLatestClosedMonth(@Param("companyId") Long companyId);

    /**
     * Báo cáo native cố định để có thể copy sang PostgreSQL chạy/EXPLAIN trực tiếp.
     * Hai tầng group bảo đảm khi xem nhiều tháng: opening lấy kỳ đầu, closing lấy kỳ cuối,
     * còn nhập/xuất cộng toàn khoảng. Unit luôn là chiều nhóm để không cộng khác đơn vị.
     */
    @Query(value = """
            WITH monthly_group AS (
                SELECT
                    s.month_date,
                    CASE WHEN 'SITE' IN (:groupBy) THEN s.site_id END AS site_id,
                    CASE WHEN 'WAREHOUSE' IN (:groupBy) THEN s.warehouse_id END AS warehouse_id,
                    CASE WHEN 'LOCATION' IN (:groupBy) THEN s.location_type END AS location_type,
                    CASE WHEN 'LOCATION' IN (:groupBy) THEN s.location_id END AS location_id,
                    CASE WHEN 'ITEM' IN (:groupBy) THEN s.item_id END AS item_id,
                    CASE WHEN 'ITEM' IN (:groupBy) THEN i.code END AS item_code,
                    CASE WHEN 'ITEM' IN (:groupBy) THEN i.name END AS item_name,
                    CASE WHEN 'ITEM' IN (:groupBy) THEN i.goods_type_id END AS goods_type_id,
                    CASE WHEN 'ITEM' IN (:groupBy) THEN gt.code END AS goods_type_code,
                    CASE WHEN 'ITEM' IN (:groupBy) THEN gt.name END AS goods_type_name,
                    CASE WHEN 'ITEM' IN (:groupBy) THEN i.goods_group_id END AS goods_group_id,
                    CASE WHEN 'ITEM' IN (:groupBy) THEN gg.code END AS goods_group_code,
                    CASE WHEN 'ITEM' IN (:groupBy) THEN gg.name END AS goods_group_name,
                    COALESCE(s.unit, i.unit) AS unit,
                    SUM(s.opening_qty) AS opening_qty,
                    SUM(s.opening_amount) AS opening_amount,
                    SUM(s.import_qty) AS import_qty,
                    SUM(s.import_amount) AS import_amount,
                    SUM(s.export_qty) AS export_qty,
                    SUM(s.export_amount) AS export_amount,
                    SUM(s.closing_qty) AS closing_qty,
                    SUM(s.closing_amount) AS closing_amount
                FROM scm_inv_service.warehouse_monthly_summary s
                JOIN scm_inv_service.item i
                  ON i.company_id = s.company_id AND i.id = s.item_id
                LEFT JOIN scm_inv_service.category gt
                  ON gt.company_id = i.company_id AND gt.id = i.goods_type_id AND gt.type = 'goods-type'
                LEFT JOIN scm_inv_service.category gg
                  ON gg.company_id = i.company_id AND gg.id = i.goods_group_id AND gg.type = 'goods-group'
                WHERE s.company_id = :companyId
                  AND s.month_date >= :fromMonth
                  AND s.month_date <= :toMonth
                  AND s.closed = TRUE
                  AND (-1 IN (:siteIds) OR s.site_id IN (:siteIds))
                  AND (-1 IN (:warehouseIds) OR s.warehouse_id IN (:warehouseIds))
                  AND ('#' IN (:locationTypes) OR LOWER(s.location_type) IN (:locationTypes))
                  AND (-1 IN (:locationIds) OR s.location_id IN (:locationIds))
                  AND (-1 IN (:itemIds) OR s.item_id IN (:itemIds))
                GROUP BY 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15
            ), report_rows AS (
                SELECT
                    CASE WHEN 'MONTH' IN (:groupBy) THEN month_date END AS month_date,
                    site_id,
                    warehouse_id,
                    location_type,
                    location_id,
                    item_id,
                    item_code,
                    item_name,
                    goods_type_id,
                    goods_type_code,
                    goods_type_name,
                    goods_group_id,
                    goods_group_code,
                    goods_group_name,
                    unit,
                    CASE WHEN 'MONTH' IN (:groupBy)
                         THEN SUM(opening_qty)
                         ELSE (ARRAY_AGG(opening_qty ORDER BY month_date))[1]
                    END AS opening_qty,
                    CASE WHEN 'MONTH' IN (:groupBy)
                         THEN SUM(opening_amount)
                         ELSE (ARRAY_AGG(opening_amount ORDER BY month_date))[1]
                    END AS opening_amount,
                    SUM(import_qty) AS import_qty,
                    SUM(import_amount) AS import_amount,
                    SUM(export_qty) AS export_qty,
                    SUM(export_amount) AS export_amount,
                    CASE WHEN 'MONTH' IN (:groupBy)
                         THEN SUM(closing_qty)
                         ELSE (ARRAY_AGG(closing_qty ORDER BY month_date DESC))[1]
                    END AS closing_qty,
                    CASE WHEN 'MONTH' IN (:groupBy)
                         THEN SUM(closing_amount)
                         ELSE (ARRAY_AGG(closing_amount ORDER BY month_date DESC))[1]
                    END AS closing_amount
                FROM monthly_group
                GROUP BY 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15
            )
            SELECT
                month_date AS "monthDate",
                site_id AS "siteId",
                warehouse_id AS "warehouseId",
                location_type AS "locationType",
                location_id AS "locationId",
                item_id AS "itemId",
                item_code AS "itemCode",
                item_name AS "itemName",
                goods_type_id AS "goodsTypeId",
                goods_type_code AS "goodsTypeCode",
                goods_type_name AS "goodsTypeName",
                goods_group_id AS "goodsGroupId",
                goods_group_code AS "goodsGroupCode",
                goods_group_name AS "goodsGroupName",
                unit,
                opening_qty AS "openingQty",
                opening_amount AS "openingAmount",
                import_qty AS "importQty",
                import_amount AS "importAmount",
                export_qty AS "exportQty",
                export_amount AS "exportAmount",
                closing_qty AS "closingQty",
                closing_amount AS "closingAmount",
                CASE WHEN closing_qty = 0 THEN 0
                     ELSE closing_amount / closing_qty
                END AS "averageCost",
                COUNT(*) OVER () AS "totalRows"
            FROM report_rows
            ORDER BY month_date NULLS FIRST, site_id NULLS FIRST, warehouse_id NULLS FIRST,
                     location_type NULLS FIRST, location_id NULLS FIRST, item_id NULLS FIRST, unit
            LIMIT :limit OFFSET :offset
            """, nativeQuery = true)
    List<WarehouseMonthlyReportProjection> report(
            @Param("companyId") Long companyId,
            @Param("fromMonth") LocalDate fromMonth,
            @Param("toMonth") LocalDate toMonth,
            @Param("groupBy") List<String> groupBy,
            @Param("siteIds") List<Long> siteIds,
            @Param("warehouseIds") List<Long> warehouseIds,
            @Param("locationTypes") List<String> locationTypes,
            @Param("locationIds") List<Long> locationIds,
            @Param("itemIds") List<Long> itemIds,
            @Param("limit") int limit,
            @Param("offset") long offset
    );

    @Query("""
            SELECT s
            FROM WarehouseMonthlySummary s
            WHERE s.companyId = :companyId
              AND s.monthDate = :monthDate
            """)
    Stream<WarehouseMonthlySummary> findByCompanyIdAndMonthDate(
            @Param("companyId") Long companyId,
            @Param("monthDate") LocalDate monthDate
    );

    @Query("""
            SELECT s FROM WarehouseMonthlySummary s
            WHERE s.companyId = :companyId
              AND s.monthDate >= :fromMonth
              AND s.monthDate <= :toMonth
              AND (:filterSiteId = false OR s.siteId = :siteId)
              AND (:filterWarehouseId = false OR s.warehouseId = :warehouseId)
              AND (:filterLocationId = false OR s.locationId = :locationId)
              AND (:filterItemId = false OR s.itemId = :itemId)
            ORDER BY s.monthDate DESC, s.siteId, s.warehouseId, s.locationId, s.itemId
            """)
    Page<WarehouseMonthlySummary> searchData(
            @Param("companyId") Long companyId,
            @Param("fromMonth") LocalDate fromMonth,
            @Param("toMonth") LocalDate toMonth,
            @Param("filterSiteId") boolean filterSiteId,
            @Param("siteId") Long siteId,
            @Param("filterWarehouseId") boolean filterWarehouseId,
            @Param("warehouseId") Long warehouseId,
            @Param("filterLocationId") boolean filterLocationId,
            @Param("locationId") Long locationId,
            @Param("filterItemId") boolean filterItemId,
            @Param("itemId") Long itemId,
            Pageable pageable
    );

    @Query("""
            SELECT s FROM WarehouseMonthlySummary s
            WHERE s.companyId = :companyId
              AND s.monthDate >= :fromMonth
              AND s.monthDate <= :toMonth
              AND (:filterSiteIds = false OR s.siteId IN :siteIds)
              AND (:filterWarehouseIds = false OR s.warehouseId IN :warehouseIds)
              AND (:filterLocationTypes = false OR s.locationType IN :locationTypes)
              AND (:filterLocationIds = false OR s.locationId IN :locationIds)
              AND (:filterItemIds = false OR s.itemId IN :itemIds)
            ORDER BY s.monthDate DESC, s.siteId, s.warehouseId, s.locationId, s.itemId
            """)
    Page<WarehouseMonthlySummary> searchDataByPayload(
            @Param("companyId") Long companyId,
            @Param("fromMonth") LocalDate fromMonth,
            @Param("toMonth") LocalDate toMonth,
            @Param("filterSiteIds") boolean filterSiteIds,
            @Param("siteIds") List<Long> siteIds,
            @Param("filterWarehouseIds") boolean filterWarehouseIds,
            @Param("warehouseIds") List<Long> warehouseIds,
            @Param("filterLocationTypes") boolean filterLocationTypes,
            @Param("locationTypes") List<String> locationTypes,
            @Param("filterLocationIds") boolean filterLocationIds,
            @Param("locationIds") List<Long> locationIds,
            @Param("filterItemIds") boolean filterItemIds,
            @Param("itemIds") List<Long> itemIds,
            Pageable pageable
    );

    @Query("""
            SELECT s.monthDate AS monthDate,
                   SUM(s.openingQty) AS openingQty,
                   SUM(s.openingAmount) AS openingAmount,
                   SUM(s.importQty) AS importQty,
                   SUM(s.importAmount) AS importAmount,
                   SUM(s.exportQty) AS exportQty,
                   SUM(s.exportAmount) AS exportAmount,
                   SUM(s.closingQty) AS closingQty,
                   SUM(s.closingAmount) AS closingAmount
            FROM WarehouseMonthlySummary s
            WHERE s.companyId = :companyId
              AND s.monthDate >= :fromMonth
              AND s.monthDate <= :toMonth
              AND (:filterSiteId = false OR s.siteId = :siteId)
              AND (:filterWarehouseId = false OR s.warehouseId = :warehouseId)
              AND (:filterLocationType = false OR s.locationType = :locationType)
              AND (:filterLocationId = false OR s.locationId = :locationId)
              AND (:filterItemId = false OR s.itemId = :itemId)
            GROUP BY s.monthDate
            ORDER BY s.monthDate
            """)
    List<WarehouseMonthlyAggregateProjection> aggregateByMonth(
            @Param("companyId") Long companyId,
            @Param("fromMonth") LocalDate fromMonth,
            @Param("toMonth") LocalDate toMonth,
            @Param("filterSiteId") boolean filterSiteId,
            @Param("siteId") Long siteId,
            @Param("filterWarehouseId") boolean filterWarehouseId,
            @Param("warehouseId") Long warehouseId,
            @Param("filterLocationType") boolean filterLocationType,
            @Param("locationType") String locationType,
            @Param("filterLocationId") boolean filterLocationId,
            @Param("locationId") Long locationId,
            @Param("filterItemId") boolean filterItemId,
            @Param("itemId") Long itemId
    );

    @Query("""
            SELECT s.monthDate AS monthDate,
                   SUM(s.openingQty) AS openingQty,
                   SUM(s.openingAmount) AS openingAmount,
                   SUM(s.importQty) AS importQty,
                   SUM(s.importAmount) AS importAmount,
                   SUM(s.exportQty) AS exportQty,
                   SUM(s.exportAmount) AS exportAmount,
                   SUM(s.closingQty) AS closingQty,
                   SUM(s.closingAmount) AS closingAmount
            FROM WarehouseMonthlySummary s
            WHERE s.companyId = :companyId
              AND s.monthDate >= :fromMonth
              AND s.monthDate <= :toMonth
              AND (:filterSiteIds = false OR s.siteId IN :siteIds)
              AND (:filterWarehouseIds = false OR s.warehouseId IN :warehouseIds)
              AND (:filterLocationTypes = false OR s.locationType IN :locationTypes)
              AND (:filterLocationIds = false OR s.locationId IN :locationIds)
              AND (:filterItemIds = false OR s.itemId IN :itemIds)
            GROUP BY s.monthDate
            ORDER BY s.monthDate
            """)
    List<WarehouseMonthlyAggregateProjection> aggregateByMonthPayload(
            @Param("companyId") Long companyId,
            @Param("fromMonth") LocalDate fromMonth,
            @Param("toMonth") LocalDate toMonth,
            @Param("filterSiteIds") boolean filterSiteIds,
            @Param("siteIds") List<Long> siteIds,
            @Param("filterWarehouseIds") boolean filterWarehouseIds,
            @Param("warehouseIds") List<Long> warehouseIds,
            @Param("filterLocationTypes") boolean filterLocationTypes,
            @Param("locationTypes") List<String> locationTypes,
            @Param("filterLocationIds") boolean filterLocationIds,
            @Param("locationIds") List<Long> locationIds,
            @Param("filterItemIds") boolean filterItemIds,
            @Param("itemIds") List<Long> itemIds
    );

    @Query(value = """
            SELECT
                h.company_id AS companyId,
                h.site_id AS siteId,
                h.warehouse_id AS warehouseId,
                h.location_id AS locationId,
                COALESCE(NULLIF(LOWER(h.location_type), ''),
                         CASE WHEN h.location_id IS NULL THEN 'warehouse' ELSE 'location' END) AS locationType,
                h.item_id AS itemId,
                MAX(h.unit) AS unit,
            
                SUM(
                    CASE WHEN h.command = 'INCREASE'
                         THEN ABS(COALESCE(h.quantity, 0))
                         ELSE 0
                    END
                ) AS importQty,
            
                SUM(
                    CASE WHEN h.command = 'DECREASE'
                              AND UPPER(COALESCE(item.pricing_method, '')) = 'AVERAGE'
                              AND UPPER(COALESCE(movement_header.trans_type, '')) <> 'GI-RET'
                              AND UPPER(COALESCE(movement_header.transaction, '')) NOT IN ('SPLIT', 'MERGE')
                         THEN ABS(COALESCE(h.quantity, 0))
                         ELSE 0
                    END
                ) AS exportQty,

                SUM(
                    CASE WHEN h.command = 'DECREASE'
                              AND (
                                   UPPER(COALESCE(item.pricing_method, '')) <> 'AVERAGE'
                                OR UPPER(COALESCE(movement_header.trans_type, '')) = 'GI-RET'
                                OR UPPER(COALESCE(movement_header.transaction, '')) IN ('SPLIT', 'MERGE')
                              )
                         THEN ABS(COALESCE(h.quantity, 0))
                         ELSE 0
                    END
                ) AS fixedExportQty
            
            FROM scm_inv_service.item_warehouse_history h
            LEFT JOIN scm_inv_service.inv_header movement_header
                ON movement_header.company_id = h.company_id
               AND movement_header.id = h.inv_header_id
            JOIN scm_inv_service.item item ON item.id = h.item_id
            WHERE h.company_id = :companyId
              AND h.trans_date >= :fromDate
              AND h.trans_date < :toDate
              AND h.status = 1
              AND (movement_header.id IS NULL OR movement_header.status = 1)
              -- GR gốc và phiếu DOCUMENT-CANCEL là một cặp triệt tiêu.
              -- Loại cả hai phía kể cả khi nằm ở hai tháng khác nhau.
              AND NOT (
                    COALESCE(movement_header.transaction, '') = 'GR'
                AND (
                       COALESCE(movement_header.canceled, FALSE) = TRUE
                    OR COALESCE(movement_header.ref_type, '') = 'DOCUMENT-CANCEL'
                    OR EXISTS (
                        SELECT 1
                        FROM scm_inv_service.inv_header cancel_pair
                        WHERE cancel_pair.company_id = movement_header.company_id
                          AND cancel_pair.status = 1
                          AND cancel_pair.transaction = 'GR'
                          AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                          AND cancel_pair.ref_code = movement_header.code
                    )
                )
              )
            GROUP BY
                h.company_id,
                h.site_id,
                h.warehouse_id,
                COALESCE(NULLIF(LOWER(h.location_type), ''),
                         CASE WHEN h.location_id IS NULL THEN 'warehouse' ELSE 'location' END),
                h.location_id,
                h.item_id
            """, nativeQuery = true)
    Stream<WarehouseMonthlyQtyProjection> sumQtyByMonth(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate
    );

    @Query(value = """
            WITH money_movement AS (
            
                -- 1. GR - nhập kho
                SELECT
                    ih.company_id,
                    it.site_id,
                    it.warehouse_id,
                    it.location_id AS location_id,
                    it.location_type AS location_type,
                    it.item_id,
                    it.unit AS unit,
                    FALSE AS fixed_export,
                    CASE
                        WHEN lh.command = 'DECREASE'
                            THEN -ABS(COALESCE(lh.total_amount, 0))
                        ELSE ABS(COALESCE(lh.total_amount, 0))
                    END AS amount
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON it.inv_header_id = ih.id
                   AND it.company_id = ih.company_id
                JOIN scm_inv_service.lot_history lh
                    ON lh.inv_transaction_id = it.id
                   AND lh.action = 'GR'
                   AND lh.company_id = ih.company_id
                WHERE ih.company_id = :companyId
                  AND ih.status = 1
                  AND it.status <> 0
                  AND lh.status <> 0
                  AND ih.transaction = 'GR'
                  AND COALESCE(ih.canceled, FALSE) = FALSE
                  AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL'
                  AND NOT EXISTS (
                      SELECT 1
                      FROM scm_inv_service.inv_header cancel_pair
                      WHERE cancel_pair.company_id = ih.company_id
                        AND cancel_pair.status = 1
                        AND cancel_pair.transaction = 'GR'
                        AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                        AND cancel_pair.ref_code = ih.code
                  )
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate
            
                UNION ALL
            
                -- 2. GI của hàng tính giá bình quân; GI-RET giữ giá phiếu/lô gốc.
                SELECT
                    ih.company_id,
                    lt.site_id,
                    lt.warehouse_id,
                    lt.location_id AS location_id,
                    lt.location_type AS location_type,
                    it.item_id,
                    lt.unit AS unit,
                    (UPPER(COALESCE(ih.trans_type, '')) = 'GI-RET') AS fixed_export,
                    CASE
                        WHEN lth.command = 'DECREASE'
                            THEN -ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0))
                        WHEN lth.command = 'INCREASE'
                            THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0))
                        ELSE 0
                    END AS amount
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON it.inv_header_id = ih.id
                   AND it.company_id = ih.company_id
                JOIN scm_inv_service.lot_transaction lt
                    ON lt.inv_transaction_id = it.id
                   AND lt.company_id = ih.company_id
                JOIN scm_inv_service.item i
                    ON i.id = it.item_id
                   AND i.company_id = ih.company_id
                   AND i.pricing_method = 'AVERAGE'
                JOIN scm_inv_service.lot_history lth
                    ON lth.inv_transaction_id = it.id
                   AND lth.lot_id = lt.lot_id
                   AND lth.action = 'GI'
                   AND lth.company_id = ih.company_id
                LEFT JOIN LATERAL (
                    SELECT h.average_cost
                    FROM scm_inv_service.item_site_history h
                    WHERE h.company_id = ih.company_id
                      AND h.site_id = lt.site_id
                      AND h.item_id = it.item_id
                      AND h.inv_header_id = ih.id
                    ORDER BY h.create_date DESC
                    LIMIT 1
                ) ish ON true
                WHERE ih.company_id = :companyId
                  AND ih.status = 1
                  AND it.status <> 0
                  AND lt.status <> 0
                  AND lth.status <> 0
                  AND ih.transaction = 'GI'
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate
            
                UNION ALL
            
                -- 3. GI của hàng không tính bình quân: giữ nguyên giá từng lô.
                SELECT
                    ih.company_id,
                    lt.site_id,
                    lt.warehouse_id,
                    lt.location_id AS location_id,
                    lt.location_type AS location_type,
                    it.item_id,
                    lt.unit AS unit,
                    TRUE AS fixed_export,
                    CASE
                        WHEN lth.command = 'DECREASE'
                            THEN -ABS(COALESCE(lt.quantity, 0) * COALESCE(price.unit_cost, 0))
                        WHEN lth.command = 'INCREASE'
                            THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(price.unit_cost, 0))
                        ELSE 0
                    END AS amount
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON it.inv_header_id = ih.id
                   AND it.company_id = ih.company_id
                JOIN scm_inv_service.lot_transaction lt
                    ON lt.inv_transaction_id = it.id
                   AND lt.company_id = ih.company_id
                JOIN scm_inv_service.item i
                    ON i.id = it.item_id
                   AND i.company_id = ih.company_id
                   AND i.pricing_method <> 'AVERAGE'
                JOIN scm_inv_service.lot_history lth
                    ON lth.inv_transaction_id = it.id
                   AND lth.lot_id = lt.lot_id
                   AND lth.action = 'GI'
                   AND lth.company_id = ih.company_id
                LEFT JOIN LATERAL (
                    SELECT lh1.unit_cost
                    FROM scm_inv_service.lot_history lh1
                    WHERE lh1.company_id = ih.company_id
                      AND lh1.lot_id = lt.lot_id
                      AND lh1.item_id = it.item_id
                    ORDER BY lh1.trans_date DESC
                    LIMIT 1
                ) price ON true
                WHERE ih.company_id = :companyId
                  AND ih.status = 1
                  AND it.status <> 0
                  AND lt.status <> 0
                  AND lth.status <> 0
                  AND ih.transaction = 'GI'
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate
            
                UNION ALL
            
                -- 4. Điều chỉnh tăng/giảm; phiếu hủy đảo ngược chiều chứng từ gốc.
                SELECT
                    ih.company_id,
                    COALESCE(lt.site_id, it.site_id) AS site_id,
                    COALESCE(lt.warehouse_id, it.warehouse_id) AS warehouse_id,
                    COALESCE(lt.location_id, it.location_id) AS location_id,
                    COALESCE(lt.location_type, it.location_type) AS location_type,
                    it.item_id,
                    COALESCE(lt.unit, it.unit) AS unit,
                    (UPPER(COALESCE(item.pricing_method, '')) <> 'AVERAGE') AS fixed_export,
                    CASE
                        WHEN (ih.transaction = 'ADJ-IN' AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL')
                          OR (ih.transaction = 'ADJ-OUT' AND COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL')
                            THEN ABS(COALESCE(lt.quantity * lt.unit_cost, it.total_amount, 0))
                        WHEN (ih.transaction = 'ADJ-OUT' AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL')
                          OR (ih.transaction = 'ADJ-IN' AND COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL')
                            THEN -ABS(COALESCE(lt.quantity * lt.unit_cost, it.total_amount, 0))
                        ELSE 0
                    END AS amount
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON it.inv_header_id = ih.id
                   AND it.company_id = ih.company_id
                LEFT JOIN scm_inv_service.lot_transaction lt
                    ON lt.inv_transaction_id = it.id
                   AND lt.company_id = ih.company_id
                JOIN scm_inv_service.item item
                    ON item.id = it.item_id
                   AND item.company_id = ih.company_id
                WHERE ih.company_id = :companyId
                  AND ih.status = 1
                  AND it.status <> 0
                  AND (lt.id IS NULL OR lt.status <> 0)
                  AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate
            
                UNION ALL
            
                -- 5. Điều chuyển: SOURCE giảm, TARGET tăng và phải mang cùng giá trị.
                SELECT
                    ih.company_id,
                    lt.site_id,
                    lt.warehouse_id,
                    lt.location_id AS location_id,
                    lt.location_type AS location_type,
                    lt.item_id,
                    lt.unit AS unit,
                    (UPPER(COALESCE(item.pricing_method, '')) <> 'AVERAGE') AS fixed_export,
                    CASE
                        WHEN UPPER(lt.ref_type) = 'SOURCE'
                            THEN -ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0))
                        WHEN UPPER(lt.ref_type) = 'TARGET'
                            THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0))
                        ELSE 0
                    END AS amount
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.lot_transaction lt
                    ON lt.inv_header_id = ih.id
                   AND lt.company_id = ih.company_id
                JOIN scm_inv_service.item item
                    ON item.id = lt.item_id
                   AND item.company_id = ih.company_id
                WHERE ih.company_id = :companyId
                  AND ih.status = 1
                  AND lt.status <> 0
                  AND ih.transaction = 'TRN'
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate
            
                UNION ALL
            
                -- 6. Tách/gộp lô giữ nguyên giá trị thực tế của lô.
                SELECT
                    ih.company_id,
                    lh.site_id,
                    lh.warehouse_id,
                    lh.location_id AS location_id,
                    lh.location_type AS location_type,
                    lh.item_id,
                    lh.unit AS unit,
                    TRUE AS fixed_export,
                    CASE
                        WHEN lh.command = 'INCREASE'
                            THEN ABS(COALESCE(lh.total_amount, 0))
                        WHEN lh.command = 'DECREASE'
                            THEN -ABS(COALESCE(lh.total_amount, 0))
                        ELSE 0
                    END AS amount
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.lot_history lh
                    ON lh.inv_header_id = ih.id
                   AND lh.company_id = ih.company_id
                   AND lh.action IN ('SPLIT', 'MERGE')
                WHERE ih.company_id = :companyId
                  AND ih.status = 1
                  AND lh.status <> 0
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate
            )
            
            SELECT
                mm.company_id AS companyId,
                mm.site_id AS siteId,
                mm.warehouse_id AS warehouseId,
                mm.location_id AS locationId,
                mm.item_id AS itemId,
            
                MAX(mm.unit) AS unit,
                COALESCE(NULLIF(LOWER(mm.location_type), ''),
                         CASE WHEN mm.location_id IS NULL THEN 'warehouse' ELSE 'location' END) AS locationType,
            
                SUM(
                    CASE WHEN mm.amount > 0
                         THEN mm.amount
                         ELSE 0
                    END
                ) AS importAmount,
            
                SUM(
                    CASE WHEN mm.amount < 0 AND NOT mm.fixed_export
                         THEN ABS(mm.amount)
                         ELSE 0
                    END
                ) AS exportAmount,

                SUM(
                    CASE WHEN mm.amount < 0 AND mm.fixed_export
                         THEN ABS(mm.amount)
                         ELSE 0
                    END
                ) AS fixedExportAmount
            
            FROM money_movement mm
            GROUP BY
                mm.company_id,
                mm.site_id,
                mm.warehouse_id,
                COALESCE(NULLIF(LOWER(mm.location_type), ''),
                         CASE WHEN mm.location_id IS NULL THEN 'warehouse' ELSE 'location' END),
                mm.location_id,
                mm.item_id
            """, nativeQuery = true)
    Stream<WarehouseMonthlyAmountProjection> sumAmountByMonth(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate
    );

}
