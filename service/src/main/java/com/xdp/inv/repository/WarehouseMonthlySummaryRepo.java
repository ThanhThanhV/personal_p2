package com.xdp.inv.repository;

import com.xdp.inv.dto.report.projection.WarehouseMonthlyAggregateProjection;
import com.xdp.inv.dto.report.projection.WarehouseMonthlyAmountProjection;
import com.xdp.inv.dto.report.projection.WarehouseMonthlyQtyProjection;
import com.xdp.inv.model.WarehouseMonthlySummary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

@Repository
public interface WarehouseMonthlySummaryRepo extends JpaRepository<WarehouseMonthlySummary, Long> {

    @Query(value = """
            SELECT EXISTS (
                SELECT 1
                FROM scm_inv_service.lot_history history
                WHERE history.company_id = :companyId
                  AND history.status = 1
                  AND history.trans_date < :beforeDate
                  AND history.command IN ('INCREASE', 'DECREASE')
            )
            """, nativeQuery = true)
    boolean existsInventoryHistoryBefore(
            @Param("companyId") Long companyId,
            @Param("beforeDate") Instant beforeDate
    );

    @Query("""
            SELECT summary
            FROM WarehouseMonthlySummary summary
            WHERE summary.companyId = :companyId
              AND summary.monthDate = :monthDate
              AND summary.status = 1
              AND summary.closed = true
            """)
    Stream<WarehouseMonthlySummary> findClosedByCompanyIdAndMonthDate(
            @Param("companyId") Long companyId,
            @Param("monthDate") LocalDate monthDate
    );

    @Modifying
    @Query("""
            UPDATE WarehouseMonthlySummary summary
            SET summary.closed = false,
                summary.closedDate = null,
                summary.modifiedDate = :modifiedDate,
                summary.updateBy = :requester
            WHERE summary.companyId = :companyId
              AND summary.monthDate > :monthDate
              AND summary.status = 1
              AND summary.closed = true
            """)
    int invalidateClosedMonthsAfter(
            @Param("companyId") Long companyId,
            @Param("monthDate") LocalDate monthDate,
            @Param("modifiedDate") Instant modifiedDate,
            @Param("requester") String requester
    );

    String ITEM_CONFIGURATION = """
            WITH md_items AS (
                SELECT * FROM jsonb_to_recordset(CAST(:catalog AS jsonb)) AS i(
                    id bigint, pricing_method text, standard_cost numeric
                )
            )
            """;

    @Query(value = """
            SELECT h.item_id
            FROM scm_inv_service.item_warehouse_history h
            WHERE h.company_id = :companyId AND h.status = 1 AND h.item_id IS NOT NULL
              AND h.trans_date >= :fromDate AND h.trans_date < :toDate
            UNION
            SELECT t.item_id
            FROM scm_inv_service.inv_transaction t
            JOIN scm_inv_service.inv_header h ON h.company_id = t.company_id AND h.id = t.inv_header_id
            WHERE t.company_id = :companyId AND t.status <> 0 AND h.status = 1 AND t.item_id IS NOT NULL
              AND h.trans_date >= :fromDate AND h.trans_date < :toDate
            UNION
            SELECT t.item_id
            FROM scm_inv_service.lot_transaction t
            JOIN scm_inv_service.inv_header h ON h.company_id = t.company_id AND h.id = t.inv_header_id
            WHERE t.company_id = :companyId AND t.status <> 0 AND h.status = 1 AND t.item_id IS NOT NULL
              AND h.trans_date >= :fromDate AND h.trans_date < :toDate
            UNION
            SELECT t.item_id
            FROM scm_inv_service.lot_history t
            JOIN scm_inv_service.inv_header h ON h.company_id = t.company_id AND h.id = t.inv_header_id
            WHERE t.company_id = :companyId AND t.status <> 0 AND h.status = 1 AND t.item_id IS NOT NULL
              AND h.trans_date >= :fromDate AND h.trans_date < :toDate
            """, nativeQuery = true)
    List<Long> findMovementItemIds(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate
    );

    @Query("""
            SELECT MAX(s.monthDate)
            FROM WarehouseMonthlySummary s
            WHERE s.companyId = :companyId
              AND s.closed = true
            """)
    LocalDate findLatestClosedMonth(@Param("companyId") Long companyId);

