package com.xdp.inv.repository;

import com.xdp.inv.model.ItemSiteHistory;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.ItemSiteHistoryDTO;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Set;
import java.util.stream.Stream;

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
                    ish.id, ish.itemSiteId, ish.siteId, ish.itemId, ish.invHeaderId,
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
                        ish.id, ish.itemSiteId, ish.siteId, ish.itemId, ish.invHeaderId,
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

}
