package com.xdp.inv.repository;

import com.xdp.inv.model.WarehouseSummary;
import com.xdp.scm_inv.sdk.dto.response.WarehouseSummaryResponse;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface WarehouseSummaryRepo extends JpaRepository<WarehouseSummary, Long> {
    Optional<WarehouseSummary> findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndMonth(Long companyId, Long siteId, Long warehouseId, Long itemId, String month);

    List<WarehouseSummary> findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndMonthIn(Long companyId, Long siteId, Long warehouseId, Long itemId, Set<String> months);

    @Query("""
               SELECT ws
                 FROM WarehouseSummary ws
                  WHERE ws.companyId = :companyId
                   AND (ws.siteId IN :siteIds)
                   AND (ws.warehouseId IN :warehouseIds)
                   AND (ws.itemId IN :itemIds)
                   AND (ws.month IN :months)
            """)
    List<WarehouseSummary> getByIn(@Param("companyId") Long companyId,
                                   @Param("siteIds") Set<Long> siteIds,
                                   @Param("warehouseIds") Set<Long> warehouseIds,
                                   @Param("itemIds") Set<Long> itemIds,
                                   @Param("months") List<String> months);


    @Query(
            value = """
                    SELECT
                        ws.site_id                              AS siteId,
                        s.code                                  AS siteCode,
                        s.name                                  AS siteName,
                        ws.item_id                              AS itemId,
                        i.code                                  AS itemCode,
                        i.name                                  AS itemName,
                        ws.unit                                 AS unit,
                        ws.month                                AS month,
                        COALESCE(SUM(ws.quantity), 0)           AS quantity,
                        COALESCE(SUM(ws.import_quantity), 0)    AS importQuantity,
                        COALESCE(SUM(ws.export_quantity), 0)    AS exportQuantity,
                        COALESCE(SUM(ws.initial_quantity), 0)   AS initialQuantity
                    FROM scm_inv_service.warehouse_summary ws
                    INNER JOIN scm_inv_service.site s
                        ON s.id = ws.site_id
                    INNER JOIN scm_inv_service.item i
                        ON i.id = ws.item_id
                    WHERE ws.company_id = :cid
                        AND (-1 = :siteId OR ws.site_id = :siteId)
                        AND (
                              CAST(:fromDate AS DATE) IS NULL
                              OR to_date(ws.month, 'MM-YYYY') >= date_trunc('month', CAST(:fromDate AS DATE))
                            )
                        AND (
                              CAST(:toDate AS DATE) IS NULL
                              OR to_date(ws.month, 'MM-YYYY') <= date_trunc('month', CAST(:toDate AS DATE))
                            )
                    GROUP BY
                        ws.site_id, s.code, s.name,
                        ws.item_id, i.code, i.name,
                        ws.unit, ws.month
                    ORDER BY
                        s.name ASC,
                        to_date(ws.month, 'MM-YYYY') ASC
                    """,
            nativeQuery = true
    )
    Stream<WarehouseSummaryResponse> getWarehouseSummaryBySiteAndMonth(
            @Param("cid") Long cid,
            @Param("siteId") Long siteId,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate
    );

}
