package com.xdp.inv.strategy;

import com.xdp.inv.dto.ItemSiteDTO;
import com.xdp.inv.dto.ItemWarehouseDTO;
import com.xdp.inv.dto.LotTransactionDTO;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.utils.MapperUtils;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;

import javax.sql.DataSource;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@FieldDefaults(level = AccessLevel.PROTECTED)
public abstract class AbstractCalculationStrategy {

    final DataSource dataSource;

    final InvTransactionRepo invTransactionRepo;
    final ItemSiteRepo itemSiteRepo;
    final ItemSiteCustomRepo itemSiteCustomRepo;
    final ItemSiteHistoryCustomRepo itemSiteHistoryCustomRepo;
    final ItemWarehouseRepo itemWarehouseRepo;
    final ItemWarehouseCustomRepo itemWarehouseCustomRepo;
    final ItemWarehouseHistoryCustomRepo itemWarehouseHistoryCustomRepo;
    final LotTransactionRepo lotTransactionRepo;
    final LotTransactionCustomRepo lotTransactionCustomRepo;

    protected AbstractCalculationStrategy(
            DataSource dataSource,
            InvTransactionRepo invTransactionRepo,
            ItemSiteRepo itemSiteRepo,
            ItemSiteCustomRepo itemSiteCustomRepo,
            ItemSiteHistoryCustomRepo itemSiteHistoryCustomRepo,
            ItemWarehouseRepo itemWarehouseRepo,
            ItemWarehouseCustomRepo itemWarehouseCustomRepo,
            ItemWarehouseHistoryCustomRepo itemWarehouseHistoryCustomRepo,
            LotTransactionRepo lotTransactionRepo,
            LotTransactionCustomRepo lotTransactionCustomRepo
    ) {
        this.dataSource = dataSource;
        this.invTransactionRepo = invTransactionRepo;
        this.itemSiteRepo = itemSiteRepo;
        this.itemSiteCustomRepo = itemSiteCustomRepo;
        this.itemSiteHistoryCustomRepo = itemSiteHistoryCustomRepo;
        this.itemWarehouseRepo = itemWarehouseRepo;
        this.itemWarehouseCustomRepo = itemWarehouseCustomRepo;
        this.itemWarehouseHistoryCustomRepo = itemWarehouseHistoryCustomRepo;
        this.lotTransactionRepo = lotTransactionRepo;
        this.lotTransactionCustomRepo = lotTransactionCustomRepo;
    }

    // ================== COMMON UTILS ==================

    protected Map<String, LotTransactionDTO> getLotTransactionByMap(
            RequestContext context,
            Long invHeaderId
    ) {
        return lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), invHeaderId)
                .stream()
                .collect(Collectors.toMap(
                        lt -> StringUtils.buildMultiKey(lt.getUnit(), lt.getItemId(), lt.getSiteId()),
                        lt -> MapperUtils.copy(lt, new LotTransactionDTO()),
                        (oldVal, newVal) -> newVal.getCreateDate().after(oldVal.getCreateDate()) ? newVal : oldVal
                ));
    }

    protected Map<String, ItemWarehouseDTO> getItemWarehouseDTOByMap(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> warehouseIds,
            Set<Long> itemIds,
            Set<String> units
    ) {
        return itemWarehouseRepo
                .getItemWareHouseDTOsBy(context.getCompanyId(), siteIds, warehouseIds, itemIds, units)
                .stream()
                .collect(Collectors.toMap(
                        iw -> StringUtils.buildMultiKey(iw.getUnit(), iw.getItemId(), iw.getSiteId(), iw.getWarehouseId()),
                        iw -> iw
                ));
    }

    protected Map<String, ItemSiteDTO> getItemSiteDTOByMap(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> itemIds,
            Set<String> units
    ) {
        return itemSiteRepo
                .getItemSiteDTOsBy(context.getCompanyId(), siteIds, itemIds, units)
                .stream()
                .collect(Collectors.toMap(
                        is -> StringUtils.buildMultiKey(is.getUnit(), is.getItemId(), is.getSiteId()),
                        is -> is
                ));
    }

}
