package com.xdp.inv.handler.sync_calculation.common;

import com.xdp.inv.model.ItemSite;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.DateUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.*;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;

public class CalculationBusiness {

    static final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    public static LotMasterDTO buildLotMasterDTO(InvTransactionDTO dto, String lotCode) {
        Date expiredDate = DateUtils.addDays(dto.getTransDate(), dto.getShelfLife());
        return LotMasterDTO.builder()
                .id(SnowflakeId.getInstance().nextId())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .index(0L)
                .code(lotCode)
                .transCode(dto.getTransCode())
                .type(dto.getType())
                .invTransactionId(dto.getId())
                .itemCode(dto.getItemCode())
                .itemId(dto.getItemId())
                .receiverDate(dto.getTransDate())
                .siteId(dto.getSiteId())
                .warehouseId(dto.getWarehouseId())
                .expiredDate(expiredDate)
                .locationId(dto.getLocationId())
                .locationCode(dto.getLocationCode())
                .quantity(dto.getQuantity())
                .available(dto.getQuantity()) // Ban dau available = quantity
                .unit(dto.getUnit())
                .unitCost(dto.getUnitCost())
                .totalAmount(dto.getTotalAmount())
                .isNew(true)
                .build();
    }

    public static LotHistoryDTO buildLotHistory(LotMasterDTO lotMasterDTO, InvHeaderDTO invHeaderDTO, String command, boolean increase) {
        LotHistoryDTO historyDTO = MapperUtils.copy(lotMasterDTO, new LotHistoryDTO());
        historyDTO.setId(snowflakeId.nextId());
        historyDTO.setLotMasterId(lotMasterDTO.getId());
        historyDTO.setParentId(lotMasterDTO.getId());
        historyDTO.setParentType(LotMaster.class.getSimpleName());
        historyDTO.setTransCode(invHeaderDTO.getTransCode());
        historyDTO.setTransDate(new Date());
        historyDTO.setNew(true);

        // Giao dich Xuat thi khong can update don gia
        boolean ignoreUnitCost = invHeaderDTO.getTransaction().equalsIgnoreCase(ApplicationConstants.TransactionType.GI.name());

        if (ObjectUtils.isEmpty(historyDTO.getUnitCost())) {
            double unitCost = CommonUtils.round(
                    Optional.ofNullable(lotMasterDTO.getTotalAmount())
                            .map(BigDecimal::doubleValue)
                            .orElse(0D)
                            / Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(1D)
            );
            lotMasterDTO.setUnitCost(!ignoreUnitCost ? unitCost : lotMasterDTO.getUnitCost());
            historyDTO.setUnitCost(unitCost);
        }

        // Quantity: Neu giam thi doi dau
        double available = lotMasterDTO.getAvailable();
        historyDTO.setQuantity(increase ? available : -available);

        // Total amount = available * unitCost
        historyDTO.setTotalAmount(BigDecimal.valueOf(historyDTO.getQuantity() * lotMasterDTO.getUnitCost()));

        historyDTO.setStatus(ApplicationConstants.STATE_ACTIVE);
        historyDTO.setAction(invHeaderDTO.getTransaction());
        historyDTO.setCommand(command);
        return historyDTO;
    }

    public static ItemWarehouseHistoryDTO buildItemWarehouseHistory(ItemWarehouseDTO dto) {
        ItemWarehouseHistoryDTO history = MapperUtils.copy(dto, new ItemWarehouseHistoryDTO());
        history.setId(null);
        history.setVersion(0L);
        history.setNew(true);
        return history;
    }

    public static ItemWarehouseHistoryDTO buildItemWarehouseHistory(ItemWarehouseDTO dto, boolean beforeChange) {
        ItemWarehouseHistoryDTO history = MapperUtils.copy(dto, new ItemWarehouseHistoryDTO());

        if (beforeChange) {
            history.setAvailable(-history.getAvailable());
            history.setAllocated(-history.getAllocated());
            history.setOnHand(-history.getOnHand());
        }

        history.setId(null);
        history.setVersion(0L);
        history.setNew(true);
        return history;
    }

