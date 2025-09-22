package com.xdp.inv.strategy.inv_header;

import com.xdp.inv.dto.*;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.ItemSite;
import com.xdp.inv.model.LotHistory;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.DateUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

public class InvHeaderBusiness {

    static final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    public static LotMaster buildLotMaster(RequestContext context, InvTransactionDTO dto, String lotCode) {
        Date expiredDate = DateUtils.addDays(dto.getTransDate(), dto.getItemShelfLife());
        return LotMaster.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .code(lotCode)
                .transCode(dto.getTransCode())
                .type(dto.getType())
                .invTransactionId(dto.getId())
                .itemCode(dto.getItemCode())
                .itemId(dto.getItemId())
                .receiverDate(dto.getTransDate())
                .siteId(Optional.ofNullable(dto.getFromSite()).orElse(dto.getToSite()))
                .warehouseId(Optional.ofNullable(dto.getFromWarehouse()).orElse(dto.getFromWarehouse()))
                .expiredDate(expiredDate)
                .quantity(dto.getQuantity())
                .available(dto.getQuantity()) // Ban dau available = quantity
                .unit(dto.getUnit())
                .unitCost(dto.getUnitCost())
                .totalAmount(dto.getTotalAmount())
                .build();
    }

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

    public static LotHistory buildLotHistory(LotMaster source, InvHeader invHeader, String command, boolean increase) {
        LotHistory history = MapperUtils.copy(source, new LotHistory());
        history.setId(snowflakeId.nextId());
        history.setLotMasterId(source.getId());
        history.setTransCode(invHeader.getTransCode());
        history.setTransDate(new Date());
        history.setParentId(source.getId());
        history.setParentType(LotMaster.class.getSimpleName());

        // Quantity: Neu giam thi doi dau
        double quantity = source.getQuantity();
        history.setQuantity(increase ? quantity : -quantity);

        // Total amount = quantity * unitCost
        history.setTotalAmount(BigDecimal.valueOf(quantity * source.getUnitCost()));

        history.setStatus(ApplicationConstants.STATE_ACTIVE);
        history.setAction(invHeader.getTransaction());
        history.setCommand(command);
        return history;
    }

    public static ItemWarehouseHistoryDTO buildItemWarehouseHistory(ItemWarehouseDTO dto) {
        ItemWarehouseHistoryDTO history = MapperUtils.copy(dto, new ItemWarehouseHistoryDTO());
        history.setId(null);
        history.setVersion(0L);
        return history;
    }

    private static ItemSiteHistoryDTO buildItemSiteHistory(ItemSiteDTO dto) {
        ItemSiteHistoryDTO history = MapperUtils.copy(dto, new ItemSiteHistoryDTO());
        history.setId(null);
        history.setVersion(0L);
        return history;
    }

    public static ItemWarehouseDTO buildOrUpdateItemWarehouse(
            String key,
            LotMaster lotMaster,
            Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap,
            List<ItemWarehouseHistoryDTO> itemWarehouseHistoryDTOs
    ) {
        return itemWareHouseDTOByMap.compute(key, (k, existing) -> {
            if (ObjectUtils.isEmpty(existing)) {
                // Tao moi ItemWarehouse neu chua co
                ItemWarehouseDTO itemWarehouseDTO = MapperUtils.copy(lotMaster, new ItemWarehouseDTO());
                itemWarehouseDTO.setId(null);
                itemWarehouseDTO.setVersion(0L);
                itemWarehouseDTO.setStatus(ApplicationConstants.STATE_ACTIVE);

                // Sinh history tu ban ghi moi
                itemWarehouseHistoryDTOs.add(buildItemWarehouseHistory(itemWarehouseDTO));

                return itemWarehouseDTO;
            } else {
                // Sinh history truoc khi thay doi du lieu cu
                itemWarehouseHistoryDTOs.add(buildItemWarehouseHistory(existing));

                // Update ton kho
                existing.setAvailable(existing.getAvailable() + Optional.ofNullable(lotMaster.getAvailable()).orElse(0D));
                return existing;
            }
        });
    }

