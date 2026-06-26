package com.xdp.inv.repository;

import com.xdp.inv.model.ItemSiteHistory;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.ItemSiteHistoryDTO;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface ItemSiteHistoryRepo extends BaseRepo<ItemSiteHistory, Long> {

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemSiteHistoryDTO(
                    ish.id, ish.itemSiteId, ish.siteId, ish.siteCode, ish.itemId, ish.itemCode, ish.invHeaderId,
                    ish.type, ish.unit, ish.quantity, ish.available, ish.lastCost,
                    ish.averageCost, ish.standardCost, ish.week, ish.action, ish.command, ish.transactionIds, ish.oldData,
                    ish.companyId, ish.createDate, ish.createBy, ish.modifiedDate,
                    ish.updateBy, ish.version, ish.status
            )
            FROM ItemSiteHistory ish
            WHERE ish.companyId = :cid
              AND (ish.siteId IN :siteIds)
              AND (ish.itemId IN :itemIds)
              AND (ish.unit IN :units)
              AND ish.status = 1
            """)
    Stream<ItemSiteHistoryDTO> getItemSiteHistoryDTOsBy(
            @Param("cid") Long cid,
            @Param("siteIds") Set<Long> siteIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("units") Set<String> units
    );

    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.ItemSiteHistoryDTO(
                    ish.id, ish.itemSiteId, ish.siteId, ish.siteCode, ish.itemId, ish.itemCode, ish.invHeaderId,
                    ish.type, ish.unit, ish.quantity, ish.available, ish.lastCost,
                    ish.averageCost, ish.standardCost, ish.week, ish.action, ish.command,
                    ish.transactionIds, ish.oldData,
                    ish.companyId, ish.createDate, ish.createBy, ish.modifiedDate,
                    ish.updateBy, ish.version, ish.status
                )
                FROM ItemSiteHistory ish
                WHERE ish.companyId = :cid
                  AND ish.status = 1
                  AND (-1 IN :siteIds OR ish.siteId IN :siteIds)
                  AND ish.itemId IN :itemIds
            """)
    Stream<ItemSiteHistoryDTO> getItemSiteHistoryDTOsBy(
            Long cid,
            Set<Long> siteIds,
            Set<Long> itemIds
    );

    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.ItemSiteHistoryDTO(
                        ish.id, ish.itemSiteId, ish.siteId, ish.siteCode, ish.itemId, ish.itemCode, ish.invHeaderId,
                        ish.type, ish.unit, ish.quantity, ish.available, ish.lastCost,
                        ish.averageCost, ish.standardCost, ish.week, ish.action, ish.command,
                        ish.transactionIds, ish.oldData,
                        ish.companyId, ish.createDate, ish.createBy, ish.modifiedDate,
                        ish.updateBy, ish.version, ish.status
                )
                FROM ItemSiteHistory ish
                WHERE ish.companyId = :cid
                  AND ish.status = 1
                  AND ish.invHeaderId IN (
                        SELECT h2.id
                        FROM InvHeader h2
                        WHERE h2.companyId = :cid
                          AND h2.code IN (
                                SELECT h1.refCode
                                FROM InvHeader h1
                                WHERE h1.companyId = :cid
                                  AND h1.id IN :headerIds
                          )
                  )
            """)
    Stream<ItemSiteHistoryDTO> getItemSiteHistoryDTOsBy(
            @Param("cid") Long cid,
            @Param("headerIds") Set<Long> headerIds
    );

    @Query(value = """
            SELECT
                site_name       AS "Tên nhà máy",
                warehouse_name  AS "Tên kho",
                item_code       AS "Mã HHVT",
                item_name       AS "Tên HHVT",
                average_cost    AS "Giá trung bình",
                create_date     AS "Ngày tạo",
                code            AS "Mã giao dịch",
                ref_code        AS "Mã tham chiếu",
                ref_type        AS "Loại tham chiếu"
            FROM (
                SELECT
                    s."name" AS site_name,
                    w."name" AS warehouse_name,
                    i.code AS item_code,
                    i."name" AS item_name,
                    ish.average_cost,
                    ish.create_date,
                    ih.code,
                    ih.ref_code,
                    ih.ref_type
                FROM scm_inv_service.item_site_history ish
                INNER JOIN scm_inv_service.item_warehouse iw
                    ON iw.item_id = ish.item_id AND iw.company_id = :companyId
                INNER JOIN scm_inv_service.warehouse w
                    ON iw.warehouse_id = w.id AND w.company_id = :companyId
                INNER JOIN scm_inv_service.site s
                    ON iw.site_id = s.id AND s.company_id = :companyId
                INNER JOIN scm_inv_service.item i
                    ON i.id = ish.item_id AND i.company_id = :companyId
                INNER JOIN scm_inv_service.inv_header ih
                    ON ih.id = ish.inv_header_id AND ih.company_id = :companyId
                INNER JOIN md_service.unit u
                    ON u.code = ish.unit AND u.company_id = :companyId
                WHERE ish.company_id = :companyId
                ORDER BY s."name", w."name", i."name", ish.create_date
            ) AS virtual_table
            """, nativeQuery = true)
    List<Object[]> getItemSiteHistory(@Param("companyId") Long companyId);

}
