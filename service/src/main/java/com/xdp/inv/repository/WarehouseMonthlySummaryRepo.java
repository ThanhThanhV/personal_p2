package com.xdp.inv.repository;

import com.xdp.inv.dto.report.projection.WarehouseMonthlyAmountProjection;
import com.xdp.inv.dto.report.projection.WarehouseMonthlyQtyProjection;
import com.xdp.inv.model.WarehouseMonthlySummary;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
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
            """)
    Stream<WarehouseMonthlySummary> findCurrentByCompanyIdAndMonthDate(
            @Param("companyId") Long companyId,
            @Param("monthDate") LocalDate monthDate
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

    @Query(value = """
            WITH quantity_movement AS (
                -- GR, GI, ADJ, TRN và các dòng đảo khi hủy chứng từ.
                SELECT
                    history.company_id,
                    history.site_id,
                    history.warehouse_id,
                    history.location_id,
                    history.location_type,
                    history.item_id,
                    history.unit,
                    history.command,
                    ABS(COALESCE(history.quantity, 0)) AS quantity
                FROM scm_inv_service.item_warehouse_history history
                WHERE history.company_id = :companyId
                  AND history.status = 1
                  AND history.trans_date >= :fromDate
                  AND history.trans_date < :toDate
                  AND history.command IN ('INCREASE', 'DECREASE')
                  AND COALESCE(history.action, '') NOT IN ('SPLIT', 'MERGE')

                UNION ALL

                -- Tách/gộp không đi qua item_warehouse_history nhưng có thể đổi location.
                SELECT
                    history.company_id,
                    history.site_id,
                    history.warehouse_id,
                    history.location_id,
                    history.location_type,
                    history.item_id,
                    history.unit,
                    history.command,
                    ABS(COALESCE(history.quantity, 0)) AS quantity
                FROM scm_inv_service.lot_history history
                WHERE history.company_id = :companyId
                  AND history.status = 1
                  AND history.trans_date >= :fromDate
                  AND history.trans_date < :toDate
                  AND history.action IN ('SPLIT', 'MERGE')
                  AND history.command IN ('INCREASE', 'DECREASE')
            )
            SELECT
                movement.company_id AS companyId,
                movement.site_id AS siteId,
                site.code AS siteCode,
                movement.warehouse_id AS warehouseId,
                warehouse.code AS warehouseCode,
                movement.location_id AS locationId,
                location.code AS locationCode,
                COALESCE(
                    MAX(movement.location_type),
                    CASE WHEN movement.location_id IS NULL
                         THEN MAX(warehouse.type)
                         ELSE MAX(location.type)
                    END
                ) AS locationType,
                movement.item_id AS itemId,
                item.code AS itemCode,
                MAX(movement.unit) AS unit,
                SUM(CASE WHEN movement.command = 'INCREASE' THEN movement.quantity ELSE 0 END) AS importQty,
                SUM(CASE WHEN movement.command = 'DECREASE' THEN movement.quantity ELSE 0 END) AS exportQty
            FROM quantity_movement movement
            JOIN scm_inv_service.site site
              ON site.id = movement.site_id
             AND site.company_id = movement.company_id
            JOIN scm_inv_service.warehouse warehouse
              ON warehouse.id = movement.warehouse_id
             AND warehouse.company_id = movement.company_id
             AND warehouse.site_id = movement.site_id
            JOIN scm_inv_service.item item
              ON item.id = movement.item_id
             AND item.company_id = movement.company_id
            LEFT JOIN scm_inv_service.warehouse_location location
              ON location.id = movement.location_id
             AND location.company_id = movement.company_id
             AND location.warehouse_id = movement.warehouse_id
            GROUP BY
                movement.company_id,
                movement.site_id,
                site.code,
                movement.warehouse_id,
                warehouse.code,
                movement.location_id,
                location.code,
                movement.item_id,
                item.code
            """, nativeQuery = true)
    Stream<WarehouseMonthlyQtyProjection> sumQtyByMonth(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate
    );

    @Query(value = """
            WITH amount_movement AS (
                -- GR: lot_history giữ đúng giá nhập và cả command đảo khi hủy.
                SELECT
                    history.company_id,
                    history.site_id,
                    history.warehouse_id,
                    history.location_id,
                    history.location_type,
                    history.item_id,
                    history.unit,
                    history.command,
                    ABS(COALESCE(history.total_amount, 0)) AS amount
                FROM scm_inv_service.lot_history history
                JOIN scm_inv_service.inv_header header
                  ON header.id = history.inv_header_id
                 AND header.company_id = history.company_id
                 AND header.status = 1
                WHERE history.company_id = :companyId
                  AND history.status = 1
                  AND history.trans_date >= :fromDate
                  AND history.trans_date < :toDate
                  AND history.action = 'GR'
                  AND history.command IN ('INCREASE', 'DECREASE')

                UNION ALL

                -- GI: handler đã gán unit_cost thực tế (AVERAGE/FIFO/LIFO/FEFO/LOT) vào lot_transaction.
                SELECT
                    history.company_id,
                    history.site_id,
                    history.warehouse_id,
                    history.location_id,
                    history.location_type,
                    history.item_id,
                    COALESCE(lot_tx.unit, history.unit) AS unit,
                    history.command,
                    ABS(COALESCE(history.quantity, 0) * COALESCE(lot_tx.unit_cost, history.unit_cost, 0)) AS amount
                FROM scm_inv_service.lot_history history
                JOIN scm_inv_service.inv_header header
                  ON header.id = history.inv_header_id
                 AND header.company_id = history.company_id
                 AND header.status = 1
                LEFT JOIN LATERAL (
                    SELECT candidate.unit, candidate.unit_cost
                    FROM scm_inv_service.lot_transaction candidate
                    WHERE candidate.company_id = history.company_id
                      AND candidate.inv_header_id = history.inv_header_id
                      AND candidate.item_id = history.item_id
                      AND candidate.lot_id = history.lot_id
                      AND candidate.site_id = history.site_id
                      AND candidate.warehouse_id = history.warehouse_id
                      AND candidate.location_id IS NOT DISTINCT FROM history.location_id
                      AND ABS(COALESCE(candidate.quantity, 0)) = ABS(COALESCE(history.quantity, 0))
                    ORDER BY
                        CASE WHEN candidate.inv_transaction_id = history.inv_transaction_id THEN 0 ELSE 1 END,
                        candidate.id DESC
                    LIMIT 1
                ) lot_tx ON TRUE
                WHERE history.company_id = :companyId
                  AND history.status = 1
                  AND history.trans_date >= :fromDate
                  AND history.trans_date < :toDate
                  AND history.action = 'GI'
                  AND history.command IN ('INCREASE', 'DECREASE')

                UNION ALL

                -- Điều chỉnh tăng/giảm, bao gồm kiểm kê và dòng đảo.
                SELECT
                    history.company_id,
                    history.site_id,
                    history.warehouse_id,
                    history.location_id,
                    history.location_type,
                    history.item_id,
                    COALESCE(lot_tx.unit, history.unit) AS unit,
                    history.command,
                    ABS(COALESCE(history.quantity, 0) * COALESCE(lot_tx.unit_cost, history.unit_cost, 0)) AS amount
                FROM scm_inv_service.lot_history history
                JOIN scm_inv_service.inv_header header
                  ON header.id = history.inv_header_id
                 AND header.company_id = history.company_id
                 AND header.status = 1
                LEFT JOIN LATERAL (
                    SELECT candidate.unit, candidate.unit_cost
                    FROM scm_inv_service.lot_transaction candidate
                    WHERE candidate.company_id = history.company_id
                      AND candidate.inv_transaction_id = history.inv_transaction_id
                      AND candidate.lot_id = history.lot_id
                      AND candidate.site_id = history.site_id
                      AND candidate.warehouse_id = history.warehouse_id
                      AND candidate.location_id IS NOT DISTINCT FROM history.location_id
                      AND ABS(COALESCE(candidate.quantity, 0)) = ABS(COALESCE(history.quantity, 0))
                    ORDER BY candidate.id DESC
                    LIMIT 1
                ) lot_tx ON TRUE
                WHERE history.company_id = :companyId
                  AND history.status = 1
                  AND history.trans_date >= :fromDate
                  AND history.trans_date < :toDate
                  AND history.action IN ('ADJ-IN', 'ADJ-OUT')
                  AND history.command IN ('INCREASE', 'DECREASE')

                UNION ALL

                -- Điều chuyển: giá đi và đến được giữ theo từng lot_transaction.
                SELECT
                    header.company_id,
                    lot_tx.site_id,
                    lot_tx.warehouse_id,
                    lot_tx.location_id,
                    lot_tx.location_type,
                    lot_tx.item_id,
                    lot_tx.unit,
                    CASE WHEN LOWER(lot_tx.ref_type) = 'source' THEN 'DECREASE' ELSE 'INCREASE' END AS command,
                    ABS(COALESCE(lot_tx.quantity, 0) * COALESCE(lot_tx.unit_cost, 0)) AS amount
                FROM scm_inv_service.inv_header header
                JOIN scm_inv_service.lot_transaction lot_tx
                  ON lot_tx.inv_header_id = header.id
                 AND lot_tx.company_id = header.company_id
                WHERE header.company_id = :companyId
                  AND header.status = 1
                  AND header.transaction = 'TRN'
                  AND header.trans_date >= :fromDate
                  AND header.trans_date < :toDate
                  AND LOWER(COALESCE(lot_tx.ref_type, '')) IN ('source', 'target')

                UNION ALL

                -- Tách/gộp dùng ngày thao tác thực tế trên lot_history, không dùng ngày header nhập lô.
                SELECT
                    history.company_id,
                    history.site_id,
                    history.warehouse_id,
                    history.location_id,
                    history.location_type,
                    history.item_id,
                    history.unit,
                    history.command,
                    ABS(COALESCE(history.total_amount, 0)) AS amount
                FROM scm_inv_service.lot_history history
                WHERE history.company_id = :companyId
                  AND history.status = 1
                  AND history.trans_date >= :fromDate
                  AND history.trans_date < :toDate
                  AND history.action IN ('SPLIT', 'MERGE')
                  AND history.command IN ('INCREASE', 'DECREASE')
            )
            SELECT
                movement.company_id AS companyId,
                movement.site_id AS siteId,
                site.code AS siteCode,
                movement.warehouse_id AS warehouseId,
                warehouse.code AS warehouseCode,
                movement.location_id AS locationId,
                location.code AS locationCode,
                COALESCE(
                    MAX(movement.location_type),
                    CASE WHEN movement.location_id IS NULL
                         THEN MAX(warehouse.type)
                         ELSE MAX(location.type)
                    END
                ) AS locationType,
                movement.item_id AS itemId,
                item.code AS itemCode,
                MAX(movement.unit) AS unit,
                SUM(CASE WHEN movement.command = 'INCREASE' THEN movement.amount ELSE 0 END) AS importAmount,
                SUM(CASE WHEN movement.command = 'DECREASE' THEN movement.amount ELSE 0 END) AS exportAmount
            FROM amount_movement movement
            JOIN scm_inv_service.site site
              ON site.id = movement.site_id
             AND site.company_id = movement.company_id
            JOIN scm_inv_service.warehouse warehouse
              ON warehouse.id = movement.warehouse_id
             AND warehouse.company_id = movement.company_id
             AND warehouse.site_id = movement.site_id
            JOIN scm_inv_service.item item
              ON item.id = movement.item_id
             AND item.company_id = movement.company_id
            LEFT JOIN scm_inv_service.warehouse_location location
              ON location.id = movement.location_id
             AND location.company_id = movement.company_id
             AND location.warehouse_id = movement.warehouse_id
            GROUP BY
                movement.company_id,
                movement.site_id,
                site.code,
                movement.warehouse_id,
                warehouse.code,
                movement.location_id,
                location.code,
                movement.item_id,
                item.code
            """, nativeQuery = true)
    Stream<WarehouseMonthlyAmountProjection> sumAmountByMonth(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate
    );
}