    @Query("""
            SELECT s
            FROM WarehouseMonthlySummary s
            WHERE s.companyId = :companyId
              AND s.monthDate = :monthDate
            """)
    Stream<WarehouseMonthlySummary> findCurrentByCompanyIdAndMonthDate(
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

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu lượng/tiền.
    @Query(value = """
            SELECT
                h.company_id AS companyId,
                h.site_id AS siteId,
                MAX(site.code) AS siteCode,
                h.warehouse_id AS warehouseId,
                MAX(warehouse.code) AS warehouseCode,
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
                              AND UPPER(COALESCE(item.pricing_method, ''))
                                  = 'MOVING_AVERAGE'
                              AND UPPER(COALESCE(movement_header.trans_type, '')) <> 'GI-RET'
                              AND UPPER(COALESCE(movement_header.transaction, ''))
                                  NOT IN ('SPLIT', 'MERGE', 'TRANSFER')
                         THEN ABS(COALESCE(h.quantity, 0))
                         ELSE 0
                    END
                ) AS exportQty,

                SUM(
                    CASE WHEN h.command = 'DECREASE'
                              AND (
                                   UPPER(COALESCE(item.pricing_method, ''))
                                       <> 'MOVING_AVERAGE'
                                OR UPPER(COALESCE(movement_header.trans_type, '')) = 'GI-RET'
                                OR UPPER(COALESCE(movement_header.transaction, ''))
                                    IN ('SPLIT', 'MERGE', 'TRANSFER')
                              )
                         THEN ABS(COALESCE(h.quantity, 0))
                         ELSE 0
                    END
                ) AS fixedExportQty

            FROM scm_inv_service.item_warehouse_history h
            LEFT JOIN scm_inv_service.inv_header movement_header
                ON movement_header.company_id = h.company_id
               AND movement_header.id = h.inv_header_id
            LEFT JOIN scm_inv_service.site site
                ON site.company_id = h.company_id AND site.id = h.site_id
            LEFT JOIN scm_inv_service.warehouse warehouse
                ON warehouse.company_id = h.company_id AND warehouse.id = h.warehouse_id
            JOIN scm_inv_service.item item ON item.id = h.item_id AND item.company_id = h.company_id
            WHERE h.company_id = :companyId
              AND h.trans_date >= :fromDate
              AND h.trans_date < :toDate
              AND h.status = 1
              AND (movement_header.id IS NULL OR movement_header.status = 1)
              -- GI gốc và phiếu DOCUMENT-CANCEL là một cặp triệt tiêu; không
              -- để chúng biến thành nhập/xuất giả trong báo cáo, kể cả khác tháng.
              AND NOT (
                    COALESCE(movement_header.transaction, '') = 'GI'
                AND (
                       COALESCE(movement_header.canceled, FALSE) = TRUE
                    OR COALESCE(movement_header.ref_type, '') = 'DOCUMENT-CANCEL'
                    OR EXISTS (
                        SELECT 1
                        FROM scm_inv_service.inv_header cancel_pair
                        WHERE cancel_pair.company_id = movement_header.company_id
                          AND cancel_pair.status = 1
                          AND cancel_pair.transaction = 'GI'
                          AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                          AND cancel_pair.ref_code = movement_header.code
                    )
                )
              )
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
    */

    @Query(value = ITEM_CONFIGURATION + """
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
                              AND UPPER(COALESCE(item.pricing_method, ''))
                                  = 'MOVING_AVERAGE'
                              AND UPPER(COALESCE(movement_header.trans_type, '')) <> 'GI-RET'
                              AND UPPER(COALESCE(movement_header.transaction, ''))
                                  NOT IN ('SPLIT', 'MERGE', 'TRANSFER')
                         THEN ABS(COALESCE(h.quantity, 0))
                         ELSE 0
                    END
                ) AS exportQty,

                SUM(
                    CASE WHEN h.command = 'DECREASE'
                              AND (
                                   UPPER(COALESCE(item.pricing_method, ''))
                                       <> 'MOVING_AVERAGE'
                                OR UPPER(COALESCE(movement_header.trans_type, '')) = 'GI-RET'
                                OR UPPER(COALESCE(movement_header.transaction, ''))
                                    IN ('SPLIT', 'MERGE', 'TRANSFER')
                              )
                         THEN ABS(COALESCE(h.quantity, 0))
                         ELSE 0
                    END
                ) AS fixedExportQty

            FROM scm_inv_service.item_warehouse_history h
            LEFT JOIN scm_inv_service.inv_header movement_header
                ON movement_header.company_id = h.company_id
               AND movement_header.id = h.inv_header_id
            JOIN md_items item ON item.id = h.item_id
            WHERE h.company_id = :companyId
              AND h.trans_date >= :fromDate
              AND h.trans_date < :toDate
              AND h.status = 1
              AND (movement_header.id IS NULL OR movement_header.status = 1)
              -- GI gốc và phiếu DOCUMENT-CANCEL là một cặp triệt tiêu; không
              -- để chúng biến thành nhập/xuất giả trong báo cáo, kể cả khác tháng.
              AND NOT (
                    COALESCE(movement_header.transaction, '') = 'GI'
                AND (
                       COALESCE(movement_header.canceled, FALSE) = TRUE
                    OR COALESCE(movement_header.ref_type, '') = 'DOCUMENT-CANCEL'
                    OR EXISTS (
                        SELECT 1
                        FROM scm_inv_service.inv_header cancel_pair
                        WHERE cancel_pair.company_id = movement_header.company_id
                          AND cancel_pair.status = 1
                          AND cancel_pair.transaction = 'GI'
                          AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                          AND cancel_pair.ref_code = movement_header.code
                    )
                )
              )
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
            @Param("toDate") Instant toDate,
            @Param("catalog") String catalog
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu lượng/tiền.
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
                            THEN -ABS(CASE
                                WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                                    THEN COALESCE(lh.quantity, 0) * COALESCE(it.standard_cost, item.standard_cost, 0)
                                ELSE COALESCE(lh.total_amount, 0)
                            END)
                        ELSE ABS(CASE
                            WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                                THEN COALESCE(lh.quantity, 0) * COALESCE(it.standard_cost, item.standard_cost, 0)
                            ELSE COALESCE(lh.total_amount, 0)
                        END)
                    END AS amount
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON it.inv_header_id = ih.id
                   AND it.company_id = ih.company_id
                JOIN scm_inv_service.lot_history lh
                    ON lh.inv_transaction_id = it.id
                   AND lh.action = 'GR'
                   AND lh.company_id = ih.company_id
                JOIN scm_inv_service.item item
                    ON item.company_id = it.company_id
                   AND item.id = it.item_id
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
                   AND COALESCE(it.pricing_method, i.pricing_method) = 'MOVING_AVERAGE'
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
                  AND NOT (
                        COALESCE(ih.canceled, FALSE) = TRUE
                     OR COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL'
                     OR EXISTS (
                         SELECT 1
                         FROM scm_inv_service.inv_header cancel_pair
                         WHERE cancel_pair.company_id = ih.company_id
                           AND cancel_pair.status = 1
                           AND cancel_pair.transaction = 'GI'
                           AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                           AND cancel_pair.ref_code = ih.code
                     )
                  )
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate

                UNION ALL

                -- 3. GI không tính bình quân: Standard Cost dùng snapshot xuất;
                -- FIFO/LIFO/FEFO/LOT giữ nguyên giá thực tế của lô.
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
                            THEN -ABS(COALESCE(lt.quantity, 0) * COALESCE(
                                CASE
                                    WHEN COALESCE(it.pricing_method, i.pricing_method) = 'STANDARD_COST'
                                        THEN COALESCE(lt.standard_cost, it.standard_cost, i.standard_cost)
                                    WHEN COALESCE(it.pricing_method, i.pricing_method) = 'MANUAL_SPECIFIC_COST'
                                        THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)
                                    ELSE price.unit_cost
                                END, 0))
                        WHEN lth.command = 'INCREASE'
                            THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(
                                CASE
                                    WHEN COALESCE(it.pricing_method, i.pricing_method) = 'STANDARD_COST'
                                        THEN COALESCE(lt.standard_cost, it.standard_cost, i.standard_cost)
                                    WHEN COALESCE(it.pricing_method, i.pricing_method) = 'MANUAL_SPECIFIC_COST'
                                        THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)
                                    ELSE price.unit_cost
                                END, 0))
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
                   AND COALESCE(it.pricing_method, i.pricing_method) <> 'MOVING_AVERAGE'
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
                  AND NOT (
                        COALESCE(ih.canceled, FALSE) = TRUE
                     OR COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL'
                     OR EXISTS (
                         SELECT 1
                         FROM scm_inv_service.inv_header cancel_pair
                         WHERE cancel_pair.company_id = ih.company_id
                           AND cancel_pair.status = 1
                           AND cancel_pair.transaction = 'GI'
                           AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                           AND cancel_pair.ref_code = ih.code
                     )
                  )
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate

                UNION ALL

                -- 4. Điều chỉnh tăng/giảm; phiếu hủy đảo ngược chiều chứng từ gốc.
                -- STANDARD_COST luôn tăng/giảm theo snapshot cost layer, không trộn giá thực tế.
                SELECT
                    ih.company_id,
                    COALESCE(lt.site_id, it.site_id) AS site_id,
                    COALESCE(lt.warehouse_id, it.warehouse_id) AS warehouse_id,
                    COALESCE(lt.location_id, it.location_id) AS location_id,
                    COALESCE(lt.location_type, it.location_type) AS location_type,
                    it.item_id,
                    COALESCE(lt.unit, it.unit) AS unit,
                    (UPPER(COALESCE(it.pricing_method, item.pricing_method, ''))
                        <> 'MOVING_AVERAGE') AS fixed_export,
                    CASE
                        WHEN (ih.transaction = 'ADJ-IN' AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL')
                          OR (ih.transaction = 'ADJ-OUT' AND COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL')
                            THEN ABS(CASE
                                WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                                    THEN COALESCE(lt.quantity, it.quantity, 0) * COALESCE(
                                        lt.standard_cost, it.standard_cost, item.standard_cost, 0)
                                WHEN COALESCE(it.pricing_method, item.pricing_method) = 'MANUAL_SPECIFIC_COST'
                                    THEN COALESCE(lt.quantity, it.quantity, 0) * COALESCE(
                                        lt.unit_cost_at_time, lt.unit_cost, it.unit_cost, 0)
                                ELSE COALESCE(lt.quantity * lt.unit_cost, it.total_amount, 0)
                            END)
                        WHEN (ih.transaction = 'ADJ-OUT' AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL')
                          OR (ih.transaction = 'ADJ-IN' AND COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL')
                            THEN -ABS(CASE
                                WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                                    THEN COALESCE(lt.quantity, it.quantity, 0) * COALESCE(
                                        lt.standard_cost, it.standard_cost, item.standard_cost, 0)
                                WHEN COALESCE(it.pricing_method, item.pricing_method) = 'MANUAL_SPECIFIC_COST'
                                    THEN COALESCE(lt.quantity, it.quantity, 0) * COALESCE(
                                        lt.unit_cost_at_time, lt.unit_cost, it.unit_cost, 0)
                                ELSE COALESCE(lt.quantity * lt.unit_cost, it.total_amount, 0)
                            END)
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
                -- STANDARD_COST lấy snapshot được kế thừa từ lô nguồn sang lô đích.
                SELECT
                    ih.company_id,
                    lt.site_id,
                    lt.warehouse_id,
                    lt.location_id AS location_id,
                    lt.location_type AS location_type,
                    lt.item_id,
                    lt.unit AS unit,
                    TRUE AS fixed_export,
                    CASE
                        WHEN UPPER(lt.ref_type) = 'SOURCE'
                            THEN -ABS(COALESCE(lt.quantity, 0) * COALESCE(
                                CASE
                                    WHEN item.pricing_method = 'STANDARD_COST'
                                        THEN COALESCE(lt.standard_cost, item.standard_cost)
                                    WHEN item.pricing_method = 'MANUAL_SPECIFIC_COST'
                                        THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)
                                    ELSE lt.unit_cost
                                END, 0))
                        WHEN UPPER(lt.ref_type) = 'TARGET'
                            THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(
                                CASE
                                    WHEN item.pricing_method = 'STANDARD_COST'
                                        THEN COALESCE(lt.standard_cost, item.standard_cost)
                                    WHEN item.pricing_method = 'MANUAL_SPECIFIC_COST'
                                        THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)
                                    ELSE lt.unit_cost
                                END, 0))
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
                  AND ih.transaction = 'TRANSFER'
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate

                UNION ALL

                -- 6. Tách/gộp lô giữ nguyên đúng hệ giá của lô.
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
                            THEN ABS(CASE
                                WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                                    THEN COALESCE(lh.quantity, 0) * COALESCE(
                                        layer.standard_cost, it.standard_cost, item.standard_cost, 0)
                                ELSE COALESCE(lh.total_amount, 0)
                            END)
                        WHEN lh.command = 'DECREASE'
                            THEN -ABS(CASE
                                WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                                    THEN COALESCE(lh.quantity, 0) * COALESCE(
                                        layer.standard_cost, it.standard_cost, item.standard_cost, 0)
                                ELSE COALESCE(lh.total_amount, 0)
                            END)
                        ELSE 0
                    END AS amount
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.lot_history lh
                    ON lh.inv_header_id = ih.id
                   AND lh.company_id = ih.company_id
                   AND lh.action IN ('SPLIT', 'MERGE')
                LEFT JOIN scm_inv_service.inv_transaction it
                    ON it.id = lh.inv_transaction_id
                   AND it.company_id = ih.company_id
                JOIN scm_inv_service.item item
                    ON item.id = lh.item_id
                   AND item.company_id = ih.company_id
                LEFT JOIN LATERAL (
                    SELECT lt1.standard_cost
                    FROM scm_inv_service.lot_transaction lt1
                    JOIN scm_inv_service.inv_header source_header
                      ON source_header.id = lt1.inv_header_id
                     AND source_header.company_id = lt1.company_id
                    WHERE lt1.company_id = ih.company_id
                      AND lt1.lot_id = lh.lot_id
                      AND lt1.standard_cost IS NOT NULL
                      AND lt1.standard_cost > 0
                      AND source_header.status = 1
                    ORDER BY lt1.create_date ASC, lt1.id ASC
                    LIMIT 1
                ) layer ON true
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
    */

    @Query(value = ITEM_CONFIGURATION + """
            , money_movement AS (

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
                            THEN -ABS(CASE
                                WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                                    THEN COALESCE(lh.quantity, 0) * COALESCE(it.standard_cost, item.standard_cost, 0)
                                ELSE COALESCE(lh.total_amount, 0)
                            END)
                        ELSE ABS(CASE
                            WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                                THEN COALESCE(lh.quantity, 0) * COALESCE(it.standard_cost, item.standard_cost, 0)
                            ELSE COALESCE(lh.total_amount, 0)
                        END)
                    END AS amount
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON it.inv_header_id = ih.id
                   AND it.company_id = ih.company_id
                JOIN scm_inv_service.lot_history lh
                    ON lh.inv_transaction_id = it.id
                   AND lh.action = 'GR'
                   AND lh.company_id = ih.company_id
                JOIN md_items item
                    ON item.id = it.item_id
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
                JOIN md_items i
                    ON i.id = it.item_id
                   AND COALESCE(it.pricing_method, i.pricing_method) = 'MOVING_AVERAGE'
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
                  AND NOT (
                        COALESCE(ih.canceled, FALSE) = TRUE
                     OR COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL'
                     OR EXISTS (
                         SELECT 1
                         FROM scm_inv_service.inv_header cancel_pair
                         WHERE cancel_pair.company_id = ih.company_id
                           AND cancel_pair.status = 1
                           AND cancel_pair.transaction = 'GI'
                           AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                           AND cancel_pair.ref_code = ih.code
                     )
                  )
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate

                UNION ALL

                -- 3. GI không tính bình quân: Standard Cost dùng snapshot xuất;
                -- FIFO/LIFO/FEFO/LOT giữ nguyên giá thực tế của lô.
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
                            THEN -ABS(COALESCE(lt.quantity, 0) * COALESCE(
                                CASE
                                    WHEN COALESCE(it.pricing_method, i.pricing_method) = 'STANDARD_COST'
                                        THEN COALESCE(lt.standard_cost, it.standard_cost, i.standard_cost)
                                    WHEN COALESCE(it.pricing_method, i.pricing_method) = 'MANUAL_SPECIFIC_COST'
                                        THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)
                                    ELSE price.unit_cost
                                END, 0))
                        WHEN lth.command = 'INCREASE'
                            THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(
                                CASE
                                    WHEN COALESCE(it.pricing_method, i.pricing_method) = 'STANDARD_COST'
                                        THEN COALESCE(lt.standard_cost, it.standard_cost, i.standard_cost)
                                    WHEN COALESCE(it.pricing_method, i.pricing_method) = 'MANUAL_SPECIFIC_COST'
                                        THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)
                                    ELSE price.unit_cost
                                END, 0))
                        ELSE 0
                    END AS amount
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON it.inv_header_id = ih.id
                   AND it.company_id = ih.company_id
                JOIN scm_inv_service.lot_transaction lt
                    ON lt.inv_transaction_id = it.id
                   AND lt.company_id = ih.company_id
                JOIN md_items i
                    ON i.id = it.item_id
                   AND COALESCE(it.pricing_method, i.pricing_method) <> 'MOVING_AVERAGE'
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
                  AND NOT (
                        COALESCE(ih.canceled, FALSE) = TRUE
                     OR COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL'
                     OR EXISTS (
                         SELECT 1
                         FROM scm_inv_service.inv_header cancel_pair
                         WHERE cancel_pair.company_id = ih.company_id
                           AND cancel_pair.status = 1
                           AND cancel_pair.transaction = 'GI'
                           AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                           AND cancel_pair.ref_code = ih.code
                     )
                  )
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate

                UNION ALL

                -- 4. Điều chỉnh tăng/giảm; phiếu hủy đảo ngược chiều chứng từ gốc.
                -- STANDARD_COST luôn tăng/giảm theo snapshot cost layer, không trộn giá thực tế.
                SELECT
                    ih.company_id,
                    COALESCE(lt.site_id, it.site_id) AS site_id,
                    COALESCE(lt.warehouse_id, it.warehouse_id) AS warehouse_id,
                    COALESCE(lt.location_id, it.location_id) AS location_id,
                    COALESCE(lt.location_type, it.location_type) AS location_type,
                    it.item_id,
                    COALESCE(lt.unit, it.unit) AS unit,
                    (UPPER(COALESCE(it.pricing_method, item.pricing_method, ''))
                        <> 'MOVING_AVERAGE') AS fixed_export,
                    CASE
                        WHEN (ih.transaction = 'ADJ-IN' AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL')
                          OR (ih.transaction = 'ADJ-OUT' AND COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL')
                            THEN ABS(CASE
                                WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                                    THEN COALESCE(lt.quantity, it.quantity, 0) * COALESCE(
                                        lt.standard_cost, it.standard_cost, item.standard_cost, 0)
                                WHEN COALESCE(it.pricing_method, item.pricing_method) = 'MANUAL_SPECIFIC_COST'
                                    THEN COALESCE(lt.quantity, it.quantity, 0) * COALESCE(
                                        lt.unit_cost_at_time, lt.unit_cost, it.unit_cost, 0)
                                ELSE COALESCE(lt.quantity * lt.unit_cost, it.total_amount, 0)
                            END)
                        WHEN (ih.transaction = 'ADJ-OUT' AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL')
                          OR (ih.transaction = 'ADJ-IN' AND COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL')
                            THEN -ABS(CASE
                                WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                                    THEN COALESCE(lt.quantity, it.quantity, 0) * COALESCE(
                                        lt.standard_cost, it.standard_cost, item.standard_cost, 0)
                                WHEN COALESCE(it.pricing_method, item.pricing_method) = 'MANUAL_SPECIFIC_COST'
                                    THEN COALESCE(lt.quantity, it.quantity, 0) * COALESCE(
                                        lt.unit_cost_at_time, lt.unit_cost, it.unit_cost, 0)
                                ELSE COALESCE(lt.quantity * lt.unit_cost, it.total_amount, 0)
                            END)
                        ELSE 0
                    END AS amount
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON it.inv_header_id = ih.id
                   AND it.company_id = ih.company_id
                LEFT JOIN scm_inv_service.lot_transaction lt
                    ON lt.inv_transaction_id = it.id
                   AND lt.company_id = ih.company_id
                JOIN md_items item
                    ON item.id = it.item_id
                WHERE ih.company_id = :companyId
                  AND ih.status = 1
                  AND it.status <> 0
                  AND (lt.id IS NULL OR lt.status <> 0)
                  AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate

                UNION ALL

                -- 5. Điều chuyển: SOURCE giảm, TARGET tăng và phải mang cùng giá trị.
                -- STANDARD_COST lấy snapshot được kế thừa từ lô nguồn sang lô đích.
                SELECT
                    ih.company_id,
                    lt.site_id,
                    lt.warehouse_id,
                    lt.location_id AS location_id,
                    lt.location_type AS location_type,
                    lt.item_id,
                    lt.unit AS unit,
                    TRUE AS fixed_export,
                    CASE
                        WHEN UPPER(lt.ref_type) = 'SOURCE'
                            THEN -ABS(COALESCE(lt.quantity, 0) * COALESCE(
                                CASE
                                    WHEN item.pricing_method = 'STANDARD_COST'
                                        THEN COALESCE(lt.standard_cost, item.standard_cost)
                                    WHEN item.pricing_method = 'MANUAL_SPECIFIC_COST'
                                        THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)
                                    ELSE lt.unit_cost
                                END, 0))
                        WHEN UPPER(lt.ref_type) = 'TARGET'
                            THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(
                                CASE
                                    WHEN item.pricing_method = 'STANDARD_COST'
                                        THEN COALESCE(lt.standard_cost, item.standard_cost)
                                    WHEN item.pricing_method = 'MANUAL_SPECIFIC_COST'
                                        THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)
                                    ELSE lt.unit_cost
                                END, 0))
                        ELSE 0
                    END AS amount
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.lot_transaction lt
                    ON lt.inv_header_id = ih.id
                   AND lt.company_id = ih.company_id
                JOIN md_items item
                    ON item.id = lt.item_id
                WHERE ih.company_id = :companyId
                  AND ih.status = 1
                  AND lt.status <> 0
                  AND ih.transaction = 'TRANSFER'
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate

                UNION ALL

                -- 6. Tách/gộp lô giữ nguyên đúng hệ giá của lô.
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
                            THEN ABS(CASE
                                WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                                    THEN COALESCE(lh.quantity, 0) * COALESCE(
                                        layer.standard_cost, it.standard_cost, item.standard_cost, 0)
                                ELSE COALESCE(lh.total_amount, 0)
                            END)
                        WHEN lh.command = 'DECREASE'
                            THEN -ABS(CASE
                                WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                                    THEN COALESCE(lh.quantity, 0) * COALESCE(
                                        layer.standard_cost, it.standard_cost, item.standard_cost, 0)
                                ELSE COALESCE(lh.total_amount, 0)
                            END)
                        ELSE 0
                    END AS amount
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.lot_history lh
                    ON lh.inv_header_id = ih.id
                   AND lh.company_id = ih.company_id
                   AND lh.action IN ('SPLIT', 'MERGE')
                LEFT JOIN scm_inv_service.inv_transaction it
                    ON it.id = lh.inv_transaction_id
                   AND it.company_id = ih.company_id
                JOIN md_items item
                    ON item.id = lh.item_id
                LEFT JOIN LATERAL (
                    SELECT lt1.standard_cost
                    FROM scm_inv_service.lot_transaction lt1
                    JOIN scm_inv_service.inv_header source_header
                      ON source_header.id = lt1.inv_header_id
                     AND source_header.company_id = lt1.company_id
                    WHERE lt1.company_id = ih.company_id
                      AND lt1.lot_id = lh.lot_id
                      AND lt1.standard_cost IS NOT NULL
                      AND lt1.standard_cost > 0
                      AND source_header.status = 1
                    ORDER BY lt1.create_date ASC, lt1.id ASC
                    LIMIT 1
                ) layer ON true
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
            @Param("toDate") Instant toDate,
            @Param("catalog") String catalog
    );

    @Query("""
            SELECT MAX(s.monthDate)
            FROM WarehouseMonthlySummary s
            WHERE s.companyId = :companyId
              AND s.closed = true
              AND s.monthDate < :beforeDate
            """)
    LocalDate findLatestClosedMonthBefore(
            @Param("companyId") Long companyId,
            @Param("beforeDate") LocalDate beforeDate
    );

    @Query("""
            SELECT s FROM WarehouseMonthlySummary s
            WHERE s.companyId = :companyId
              AND s.monthDate = :monthDate
              AND s.closed = true
              AND (:warehouseIdsEmpty = true OR s.warehouseId IN :warehouseIds)
              AND (:itemIdsEmpty = true OR s.itemId IN :itemIds)
            """)
    List<WarehouseMonthlySummary> findClosingByMonthWithFilters(
            @Param("companyId") Long companyId,
            @Param("monthDate") LocalDate monthDate,
            @Param("warehouseIds") List<Long> warehouseIds,
            @Param("warehouseIdsEmpty") boolean warehouseIdsEmpty,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty
    );

}