    private static ItemSiteHistoryDTO buildItemSiteHistory(ItemSiteDTO dto) {
        ItemSiteHistoryDTO history = MapperUtils.copy(dto, new ItemSiteHistoryDTO());
        history.setId(null);
        history.setVersion(0L);
        history.setNew(true);
        return history;
    }

    public static ItemWarehouseDTO buildOrUpdateItemWarehouse(
            String key,
            LotMasterDTO lotMasterDTO,
            Double quantity, // null = thi dung lotMasterDTO.getAvailable()
            Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap,
            List<ItemWarehouseHistoryDTO> itemWarehouseHistoryDTOs,
            boolean increase // Tang
    ) {
        double qty = Optional.ofNullable(quantity)
                .orElse(Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(0D));

        double operand = qty * (increase ? 1 : -1);

        return itemWareHouseDTOByMap.compute(key, (k, existing) -> {
            if (ObjectUtils.isEmpty(existing)) {
                // Tao moi
                ItemWarehouseDTO dto = MapperUtils.copy(lotMasterDTO, new ItemWarehouseDTO());
                dto.setId(null);
                dto.setVersion(0L);
                dto.setAllocated(0D);
                dto.setStatus(ApplicationConstants.STATE_ACTIVE);

                dto.setAvailable(operand);
                dto.setOnHand(operand);

                itemWarehouseHistoryDTOs.add(buildItemWarehouseHistory(dto));
                return dto;
            } else {
                // History truoc update
                ItemWarehouseHistoryDTO oldHistory = buildItemWarehouseHistory(existing);
                oldHistory.setAvailable(-oldHistory.getAvailable());
                itemWarehouseHistoryDTOs.add(oldHistory);

                // Update
                double oldOnHand = Optional.ofNullable(existing.getOnHand()).orElse(0D);
                double oldAllocated = Optional.ofNullable(existing.getAllocated()).orElse(0D);

                double newOnHand = oldOnHand + operand;
                double newAvailable = newOnHand - oldAllocated;

                existing.setOnHand(newOnHand);
                existing.setAvailable(newAvailable);

                itemWarehouseHistoryDTOs.add(buildItemWarehouseHistory(existing));

                return existing;
            }
        });
    }

    public static ItemWarehouseDTO buildOrUpdateItemWarehouse(
            String key,
            LotMasterDTO lotMasterDTO,
            Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap,
            List<ItemWarehouseHistoryDTO> itemWarehouseHistoryDTOs,
            boolean isDiff // true = Diff (tru), false = Add (cong)
    ) {
        double currentAvailable = Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(0D);

        return itemWareHouseDTOByMap.compute(key, (k, existing) -> {
            if (ObjectUtils.isEmpty(existing)) {
                // Tao moi ItemWarehouse
                ItemWarehouseDTO itemWarehouseDTO = MapperUtils.copy(lotMasterDTO, new ItemWarehouseDTO());
                itemWarehouseDTO.setId(null);
                itemWarehouseDTO.setVersion(0L);
                itemWarehouseDTO.setAllocated(0D);
                itemWarehouseDTO.setStatus(ApplicationConstants.STATE_ACTIVE);

                // Set ton kho ban dau
                itemWarehouseDTO.setAvailable(isDiff ? -currentAvailable : currentAvailable);
                itemWarehouseDTO.setOnHand(itemWarehouseDTO.getAvailable());

                // Sinh history tu ban ghi moi
                itemWarehouseHistoryDTOs.add(buildItemWarehouseHistory(itemWarehouseDTO));
                return itemWarehouseDTO;
            } else {
                // Sinh history truoc khi thay doi du lieu cu
                ItemWarehouseHistoryDTO historyOld = buildItemWarehouseHistory(existing);
                historyOld.setAvailable(-historyOld.getAvailable());
                itemWarehouseHistoryDTOs.add(historyOld);

                // So ton kho thuc te
                double oldOnHand = Optional.ofNullable(existing.getOnHand()).orElse(0D);
                // So hang dat truoc do
                double oldAllocated = Optional.ofNullable(existing.getAllocated()).orElse(0D);
                // So ton kho hien tai
                double updatedOnHand = isDiff ? oldOnHand - currentAvailable : oldOnHand + currentAvailable;
                double updatedAvailable = updatedOnHand - oldAllocated;
                existing.setAvailable(updatedAvailable);
                existing.setOnHand(updatedOnHand);

                // Sinh history sau khi update
                itemWarehouseHistoryDTOs.add(buildItemWarehouseHistory(existing));
                return existing;
            }
        });
    }

