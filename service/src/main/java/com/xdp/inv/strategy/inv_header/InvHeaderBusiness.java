package com.xdp.inv.strategy.inv_header;

import com.xdp.inv.dto.LotTransactionDTO;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.model.*;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.util.*;

public class InvHeaderBusiness {

    static final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    public static LotHistory buildLotHistory(LotMaster source, InvHeader invHeader, String command) {
        LotHistory history = MapperUtils.copy(source, new LotHistory());
        history.setId(snowflakeId.nextId());
        history.setLotMasterId(source.getId());
        history.setTransCode(invHeader.getTransCode());
        history.setTransDate(new Date());
        history.setParentId(source.getId());
        history.setParentType(LotMaster.class.getSimpleName());
        history.setTotalAmount(BigDecimal.valueOf(source.getQuantity() * source.getUnitCost()));
        history.setStatus(ApplicationConstants.STATE_ACTIVE);
        history.setAction(invHeader.getTransaction());
        history.setCommand(command);
        return history;
    }

    public static ItemWareHouse buildOrUpdateItemWarehouse(
            String key,
            Map<String, ItemWareHouse> itemWareHouseByMap,
            LotMaster lotMaster
    ) {
        return itemWareHouseByMap.compute(key, (k, existing) -> {
            if (ObjectUtils.isEmpty(existing)) {
                ItemWareHouse itemWareHouse = MapperUtils.copy(lotMaster, new ItemWareHouse());
                itemWareHouse.setId(null);
                itemWareHouse.setVersion(0L);
                itemWareHouse.setStatus(ApplicationConstants.STATE_ACTIVE);
                return itemWareHouse;
            } else {
                existing.setAvailable(existing.getAvailable() +
                        Optional.ofNullable(lotMaster.getAvailable()).orElse(0D));
                return existing;
            }
        });
    }

    public static ItemWareHouse buildOrUpdateItemWarehouseDiff(
            String key,
            Map<String, ItemWareHouse> itemWareHouseByMap,
            LotMaster lotMaster
    ) {
        double currentAvailable = Optional.ofNullable(lotMaster.getAvailable()).orElse(0D);

        return itemWareHouseByMap.compute(key, (k, existing) -> {
            if (ObjectUtils.isEmpty(existing)) {
                ItemWareHouse itemWareHouse = MapperUtils.copy(lotMaster, new ItemWareHouse());
                itemWareHouse.setId(null);
                itemWareHouse.setVersion(0L);
                itemWareHouse.setStatus(ApplicationConstants.STATE_ACTIVE);
                itemWareHouse.setAvailable(-currentAvailable);
                return itemWareHouse;
            } else {
                existing.setAvailable(existing.getAvailable() - currentAvailable);
                return existing;
            }
        });
    }

    // Core logic
    private static ItemSite buildOrUpdateItemSiteBase(
            RequestContext context,
            String key,
            Map<String, ItemSite> itemSiteByMap,
            Map<String, Double> totalAvailableByMap,
            double totalAmount,
            double totalQty,
            Double lastCost
    ) {
        // Xu ly lay hoac tao moi ItemSite
        ItemSite itemSite = itemSiteByMap.get(key);
        if (ObjectUtils.isEmpty(itemSite)) {
            String unit = StringUtils.getPart(key, 0);
            Long itemId = Long.valueOf(Objects.requireNonNull(StringUtils.getPart(key, 1)));
            Long siteId = Long.valueOf(Objects.requireNonNull(StringUtils.getPart(key, 2)));
            itemSite = ItemSite.of(context, siteId, itemId, unit);
        }

        // Update available
        itemSite.setAvailable(totalAvailableByMap.getOrDefault(key, 0D));

        // Tinh gia trung binh
        if (totalQty > 0) {
            double amount = totalAmount / totalQty;
            itemSite.setStandardCost(amount);
            itemSite.setAverageCost(amount);
        }

        // Last cost
        if (lastCost != null) {
            itemSite.setLastCost(lastCost);
        }

        return itemSite;
    }

    public static ItemSite buildOrUpdateItemSiteV1(
            RequestContext context,
            String key,
            Map<String, ItemSite> itemSiteByMap,
            Map<String, Double> totalAvailableByMap,
            Map<String, ItemTransactionResponse> lastTransactionByMap,
            List<ItemTransactionResponse> transactions
    ) {
        double totalAmount = transactions.stream()
                .mapToDouble(r -> r.getQuantity() * r.getUnitCost())
                .sum();
        double totalQty = transactions.stream()
                .mapToDouble(ItemTransactionResponse::getQuantity)
                .sum();

        Double lastCost = Optional.ofNullable(lastTransactionByMap.get(key))
                .map(ItemTransactionResponse::getUnitCost)
                .orElse(null);

        return buildOrUpdateItemSiteBase(context, key, itemSiteByMap, totalAvailableByMap, totalAmount, totalQty, lastCost);
    }

    public static ItemSite buildOrUpdateItemSiteV2(
            RequestContext context,
            String key,
            Map<String, ItemSite> itemSiteByMap,
            Map<String, Double> totalAvailableByMap,
            Map<String, LotTransactionDTO> lastTransactionByMap,
            List<ItemTransactionResponse> transactions
    ) {
        double totalAmount = 0D;
        double totalQty = 0D;

        for (ItemTransactionResponse item : transactions) {
            String itemKey = StringUtils.buildMultiKey(item.getUnit(), item.getItemId(), item.getFromSite());
            LotTransactionDTO lotTransactionDTO = lastTransactionByMap.get(itemKey);
            if (ObjectUtils.isNotEmpty(lotTransactionDTO)) {
                totalAmount += item.getQuantity() * lotTransactionDTO.getUnitCost();
            }
            totalQty += item.getQuantity();
        }

        Double lastCost = Optional.ofNullable(lastTransactionByMap.get(key))
                .map(LotTransactionDTO::getUnitCost)
                .orElse(null);

        return buildOrUpdateItemSiteBase(context, key, itemSiteByMap, totalAvailableByMap, totalAmount, totalQty, lastCost);
    }

    public static ItemSite buildOrUpdateItemSiteV3(
            RequestContext context,
            String key,
            Map<String, ItemSite> itemSiteByMap,
            Map<String, Double> totalAvailableByMap,
            Map<String, LotTransactionDTO> lastTransactionByMap,
            List<LotTransactionDTO> transactions
    ) {
        double totalAmount = transactions.stream()
                .mapToDouble(r -> r.getQuantity() * r.getUnitCost())
                .sum();
        double totalQty = transactions.stream()
                .mapToDouble(LotTransactionDTO::getQuantity)
                .sum();

        Double lastCost = Optional.ofNullable(lastTransactionByMap.get(key))
                .map(LotTransactionDTO::getUnitCost)
                .orElse(null);

        return buildOrUpdateItemSiteBase(context, key, itemSiteByMap, totalAvailableByMap, totalAmount, totalQty, lastCost);
    }

}
