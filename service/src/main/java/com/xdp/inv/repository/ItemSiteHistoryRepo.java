package com.xdp.inv.repository;

import com.xdp.inv.model.ItemSiteHistory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import java.time.Instant;

@Repository
public interface ItemSiteHistoryRepo extends BaseRepo<ItemSiteHistory, Long> {

    @Query(value = """
            SELECT DISTINCT ON (ish.item_id, ish.site_id)
                ish.item_id,
                ish.site_id,
                ish.average_cost
            FROM scm_inv_service.item_site_history ish
            JOIN scm_inv_service.inv_header ih
              ON ih.id = ish.inv_header_id
             AND ih.company_id = :companyId
            WHERE ish.company_id = :companyId
              AND ish.status = 1
              AND ih.status = 1
              AND ih.trans_date < :asOf
              AND (:itemIdsEmpty = true OR ish.item_id IN (:itemIds))
              AND (:siteIdsEmpty = true OR ish.site_id IN (:siteIds))
            ORDER BY ish.item_id, ish.site_id, ih.trans_date DESC, ish.create_date DESC, ish.id DESC
            """, nativeQuery = true)
    List<Object[]> findLatestAverageCostsBefore(
            @Param("companyId") Long companyId,
            @Param("asOf") Instant asOf,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty
    );

    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.ItemSiteHistoryDTO(
                    ish.id, ish.itemSiteId, ish.siteId, ish.itemId, site.code, item.code, ish.invHeaderId,
                    ish.type, ish.unit, ish.quantity, ish.available, ish.lastCost,
                    ish.averageCost, ish.standardCost, ish.week, ish.action, ish.command,
                    ish.transactionIds, ish.oldData,
                    ish.companyId, ish.createDate, ish.createBy, ish.modifiedDate,
                    ish.updateBy, ish.version, ish.status
                )
                FROM ItemSiteHistory ish
                JOIN Site site ON site.id = ish.siteId
                JOIN Item item ON item.id = ish.itemId
                WHERE ish.companyId = :cid
                  AND ish.status = 1
                  AND ('#' IN :siteCodes OR site.code IN :siteCodes)
                  AND item.code IN :itemCodes
            """)
    Stream<ItemSiteHistoryDTO> getItemSiteHistoryDTOsBy(
            Long cid,
            Set<String> siteCodes,
            Set<String> itemCodes
    );
     */


    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.ItemSiteHistoryDTO(
                        ish.id, ish.itemSiteId, ish.siteId, ish.itemId, site.code, item.code, ish.invHeaderId,
                        ish.type, ish.unit, ish.quantity, ish.available, ish.lastCost,
                        ish.averageCost, ish.standardCost, ish.week, ish.action, ish.command,
                        ish.transactionIds, ish.oldData,
                        ish.companyId, ish.createDate, ish.createBy, ish.modifiedDate,
                        ish.updateBy, ish.version, ish.status
                )
                FROM ItemSiteHistory ish
                JOIN Site site ON site.id = ish.siteId
                JOIN Item item ON item.id = ish.itemId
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
     */


    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                /* site_name AS "Tên nhà máy", warehouse_name AS "Tên kho", item_code AS "Mã HHVT", item_name AS "Tên HHVT", */
                site_id,
                warehouse_id,
                item_id,
                average_cost    AS "Giá trung bình",
                create_date     AS "Ngày tạo",
                code            AS "Mã giao dịch",
                ref_code        AS "Mã tham chiếu",
                ref_type        AS "Loại tham chiếu"
            FROM (
                SELECT
                    /* s."name" AS site_name, w."name" AS warehouse_name, i.code AS item_code, i."name" AS item_name, */
                    iw.site_id,
                    iw.warehouse_id,
                    ish.item_id,
                    ish.average_cost,
                    ish.create_date,
                    ih.code,
                    ih.ref_code,
                    ih.ref_type
                FROM scm_inv_service.item_site_history ish
                INNER JOIN scm_inv_service.item_warehouse iw
                    ON iw.item_id = ish.item_id AND iw.company_id = :companyId
                /* INNER JOIN scm_inv_service.warehouse w ON iw.warehouse_id = w.id AND w.company_id = :companyId
                INNER JOIN scm_inv_service.site s ON iw.site_id = s.id AND s.company_id = :companyId
                INNER JOIN scm_inv_service.item i ON i.id = ish.item_id AND i.company_id = :companyId */
                INNER JOIN scm_inv_service.inv_header ih
                    ON ih.id = ish.inv_header_id AND ih.company_id = :companyId
                /* INNER JOIN md_service.unit u ON u.code = ish.unit AND u.company_id = :companyId */
                WHERE ish.company_id = :companyId
                /* ORDER BY s."name", w."name", i."name", ish.create_date */
                ORDER BY iw.site_id, iw.warehouse_id, ish.item_id, ish.create_date
            ) AS virtual_table
            """, nativeQuery = true)
    List<Object[]> getItemSiteHistory(@Param("companyId") Long companyId);

}
