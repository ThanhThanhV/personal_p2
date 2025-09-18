package com.xdp.inv.strategy;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.ItemSite;
import com.xdp.inv.model.ItemWareHouse;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.custom.ItemSiteCustomRepo;
import com.xdp.inv.repository.custom.ItemWarehouseCustomRepo;
import com.xdp.inv.strategy.inv_header.InvHeaderBusiness;
import com.xdp.inv.strategy.inv_header.InvHeaderRecord;
import com.xdp.inv.strategy.inv_header.InvHeaderValidator;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.datasource.DataSourceUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@RequiredArgsConstructor
public abstract class AbstractCalculationStrategy {

    final DataSource dataSource;

    final InvTransactionRepo invTransactionRepo;
    final ItemWarehouseRepo itemWarehouseRepo;
    final ItemSiteRepo itemSiteRepo;
    final ItemWarehouseCustomRepo itemWarehouseCustomRepo;
    final ItemSiteCustomRepo itemSiteCustomRepo;

    @FunctionalInterface
    public interface ItemWarehouseStrategy {
        ItemWareHouse apply(String key, Map<String, ItemWareHouse> map, LotMaster lotMaster);
    }

    protected Map<String, Object> calculateCommon(
            RequestContext context,
            InvHeaderRecord request,
            boolean isThrow,
            ItemWarehouseStrategy itemWarehouseStrategy,
            String transactionType,
            String logName
    ) {
        InvHeader invHeader = request.invHeader();
        List<LotMaster> lotMasters = request.lotMasters();

        Map<String, Object> result = InvHeaderValidator.validate(
                invHeader, lotMasters, transactionType, isThrow
        );

        List<ItemWareHouse> processItemWareHouses = new ArrayList<>();
        Map<String, Double> totalAvailableByMap = new HashMap<>();

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<String> units = new HashSet<>();

        lotMasters.forEach(item -> {
            Optional.ofNullable(item.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(item.getWarehouseId()).ifPresent(warehouseIds::add);
            Optional.ofNullable(item.getItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(item.getUnit()).ifPresent(units::add);
        });

        // Lay danh sach va Map Item tu InvTransaction
        Map<String, List<ItemTransactionResponse>> itemTransactionResponseGroupByMap = new HashMap<>();
        Map<String, ItemTransactionResponse> lastTransactionResponseByMap = new HashMap<>();

        for (ItemTransactionResponse item : invTransactionRepo.getByHeader(context.getCompanyId(), invHeader.getId())) {
            String key = StringUtils.buildMultiKey(item.getUnit(), item.getItemId(), item.getFromSite());

            // Gom group theo key
            itemTransactionResponseGroupByMap
                    .computeIfAbsent(key, k -> new ArrayList<>())
                    .add(item);

            // Cap nhap transaction cuoi cung theo ngay
            lastTransactionResponseByMap.merge(key, item, (oldVal, newVal) -> newVal.getCreateDate().after(oldVal.getCreateDate()) ? newVal : oldVal);
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWareHouse> itemWareHouseByMap = itemWarehouseRepo
                .getItemWareHouseBy(context.getCompanyId(), siteIds, warehouseIds, itemIds, units)
                .stream()
                .collect(Collectors.toMap(
                        iw -> StringUtils.buildMultiKey(iw.getUnit(), iw.getItemId(), iw.getSiteId(), iw.getWarehouseId()),
                        iw -> iw
                ));

        // Lay danh sach va Map ItemSite
        Map<String, ItemSite> itemSiteByMap = itemSiteRepo
                .getItemSiteBy(context.getCompanyId(), siteIds, itemIds, units)
                .stream()
                .collect(Collectors.toMap(
                        is -> StringUtils.buildMultiKey(is.getUnit(), is.getItemId(), is.getSiteId()),
                        is -> is
                ));

        // Xu ly du lieu Tu LotMaster
        lotMasters.forEach(lot -> {
            String key = StringUtils.buildMultiKey(lot.getUnit(), lot.getItemId(), lot.getSiteId(), lot.getWarehouseId());
            ItemWareHouse itemWareHouse = itemWarehouseStrategy.apply(key, itemWareHouseByMap, lot);
            processItemWareHouses.add(itemWareHouse);

            String itemSiteKey = StringUtils.buildMultiKey(lot.getUnit(), lot.getItemId(), lot.getSiteId());
            double newAvailable = Optional.ofNullable(lot.getAvailable()).orElse(0D);
            totalAvailableByMap.merge(itemSiteKey, newAvailable, Double::sum);
        });

        // Xu ly ItemTransaction de tinh gia trung binh
        List<ItemSite> processItemSites = itemTransactionResponseGroupByMap
                .entrySet()
                .stream()
                .map(entry -> InvHeaderBusiness.buildOrUpdateItemSite(
                        context,
                        entry.getKey(),
                        itemSiteByMap,
                        totalAvailableByMap,
                        lastTransactionResponseByMap,
                        entry.getValue(),
                        ItemTransactionResponse::getQuantity,
                        r -> Optional.ofNullable(r.getUnitCost()).orElse(0D)
                ))
                .toList();

        boolean isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        // Batch save
        try (Connection connection = DataSourceUtils.getConnection(dataSource)) {
            connection.setAutoCommit(false);

            CommonUtils.saveBatch(ItemWareHouse.class.getSimpleName(), processItemWareHouses.size(), c -> itemWarehouseCustomRepo.processSaveAll(c, context, processItemWareHouses), connection, context);
            CommonUtils.saveBatch(ItemSite.class.getSimpleName(), processItemSites.size(), c -> itemSiteCustomRepo.processSaveAll(c, context, processItemSites), connection, context);

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.calculateCommon() ---> Catch: {}", logName, e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        }

        return result;
    }

}
