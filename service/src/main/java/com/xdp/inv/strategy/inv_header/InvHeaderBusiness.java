package com.xdp.inv.strategy.inv_header;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.*;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.ToDoubleFunction;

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
                ItemWareHouse iw = MapperUtils.copy(lotMaster, new ItemWareHouse());
                iw.setId(null);
                iw.setVersion(0L);
                iw.setStatus(ApplicationConstants.STATE_ACTIVE);
                return iw;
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
                existing.setAvailable(currentAvailable - existing.getAvailable());
                return existing;
            }
        });
    }

    public static <T> ItemSite buildOrUpdateItemSite(
            RequestContext context,
            String key,
            Map<String, ItemSite> itemSiteByMap,
            Map<String, Double> totalAvailableByMap,
            Map<String, ? extends T> lastTransactionByMap,
            List<T> transactions,
            ToDoubleFunction<T> quantityExtractor,
            ToDoubleFunction<T> unitCostExtractor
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
        double totalAmount = transactions.stream()
                .mapToDouble(r -> unitCostExtractor.applyAsDouble(r) * quantityExtractor.applyAsDouble(r))
                .sum();
        double totalQty = transactions.stream().mapToDouble(quantityExtractor).sum();

        if (totalQty > 0) {
            double amount = totalAmount / totalQty;
            itemSite.setStandardCost(amount);
            itemSite.setAverageCost(amount);
        }

        // Lay gia cuoi cung cua Hang hoa
        T lastTransaction = lastTransactionByMap.get(key);
        if (ObjectUtils.isNotEmpty(lastTransaction)) {
            itemSite.setLastCost(unitCostExtractor.applyAsDouble(lastTransaction));
        }

        return itemSite;
    }

}
