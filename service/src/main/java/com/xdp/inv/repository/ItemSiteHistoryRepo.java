package com.xdp.inv.repository;

import com.xdp.inv.dto.response.AverageCostByFactoryResponse;
import com.xdp.scm_inv.sdk.dto.ItemSiteHistoryDTO;
import com.xdp.inv.model.ItemSiteHistory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Set;

@Repository
public interface ItemSiteHistoryRepo extends BaseRepo<ItemSiteHistory, Long> {

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemSiteHistoryDTO(
                    ish.id, ish.itemSiteId, ish.siteId, ish.itemId, ish.invHeaderId,
                    ish.type, ish.unit, ish.quantity, ish.available, ish.lastCost,
                    ish.averageCost, ish.standardCost, ish.week, ish.action, ish.command, ish.transactionIds, ish.oldData,
                    ish.companyId, ish.createDate, ish.createBy, ish.modifiedDate,
                    ish.updateBy, ish.version, ish.status
                )
            FROM ItemSiteHistory ish
            WHERE ish.companyId   = :companyId
              AND (ish.siteId IN :siteIds)
              AND (ish.itemId IN :itemIds)
              AND (ish.unit IN :units)
              AND ish.status = 1
            """)
    List<ItemSiteHistoryDTO> getItemSiteHistoryDTOsBy(
            @Param("companyId") Long companyId,
            @Param("siteIds") Set<Long> siteIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("units") Set<String> units
    );

    @Query(value = """
        SELECT
            site_name AS "Tên nhà máy",
            warehouse_name AS "Tên kho",
            item_code AS "Mã HHVT",
            item_name AS "Tên HHVT",
            average_cost AS "Giá trung bình",
            create_date AS "Ngày tạo",
            code AS "Mã giao dịch"
        FROM (
            SELECT
                s."name" AS site_name,
                w."name" AS warehouse_name,
                i.code AS item_code,
                i."name" AS item_name,
                ish.average_cost,
                ish.create_date,
                ih.code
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
