package com.xdp.inv.repository;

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

}