    public static ItemSiteDTO buildOrUpdateItemSiteBase(
            RequestContext context,
            String itemSiteKey,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            Map<String, Double> totalAvailableByMap,
            Map<String, String> pricingMethodByMap,
            Map<String, InvTransactionDTO> lastTransactionByMap,
            List<InvTransactionDTO> transactions,
            List<ItemSiteHistoryDTO> itemSiteHistoryDTOs
    ) {
        // Xu ly lay hoac tao moi ItemSite
        ItemSiteKey itemKey = convertItemKey(itemSiteKey);

        InvTransactionDTO lastInvTransactionDTO = lastTransactionByMap.getOrDefault(itemKey.toKey(), new InvTransactionDTO());

        double totalAmount = transactions.stream()
                .mapToDouble(r -> {
                    BigDecimal amount = r.getTotalAmount();
                    return amount.doubleValue();
                })
                .sum();

        // Tong quantity
        double totalQty = transactions.stream()
                .mapToDouble(r -> {
                    Double qty = r.getQuantity();
                    return qty == null ? 0D : qty;
                })
                .sum();

        ItemSiteDTO itemSiteDTO = itemSiteDTOByMap.get(itemKey.toKey());
        if (ObjectUtils.isEmpty(itemSiteDTO)) {
            ItemSite itemSite = ItemSite.of(context, itemKey.siteId, itemKey.itemId, itemKey.unit);
            itemSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());
            itemSiteDTO.setDescription("---> CREATE FROM TRANSACTION ---> GR");

            // Update available
            double totalQtyAvailable = totalAvailableByMap.getOrDefault(itemKey.toKey(), 0D);
            itemSiteDTO.setAvailable(totalQtyAvailable);
        } else {
            // Them vao History cu
            ItemSiteHistoryDTO itemSiteHistoryOldDTO = MapperUtils.copy(itemSiteDTO, new ItemSiteHistoryDTO());
            itemSiteHistoryOldDTO.setId(null);
            itemSiteHistoryOldDTO.setVersion(0L);
            itemSiteHistoryOldDTO.setNew(true);
            itemSiteHistoryOldDTO.setAvailable(-itemSiteHistoryOldDTO.getAvailable());
            itemSiteHistoryDTOs.add(itemSiteHistoryOldDTO);

            double oldQty = Optional.ofNullable(itemSiteDTO.getAvailable()).orElse(0D);
            double oldAvgCost = Optional.ofNullable(itemSiteDTO.getAverageCost()).orElse(0D);
            double oldAmount = oldQty * oldAvgCost;

            totalQty = oldQty + totalQty;
            totalAmount = oldAmount + totalAmount;
            itemSiteDTO.setAvailable(totalQty);
        }

        // Tinh gia trung binh
        if (totalQty > 0) {
            double amount = CommonUtils.round(totalAmount / totalQty);
            itemSiteDTO.setStandardCost(amount);
            itemSiteDTO.setAverageCost(amount);
            /*if (Objects.equals(ApplicationConstants.PricingMethod.AVERAGE.name(), pricingMethodByMap.get(itemKey.toKey()))) {
                double amount = CommonUtils.round((totalAmount) / totalAverageQty);
                itemSiteDTO.setStandardCost(amount);
                itemSiteDTO.setAverageCost(amount);
            } else {
                double amount = CommonUtils.round(totalAmount / totalQty);
                itemSiteDTO.setStandardCost(amount);
                itemSiteDTO.setAverageCost(amount);
            }*/
        }

