package com.xdp.inv.repository;

import com.xdp.inv.dto.report.projection.WarehouseMonthlyAmountProjection;
import com.xdp.inv.dto.report.projection.WarehouseMonthlyQtyProjection;
import com.xdp.inv.model.WarehouseMonthlySummary;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.stream.Stream;

@Repository
public interface WarehouseMonthlySummaryRepo extends JpaRepository<WarehouseMonthlySummary, Long> {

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

    @Query(value = """
            SELECT
                h.company_id AS companyId,
                h.site_id AS siteId,
                h.site_code AS siteCode,
                h.warehouse_id AS warehouseId,
                h.warehouse_code AS warehouseCode,
                COALESCE(h.location_id, h.warehouse_id) AS locationId,
                COALESCE(h.location_code, h.warehouse_code) AS locationCode,
                COALESCE(MAX(h.location_type), MAX(w.type)) AS locationType,
                h.item_id AS itemId,
                h.item_code AS itemCode,
                MAX(h.unit) AS unit,

                SUM(
                    CASE WHEN h.command = 'INCREASE'
                         THEN ABS(COALESCE(h.quantity, 0))
                         ELSE 0
                    END
                ) AS importQty,

                SUM(
                    CASE WHEN h.command = 'DECREASE'
                         THEN ABS(COALESCE(h.quantity, 0))
                         ELSE 0
                    END
                ) AS exportQty

            FROM scm_inv_service.item_warehouse_history h
            LEFT JOIN scm_inv_service.warehouse w
                ON w.company_id = h.company_id
               AND w.id = COALESCE(h.location_id, h.warehouse_id)
            WHERE h.company_id = :companyId
              AND h.trans_date >= :fromDate
              AND h.trans_date < :toDate
              AND h.status = 1
            GROUP BY
                h.company_id,
                h.site_id,
                h.site_code,
                h.warehouse_id,
                h.warehouse_code,
                COALESCE(h.location_id, h.warehouse_id),
                COALESCE(h.location_code, h.warehouse_code),
                h.item_id,
                h.item_code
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
                    it.site_code,
                    it.warehouse_id,
                    it.warehouse_code,
                    COALESCE(it.location_id, it.warehouse_id) AS location_id,
                    COALESCE(it.location_code, it.warehouse_code) AS location_code,
                    it.location_type AS location_type,
                    it.item_id,
                    it.item_code,
                    it.unit AS unit,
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
                    ON lh.inv_header_id = ih.id
                   AND lh.item_id = it.item_id
                   AND lh.action = 'GR'
                   AND lh.company_id = ih.company_id
                WHERE ih.company_id = :companyId
                  AND ih.status = 1
                  AND ih.transaction = 'GR'
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate

                UNION ALL

                -- 2. GI average
                SELECT
                    ih.company_id,
                    lt.site_id,
                    lt.site_code,
                    lt.warehouse_id,
                    lt.warehouse_code,
                    COALESCE(lt.location_id, lt.warehouse_id) AS location_id,
                    COALESCE(lt.location_code, lt.warehouse_code) AS location_code,
                    lt.location_type AS location_type,
                    it.item_id,
                    it.item_code,
                    lt.unit AS unit,
                    CASE
                        WHEN lth.command = 'DECREASE'
                            THEN -ABS(COALESCE(lt.quantity, 0) * COALESCE(ish.average_cost, 0))
                        WHEN lth.command = 'INCREASE'
                            THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(ish.average_cost, 0))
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
                    ON lth.inv_header_id = ih.id
                   AND lth.item_id = it.item_id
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
                  AND ih.transaction = 'GI'
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate

                UNION ALL

                -- 3. GI non-average
                SELECT
                    ih.company_id,
                    lt.site_id,
                    lt.site_code,
                    lt.warehouse_id,
                    lt.warehouse_code,
                    COALESCE(lt.location_id, lt.warehouse_id) AS location_id,
                    COALESCE(lt.location_code, lt.warehouse_code) AS location_code,
                    lt.location_type AS location_type,
                    it.item_id,
                    it.item_code,
                    lt.unit AS unit,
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
                    ON lth.inv_header_id = ih.id
                   AND lth.item_id = it.item_id
                   AND lth.action = 'GI'
                   AND lth.company_id = ih.company_id
                LEFT JOIN LATERAL (
                    SELECT lh1.unit_cost
                    FROM scm_inv_service.lot_history lh1
                    WHERE lh1.company_id = ih.company_id
                      AND lh1.lot_master_id = lt.lot_id
                      AND lh1.item_id = it.item_id
                    ORDER BY lh1.trans_date DESC
                    LIMIT 1
                ) price ON true
                WHERE ih.company_id = :companyId
                  AND ih.status = 1
                  AND ih.transaction = 'GI'
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate

                UNION ALL

                -- 4. ADJ-IN / ADJ-OUT
                SELECT
                    ih.company_id,
                    COALESCE(lt.site_id, it.site_id) AS site_id,
                    COALESCE(lt.site_code, it.site_code) AS site_code,
                    COALESCE(lt.warehouse_id, it.warehouse_id) AS warehouse_id,
                    COALESCE(lt.warehouse_code, it.warehouse_code) AS warehouse_code,
                    COALESCE(
                        lt.location_id,
                        it.location_id,
                        COALESCE(lt.warehouse_id, it.warehouse_id)
                    ) AS location_id,
                    COALESCE(
                        lt.location_code,
                        it.location_code,
                        COALESCE(lt.warehouse_code, it.warehouse_code)
                    ) AS location_code,
                    COALESCE(lt.location_type, it.location_type) AS location_type,
                    it.item_id,
                    it.item_code,
                    COALESCE(lt.unit, it.unit) AS unit,
                    CASE
                        WHEN ih.transaction = 'ADJ-IN'
                            THEN ABS(COALESCE(it.total_amount, 0))
                        WHEN ih.transaction = 'ADJ-OUT'
                            THEN -ABS(COALESCE(it.total_amount, 0))
                        ELSE 0
                    END AS amount
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON it.inv_header_id = ih.id
                   AND it.company_id = ih.company_id
                LEFT JOIN scm_inv_service.lot_transaction lt
                    ON lt.inv_transaction_id = it.id
                   AND lt.company_id = ih.company_id
                WHERE ih.company_id = :companyId
                  AND ih.status = 1
                  AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate

                UNION ALL

                -- 5. TRN
                SELECT
                    ih.company_id,
                    lt.site_id,
                    lt.site_code,
                    lt.warehouse_id,
                    lt.warehouse_code,
                    COALESCE(lt.location_id, lt.warehouse_id) AS location_id,
                    COALESCE(lt.location_code, lt.warehouse_code) AS location_code,
                    lt.location_type AS location_type,
                    lt.item_id,
                    lt.item_code,
                    lt.unit AS unit,
                    CASE
                        WHEN lt.ref_type = 'source'
                            THEN -ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0))
                        WHEN lt.ref_type = 'target'
                            THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0))
                        ELSE 0
                    END AS amount
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.lot_transaction lt
                    ON lt.inv_header_id = ih.id
                   AND lt.company_id = ih.company_id
                WHERE ih.company_id = :companyId
                  AND ih.status = 1
                  AND ih.transaction = 'TRN'
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate

                UNION ALL

                -- 6. SPLIT / MERGE
                SELECT
                    ih.company_id,
                    lh.site_id,
                    lh.site_code,
                    lh.warehouse_id,
                    lh.warehouse_code,
                    COALESCE(lh.location_id, lh.warehouse_id) AS location_id,
                    COALESCE(lh.location_code, lh.warehouse_code) AS location_code,
                    lh.location_type AS location_type,
                    lh.item_id,
                    lh.item_code,
                    lh.unit AS unit,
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
                  AND ih.trans_date >= :fromDate
                  AND ih.trans_date < :toDate
            )

            SELECT
                mm.company_id AS companyId,
                mm.site_id AS siteId,
                mm.site_code AS siteCode,
                mm.warehouse_id AS warehouseId,
                mm.warehouse_code AS warehouseCode,
                mm.location_id AS locationId,
                mm.location_code AS locationCode,
                mm.item_id AS itemId,
                mm.item_code AS itemCode,

                MAX(mm.unit) AS unit,
                COALESCE(MAX(mm.location_type), MAX(w.type)) AS locationType,

                SUM(
                    CASE WHEN mm.amount > 0
                         THEN mm.amount
                         ELSE 0
                    END
                ) AS importAmount,

                SUM(
                    CASE WHEN mm.amount < 0
                         THEN ABS(mm.amount)
                         ELSE 0
                    END
                ) AS exportAmount

            FROM money_movement mm
            LEFT JOIN scm_inv_service.warehouse w
                ON w.company_id = mm.company_id
               AND w.id = mm.location_id
            GROUP BY
                mm.company_id,
                mm.site_id,
                mm.site_code,
                mm.warehouse_id,
                mm.warehouse_code,
                mm.location_id,
                mm.location_code,
                mm.item_id,
                mm.item_code
            """, nativeQuery = true)
    Stream<WarehouseMonthlyAmountProjection> sumAmountByMonth(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate
    );

}