    public static ItemWarehouseDTO buildOrUpdateItemWarehouse(
            String key,
            InvTransactionDTO invTransactionDTO,
            Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap,
            List<ItemWarehouseHistoryDTO> itemWarehouseHistoryDTOs
    ) {
        double currentQuantity = Optional.ofNullable(invTransactionDTO.getQuantity()).orElse(0D);

        return itemWareHouseDTOByMap.compute(key, (k, existing) -> {
            if (ObjectUtils.isEmpty(existing)) {
                // Tao moi ItemWarehouse neu chua co
                ItemWarehouseDTO itemWarehouseDTO = MapperUtils.copy(invTransactionDTO, new ItemWarehouseDTO());
                itemWarehouseDTO.setId(null);
                itemWarehouseDTO.setVersion(0L);
                itemWarehouseDTO.setStatus(ApplicationConstants.STATE_ACTIVE);
                itemWarehouseDTO.setAvailable(-currentQuantity);

                // Sinh history tu ban ghi moi
                itemWarehouseHistoryDTOs.add(buildItemWarehouseHistory(itemWarehouseDTO));
                return itemWarehouseDTO;

            } else {
                // Sinh history truoc khi thay doi du lieu cu
                itemWarehouseHistoryDTOs.add(buildItemWarehouseHistory(existing));

                // Update ton kho
                existing.setAvailable(existing.getAvailable() - currentQuantity);
                return existing;
            }
        });
    }

    public static ItemWarehouseDTO buildOrUpdateItemWarehouseDiff(
            String key,
            LotMaster lotMaster,
            Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap,
            List<ItemWarehouseHistoryDTO> itemWarehouseHistoryDTOs
    ) {
        double currentAvailable = Optional.ofNullable(lotMaster.getAvailable()).orElse(0D);

        return itemWareHouseDTOByMap.compute(key, (k, existing) -> {
            if (ObjectUtils.isEmpty(existing)) {
                // Tao moi ItemWarehouse neu chua co
                ItemWarehouseDTO itemWarehouseDTO = MapperUtils.copy(lotMaster, new ItemWarehouseDTO());
                itemWarehouseDTO.setId(null);
                itemWarehouseDTO.setVersion(0L);
                itemWarehouseDTO.setStatus(ApplicationConstants.STATE_ACTIVE);
                itemWarehouseDTO.setAvailable(-currentAvailable);

                // Sinh history tu ban ghi moi
                itemWarehouseHistoryDTOs.add(buildItemWarehouseHistory(itemWarehouseDTO));
                return itemWarehouseDTO;

            } else {
                // Sinh history truoc khi thay doi du lieu cu
                itemWarehouseHistoryDTOs.add(buildItemWarehouseHistory(existing));

                // Update ton kho
                existing.setAvailable(existing.getAvailable() - currentAvailable);
                return existing;
            }
        });
    }

    public static ItemSiteDTO buildOrUpdateItemSite(
            RequestContext context,
            String itemSiteKey,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            Map<String, Double> totalAvailableByMap,
            Map<String, InvTransactionDTO> lastTransactionByMap,
            List<InvTransactionDTO> transactions,
            List<ItemSiteHistoryDTO> itemSiteHistoryDTOs,
            boolean increase
    ) {
        double totalAmount = transactions.stream()
                .mapToDouble(r -> Objects.requireNonNullElse(r.getQuantity(), 0D)
                        * Objects.requireNonNullElse(r.getUnitCost(), 0D))
                .sum();

        double totalQty = transactions.stream()
                .mapToDouble(r -> Objects.requireNonNullElse(r.getQuantity(), 0D))
                .sum();

        Double lastCost = Optional.ofNullable(lastTransactionByMap.get(itemSiteKey))
                .map(InvTransactionDTO::getUnitCost)
                .orElse(null);

        // Xu ly lay hoac tao moi ItemSite
        ItemSiteDTO itemSiteDTO = itemSiteDTOByMap.get(itemSiteKey);
        if (ObjectUtils.isEmpty(itemSiteDTO)) {
            String unit = StringUtils.getPart(itemSiteKey, 0);
            Long itemId = Long.valueOf(Objects.requireNonNull(StringUtils.getPart(itemSiteKey, 1)));
            Long siteId = Long.valueOf(Objects.requireNonNull(StringUtils.getPart(itemSiteKey, 2)));
            ItemSite itemSite = ItemSite.of(context, siteId, itemId, unit);
            itemSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());

            // Update available
            double totalQtyAvailable = totalAvailableByMap.getOrDefault(itemSiteKey, 0D);
            itemSiteDTO.setAvailable(totalQtyAvailable);
        } else {
            double oldQty = Optional.ofNullable(itemSiteDTO.getAvailable()).orElse(0D);
            double oldAvgCost = Optional.ofNullable(itemSiteDTO.getAverageCost()).orElse(0D);
            double oldAmount = oldQty * oldAvgCost;

            if (increase) {
                totalQty = oldQty + totalQty;
                totalAmount = oldAmount + totalAmount;
            } else {
                totalQty = oldQty - totalQty;
                totalAmount = oldAmount - totalAmount;
            }
            itemSiteDTO.setAvailable(totalQty);
        }