        // Lay lastCost
        Double lastCost = lastInvTransactionDTO.getUnitCost();

        // Lay standardCost
        Double standardCost = lastInvTransactionDTO.getStandardCost();

        // Xu ly phuong thuc tinh gia SC
        if (!pricingMethodByMap.isEmpty()
                && ApplicationConstants.PricingMethod.SC.name()
                .equals(pricingMethodByMap.get(itemKey.toKey()))) {
            itemSiteDTO.setStandardCost(standardCost);
        }

        // Gan Last cost neu co
        if (ObjectUtils.isNotEmpty(lastCost)) {
            itemSiteDTO.setLastCost(lastCost);
        }

        // Them vao History
        ItemSiteHistoryDTO itemSiteHistoryDTO = MapperUtils.copy(itemSiteDTO, new ItemSiteHistoryDTO());
        itemSiteHistoryDTO.setId(null);
        itemSiteHistoryDTO.setVersion(0L);
        itemSiteHistoryDTO.setNew(true);
        itemSiteHistoryDTOs.add(itemSiteHistoryDTO);

        return itemSiteDTO;
    }

    public static <T> ItemSiteDTO buildOrUpdateItemSiteBase(
            RequestContext context,
            String itemSiteKey,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            Map<String, Double> totalAvailableByMap,
            Map<String, String> pricingMethodByMap,
            Map<String, T> lastTransactionByMap,
            List<T> transactions,
            List<ItemSiteHistoryDTO> itemSiteHistoryDTOs,
            boolean increase,
            Function<T, Double> getQuantity,
            Function<T, Double> getUnitCost,
            Function<T, Double> getStandardCost
    ) {
        // Xu ly lay hoac tao moi ItemSite
        ItemSiteKey itemKey = convertItemKey(itemSiteKey);

        // Tong amount = sum(qty * cost)
        double totalAmount = transactions.stream()
                .mapToDouble(r -> {
                    Double qty = getQuantity.apply(r);
                    Double cost = getUnitCost.apply(r);
                    return (qty == null ? 0D : qty) * (cost == null ? 0D : cost);
                })
                .sum();

        // Tong quantity
        double totalQty = transactions.stream()
                .mapToDouble(r -> {
                    Double qty = getQuantity.apply(r);
                    return qty == null ? 0D : qty;
                })
                .sum();

        ItemSiteDTO itemSiteDTO = itemSiteDTOByMap.get(itemKey.toKey());
        if (ObjectUtils.isEmpty(itemSiteDTO)) {
            ItemSite itemSite = ItemSite.of(context, itemKey.siteId, itemKey.itemId, itemKey.unit);
            itemSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());
            itemSiteDTO.setDescription("---> CREATE FROM TRANSACTION ---> ADJUST, TYPE: " + increase);

            // Update available
            double totalQtyAvailable = totalAvailableByMap.getOrDefault(itemKey.toKey(), 0D);
            itemSiteDTO.setAvailable(totalQtyAvailable);
        } else {
            // Them vao History cu
            ItemSiteHistoryDTO itemSiteHistoryOldDTO = MapperUtils.copy(itemSiteDTO, new ItemSiteHistoryDTO());
            itemSiteHistoryOldDTO.setId(null);
            itemSiteHistoryOldDTO.setVersion(0L);
            itemSiteHistoryOldDTO.setNew(true);
            itemSiteHistoryOldDTO.setAvailable(-itemSiteHistoryOldDTO.getAvailable());
            itemSiteHistoryDTOs.add(itemSiteHistoryOldDTO);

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

        // Tinh gia trung binh
        if (totalQty > 0) {
            double amount = CommonUtils.round(totalAmount / totalQty);
            itemSiteDTO.setStandardCost(amount);
            itemSiteDTO.setAverageCost(amount);
        } else {
            itemSiteDTO.setStandardCost(0D);
            itemSiteDTO.setAverageCost(0D);
        }

        // Lay lastCost
        Double lastCost = Optional.ofNullable(lastTransactionByMap.get(itemKey.toKey()))
                .map(getUnitCost)
                .orElse(null);

        // Lay standardCost
        Double standardCost = Optional.ofNullable(lastTransactionByMap.get(itemKey.toKey()))
                .map(getStandardCost)
                .orElse(null);

        // Xu ly phuong thuc tinh gia SC
        if (increase
                && !pricingMethodByMap.isEmpty()
                && ApplicationConstants.PricingMethod.SC.name()
                .equals(pricingMethodByMap.get(itemKey.toKey()))) {
            itemSiteDTO.setStandardCost(standardCost);
        }

        // Gán Last cost nếu có
        if (ObjectUtils.isNotEmpty(lastCost)) {
            itemSiteDTO.setLastCost(lastCost);
        }

        // Them vao History
        ItemSiteHistoryDTO itemSiteHistoryDTO = MapperUtils.copy(itemSiteDTO, new ItemSiteHistoryDTO());
        itemSiteHistoryDTO.setId(null);
        itemSiteHistoryDTO.setVersion(0L);
        itemSiteHistoryDTO.setNew(true);
        itemSiteHistoryDTOs.add(itemSiteHistoryDTO);

        return itemSiteDTO;
    }

    /*public static <T> ItemSiteDTO buildOrUpdateItemSiteBase(
            RequestContext context,
            String itemSiteKey,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            Map<String, Double> totalAvailableByMap,
            Map<String, String> pricingMethodByMap,
            Map<String, T> lastTransactionByMap,
            List<T> transactions,
            List<ItemSiteHistoryDTO> itemSiteHistoryDTOs,
            boolean increase,
            Function<T, Double> getQuantity,
            Function<T, Double> getUnitCost,
            Function<T, Double> getStandardCost
    ) {
        // Tong amount = sum(qty * cost)
        double totalAmount = transactions.stream()
                .mapToDouble(r -> {
                    Double qty = getQuantity.apply(r);
                    Double cost = getUnitCost.apply(r);
                    return (qty == null ? 0D : qty) * (cost == null ? 0D : cost);
                })
                .sum();

        // Tong quantity
        double totalQty = transactions.stream()
                .mapToDouble(r -> {
                    Double qty = getQuantity.apply(r);
                    return qty == null ? 0D : qty;
                })
                .sum();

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
            // Them vao History cu
            ItemSiteHistoryDTO itemSiteHistoryOldDTO = MapperUtils.copy(itemSiteDTO, new ItemSiteHistoryDTO());
            itemSiteHistoryOldDTO.setId(null);
            itemSiteHistoryOldDTO.setVersion(0L);
            itemSiteHistoryOldDTO.setNew(true);
            itemSiteHistoryOldDTO.setAvailable(-itemSiteHistoryOldDTO.getAvailable());
            itemSiteHistoryDTOs.add(itemSiteHistoryOldDTO);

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

        // Tinh gia trung binh
        if (totalQty > 0) {
            double amount = CommonUtils.round(totalAmount / totalQty);
            itemSiteDTO.setStandardCost(amount);
            itemSiteDTO.setAverageCost(amount);
        } else {
            itemSiteDTO.setStandardCost(0D);
            itemSiteDTO.setAverageCost(0D);
        }

        // Lay lastCost
        Double lastCost = Optional.ofNullable(lastTransactionByMap.get(itemSiteKey))
                .map(getUnitCost)
                .orElse(null);

        // Lay standardCost
        Double standardCost = Optional.ofNullable(lastTransactionByMap.get(itemSiteKey))
                .map(getStandardCost)
                .orElse(null);

        // Xu ly phuong thuc tinh gia SC
        if (increase
                && !pricingMethodByMap.isEmpty()
                && ApplicationConstants.PricingMethod.SC.name()
                .equals(pricingMethodByMap.get(itemSiteKey))) {
            itemSiteDTO.setStandardCost(standardCost);
        }

        // Gán Last cost nếu có
        if (ObjectUtils.isNotEmpty(lastCost)) {
            itemSiteDTO.setLastCost(lastCost);
        }

        // Them vao History
        ItemSiteHistoryDTO itemSiteHistoryDTO = MapperUtils.copy(itemSiteDTO, new ItemSiteHistoryDTO());
        itemSiteHistoryDTO.setId(null);
        itemSiteHistoryDTO.setVersion(0L);
        itemSiteHistoryDTO.setNew(true);
        itemSiteHistoryDTOs.add(itemSiteHistoryDTO);

        return itemSiteDTO;
    }*/

    public static <T> ItemSiteDTO buildOrUpdateItemSiteForGI(
            RequestContext context,
            String itemSiteKey,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            Map<String, Double> totalAvailableByMap,
            Map<String, String> pricingMethodByMap,
            Map<String, T> lastTransactionByMap,
            List<T> transactions,
            List<ItemSiteHistoryDTO> itemSiteHistoryDTOs,
            Function<T, Double> getQuantity,
            Function<T, Double> getUnitCost,
            Function<T, Double> getStandardCost
    ) {
        // Tong quantity
        double totalQty = transactions.stream()
                .mapToDouble(r -> {
                    Double qty = getQuantity.apply(r);
                    return qty == null ? 0D : qty;
                })
                .sum();

        // Xu ly lay hoac tao moi ItemSite
        ItemSiteDTO itemSiteDTO = itemSiteDTOByMap.get(itemSiteKey);
        if (ObjectUtils.isEmpty(itemSiteDTO)) {
            String unit = StringUtils.getPart(itemSiteKey, 0);
            Long itemId = Long.valueOf(Objects.requireNonNull(StringUtils.getPart(itemSiteKey, 1)));
            Long siteId = Long.valueOf(Objects.requireNonNull(StringUtils.getPart(itemSiteKey, 2)));
            ItemSite itemSite = ItemSite.of(context, siteId, itemId, unit);
            itemSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());
            itemSiteDTO.setDescription("---> CREATE FROM TRANSACTION ---> GI");

            // Update available
            double totalQtyAvailable = totalAvailableByMap.getOrDefault(itemSiteKey, 0D);
            itemSiteDTO.setAvailable(totalQtyAvailable);
        } else {
            // Them vao History cu
            ItemSiteHistoryDTO itemSiteHistoryOldDTO = MapperUtils.copy(itemSiteDTO, new ItemSiteHistoryDTO());
            itemSiteHistoryOldDTO.setId(null);
            itemSiteHistoryOldDTO.setVersion(0L);
            itemSiteHistoryOldDTO.setNew(true);
            itemSiteHistoryOldDTO.setAvailable(-itemSiteHistoryOldDTO.getAvailable());
            itemSiteHistoryDTOs.add(itemSiteHistoryOldDTO);

            double oldQty = Optional.ofNullable(itemSiteDTO.getAvailable()).orElse(0D);

            totalQty = oldQty + totalQty;
            itemSiteDTO.setAvailable(totalQty);
        }

        // Lay lastCost
        Double lastCost = Optional.ofNullable(lastTransactionByMap.get(itemSiteKey))
                .map(getUnitCost)
                .orElse(null);

        // Lay standardCost
        Double standardCost = Optional.ofNullable(lastTransactionByMap.get(itemSiteKey))
                .map(getStandardCost)
                .orElse(null);

        // Xu ly phuong thuc tinh gia SC
        if (!pricingMethodByMap.isEmpty()
                && ApplicationConstants.PricingMethod.SC.name().equals(pricingMethodByMap.get(itemSiteKey))) {
            itemSiteDTO.setStandardCost(standardCost);
        }

        // Gán Last cost nếu có
        if (ObjectUtils.isNotEmpty(lastCost)) {
            itemSiteDTO.setLastCost(lastCost);
        }

        // Them vao History
        ItemSiteHistoryDTO itemSiteHistoryDTO = MapperUtils.copy(itemSiteDTO, new ItemSiteHistoryDTO());
        itemSiteHistoryDTO.setId(null);
        itemSiteHistoryDTO.setVersion(0L);
        itemSiteHistoryDTO.setNew(true);
        itemSiteHistoryDTOs.add(itemSiteHistoryDTO);

        return itemSiteDTO;
    }

    public static void sortLotMasters(List<LotMasterDTO> lotMasterDTOs, String pricingMethod) {
        if ("FIFO".equalsIgnoreCase(pricingMethod)) {
            lotMasterDTOs.sort(Comparator.comparing(LotMasterDTO::getCreateDate));
        } else if ("LIFO".equalsIgnoreCase(pricingMethod)) {
            lotMasterDTOs.sort(Comparator.comparing(LotMasterDTO::getCreateDate).reversed());
        }
        // AVG thi khong can sort
    }

    public static void processTransactionDTO(
            LotTransactionDTO dto,
            List<LotMasterDTO> lotMasterDTOs,
            InvHeaderDTO invHeaderDTO,
            String itemWarehouseKey,
            boolean isSync,
            List<LotHistoryDTO> processLotHistories,
            Map<Long, String> pricingMethodItemByMap,
            Map<Long, LotMasterDTO> updateLotMasterDTOByMap
    ) {
        double remainQty = Optional.ofNullable(dto.getQuantity()).orElse(0D);

        String unit = pricingMethodItemByMap.get(dto.getItemId());
        boolean isLot = Objects.equals(ApplicationConstants.PricingMethod.LOT.name(), unit);

        for (LotMasterDTO lotMasterDTO : lotMasterDTOs) {
            if (remainQty <= 0) break;

            // Phuong phap dich danh
            if (!isSync && isLot && !Objects.equals(lotMasterDTO.getId(), dto.getLotId())) {
                continue;
            }

            double available = Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(0D);
            if (available <= 0) continue;

            double deduct = Math.min(available, remainQty);

            // Giam truoc
            processLotHistories.add(CalculationBusiness.buildLotHistory(lotMasterDTO, invHeaderDTO,
                    ApplicationConstants.Command.DECREASE.name(), false));

            // Cap nhap Lot
            double newAvailable = available - deduct;
            lotMasterDTO.setAvailable(newAvailable);
            // lotMasterDTO.setQuantity(newAvailable);

            remainQty -= deduct;

            // Tang sau
            processLotHistories.add(CalculationBusiness.buildLotHistory(lotMasterDTO, invHeaderDTO,
                    ApplicationConstants.Command.INCREASE.name(), true));

            // Cap nhap lai map de luu
            lotMasterDTO.setStatus(
                    lotMasterDTO.getAvailable() == 0
                            ? ApplicationConstants.STATE_INACTIVE
                            : ApplicationConstants.STATE_ACTIVE
            );

            String description = String.format("- Xuất kho cho phiếu: %s, Số lượng: %s, Ngày: %s",
                    invHeaderDTO.getCode(),
                    deduct,
                    DateUtils.formatDate(new Date(), DateUtils.PATTERN_DATE_FORMAT)
            );
            lotMasterDTO.setDescription(description);
            lotMasterDTO.setTotalAmount(BigDecimal.valueOf(newAvailable * lotMasterDTO.getUnitCost()));
            updateLotMasterDTOByMap.put(lotMasterDTO.getId(), lotMasterDTO);
        }

        if (remainQty > 0) {
            throw new BusinessException("1997", "Không đủ tồn kho cho itemWarehouseKey: " + itemWarehouseKey);
        }
        /*else {
            // Cap nhap trang thai cho Lot Transaction
            dto.setStatus(ApplicationConstants.STATE_ACTIVE);
        }*/
    }

    public static ItemSiteKey convertItemKey(String itemSiteKey) {

        String[] parts = StringUtils.splitKey(itemSiteKey, 3);
        String unit = parts[0];
        Long itemId = Long.valueOf(parts[1]);
        Long siteId = Long.valueOf(parts[2]);

        return new ItemSiteKey(unit, itemId, siteId);
    }

    public record ItemSiteKey(
            String unit,
            Long itemId,
            Long siteId
    ) {
        public String toKey() {
            return StringUtils.buildMultiKey(unit, String.valueOf(itemId), String.valueOf(siteId));
        }
    }

}
