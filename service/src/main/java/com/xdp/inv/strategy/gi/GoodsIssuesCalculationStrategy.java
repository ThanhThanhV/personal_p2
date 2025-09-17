package com.xdp.inv.strategy.gi;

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
import com.xdp.inv.strategy.CalculationStrategy;
import com.xdp.inv.strategy.InvHeaderRequest;
import com.xdp.inv.strategy.InvHeaderValidator;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;
import java.util.stream.Collectors;

/**
 * GI - Goods Issues: Xuat hang
 * Khi phe duyet ---> Tinh toan lai So luong hang theo Don vi tinh tren tung Warehouse (ItemWarehouse)
 */
@Component
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class GoodsIssuesCalculationStrategy implements CalculationStrategy<InvHeaderRequest> {

    final DataSource dataSource;

    final InvTransactionRepo invTransactionRepo;
    final ItemWarehouseRepo itemWarehouseRepo;
    final ItemSiteRepo itemSiteRepo;
    final ItemWarehouseCustomRepo itemWarehouseCustomRepo;
    final ItemSiteCustomRepo itemSiteCustomRepo;

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GI.name();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, InvHeaderRequest request, boolean isThrow) {
        InvHeader invHeader = request.invHeader();
        List<LotMaster> lotMasters = request.lotMasters();

        Map<String, Object> result = InvHeaderValidator.validate(invHeader, lotMasters, ApplicationConstants.TransactionType.GI.name(), isThrow);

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
        Map<String, List<ItemTransactionResponse>> itemTransactionResponseGroupByMap = invTransactionRepo
                .getByHeader(context.getCompanyId(), invHeader.getId())
                .stream()
                .collect(Collectors.groupingBy(
                        it -> StringUtils.buildMultiKey(it.getUnit(), it.getItemId(), it.getFromSite())
                ));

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
        lotMasters.forEach(itemLot -> {
            String key = StringUtils.buildMultiKey(
                    itemLot.getUnit(), itemLot.getItemId(), itemLot.getSiteId(), itemLot.getWarehouseId()
            );
            ItemWareHouse itemWareHouse = itemWareHouseByMap.get(key);
            Double currentAvailable = Optional.ofNullable(itemLot.getAvailable()).orElse(0D);

            if (ObjectUtils.isEmpty(itemWareHouse)) {
                itemWareHouse = MapperUtils.copy(itemLot, new ItemWareHouse());
                itemWareHouse.setId(null);
                itemWareHouse.setVersion(0L);
                itemWareHouse.setStatus(ApplicationConstants.STATE_ACTIVE);
                itemWareHouse.setAvailable(-currentAvailable);
            } else {
                itemWareHouse.setAvailable(currentAvailable - itemWareHouse.getAvailable());
            }
            processItemWareHouses.add(itemWareHouse);

            String itemSiteKey = StringUtils.buildMultiKey(
                    itemLot.getUnit(), itemLot.getItemId(), itemLot.getSiteId()
            );
            Double newAvailable = Optional.ofNullable(itemLot.getAvailable()).orElse(0D);
            totalAvailableByMap.merge(itemSiteKey, newAvailable, Double::sum);
        });

        // Xu ly ItemTransaction de tinh gia trung binh
        List<ItemSite> processItemSites = itemTransactionResponseGroupByMap
                .entrySet()
                .stream()
                .map(entry -> {
                    String key = entry.getKey();
                    List<ItemTransactionResponse> list = entry.getValue();

                    ItemSite itemSite = itemSiteByMap.get(key);
                    if (ObjectUtils.isEmpty(itemSite)) {
                        String unit = StringUtils.getPart(key, 0);
                        Long itemId = Long.valueOf(Objects.requireNonNull(StringUtils.getPart(key, 1)));
                        Long siteId = Long.valueOf(Objects.requireNonNull(StringUtils.getPart(key, 2)));
                        itemSite = ItemSite.of(context, siteId, itemId, unit);
                    }

                    itemSite.setAvailable(totalAvailableByMap.getOrDefault(key, 0D));

                    double totalAmount = list.stream()
                            .mapToDouble(r -> Optional.ofNullable(r.getUnitCost()).orElse(0D) * r.getQuantity())
                            .sum();
                    double totalQty = list.stream().mapToDouble(ItemTransactionResponse::getQuantity).sum();

                    if (totalQty > 0) {
                        itemSite.setAverageCost(totalAmount / totalQty);
                    }
                    return itemSite;
                })
                .collect(Collectors.toList());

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
            log.error("---> GoodsIssuesCalculationStrategy.calculate() ---> Catch: {}", e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        }

        return result;
    }

}