        // Them vao History
        ItemSiteHistoryDTO itemSiteHistoryDTO = MapperUtils.copy(itemSiteDTO, new ItemSiteHistoryDTO());
        itemSiteHistoryDTO.setId(null);
        itemSiteHistoryDTO.setVersion(0L);
        itemSiteHistoryDTO.setNew(true);
        itemSiteHistoryDTOs.add(itemSiteHistoryDTO);

        // Tinh gia trung binh
        if (totalQty > 0) {
            double amount = CommonUtils.round(totalAmount / totalQty);
            itemSiteDTO.setStandardCost(amount);
            itemSiteDTO.setAverageCost(amount);
        }

        // Last cost
        if (ObjectUtils.isNotEmpty(lastCost)) {
            itemSiteDTO.setLastCost(lastCost);
        }

        return itemSiteDTO;
    }

    // Base logic
    private static ItemSiteDTO buildOrUpdateItemSiteBase(
            RequestContext context,
            String key,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            Map<String, Double> totalAvailableByMap,
            double totalAmount,
            double totalQty,
            Double lastCost
    ) {
        // Xu ly lay hoac tao moi ItemSite
        ItemSiteDTO itemSiteDTO = itemSiteDTOByMap.get(key);
        if (ObjectUtils.isEmpty(itemSiteDTO)) {
            String unit = StringUtils.getPart(key, 0);
            Long itemId = Long.valueOf(Objects.requireNonNull(StringUtils.getPart(key, 1)));
            Long siteId = Long.valueOf(Objects.requireNonNull(StringUtils.getPart(key, 2)));
            ItemSite itemSite = ItemSite.of(context, siteId, itemId, unit);
            itemSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());
        }

        // Update available
        itemSiteDTO.setAvailable(totalAvailableByMap.getOrDefault(key, 0D));

        // Tinh gia trung binh
        if (totalQty > 0) {
            double amount = totalAmount / totalQty;
            itemSiteDTO.setStandardCost(amount);
            itemSiteDTO.setAverageCost(amount);
        }

        // Last cost
        if (ObjectUtils.isNotEmpty(lastCost)) {
            itemSiteDTO.setLastCost(lastCost);
        }

        return itemSiteDTO;
    }

    public static ItemSiteDTO buildOrUpdateItemSiteV2(
            RequestContext context,
            String key,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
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

        return buildOrUpdateItemSiteBase(context, key, itemSiteDTOByMap, totalAvailableByMap, totalAmount, totalQty, lastCost);
    }

    public static ItemSiteDTO buildOrUpdateItemSiteV3(
            RequestContext context,
            String key,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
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

        return buildOrUpdateItemSiteBase(context, key, itemSiteDTOByMap, totalAvailableByMap, totalAmount, totalQty, lastCost);
    }

    public static void sortLotMasters(List<LotMaster> lotMasters, String pricingMethod) {
        if ("FIFO".equalsIgnoreCase(pricingMethod)) {
            lotMasters.sort(Comparator.comparing(LotMaster::getCreateDate));
        } else if ("LIFO".equalsIgnoreCase(pricingMethod)) {
            lotMasters.sort(Comparator.comparing(LotMaster::getCreateDate).reversed());
        }
        // AVG thi khong can sort
    }

    public static void processTransactionDTO(
            InvTransactionDTO dto,
            List<LotMaster> lots,
            InvHeader invHeader,
            String itemWarehouseKey,
            List<LotHistory> processLotHistories) {

        double remainQty = Optional.ofNullable(dto.getQuantity()).orElse(0D);

        for (LotMaster lot : lots) {
            if (remainQty <= 0) break;

            double available = Optional.ofNullable(lot.getAvailable()).orElse(0D);
            if (available <= 0) continue;

            double deduct = Math.min(available, remainQty);

            // Giam truoc
            processLotHistories.add(InvHeaderBusiness.buildLotHistory(lot, invHeader,
                    ApplicationConstants.Command.DECREASE.name(), false));

            // Cap nhap Lot
            double newAvailable = available - deduct;
            lot.setAvailable(newAvailable);
            lot.setQuantity(newAvailable);

            remainQty -= deduct;

            // Tang sau
            processLotHistories.add(InvHeaderBusiness.buildLotHistory(lot, invHeader,
                    ApplicationConstants.Command.INCREASE.name(), true));
        }

        if (remainQty > 0) {
            throw new BusinessException("1997", "Không đủ tồn kho cho itemWarehouseKey: " + itemWarehouseKey);
        }
    }

}
