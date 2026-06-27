package com.xdp.inv.handler.sync_calculation.common;

import com.xdp.inv.model.ItemSite;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
public class CalculationBusiness {

    static final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    public static ItemWarehouseDTO processItemWarehouse(
            String key,
            InvHeaderDTO invHeaderDTO,
            LotMasterDTO lotMasterDTO,
            LotTransactionDTO lotTransactionDTO,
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
                dto.setId(snowflakeId.nextId());
                dto.setVersion(0L);
                dto.setAllocated(0D);
                dto.setStatus(ApplicationConstants.STATE_ACTIVE);

                dto.setAvailable(operand);
                dto.setOnHand(operand);

                itemWarehouseHistoryDTOs.add(ItemWarehouseHistoryDTO.buildHistoryChange(dto, invHeaderDTO, lotTransactionDTO));
                return dto;
            } else {
                // History truoc update
                ItemWarehouseDTO oldHistory = MapperUtils.copy(existing, new ItemWarehouseDTO());

                // Update
                double oldOnHand = Optional.ofNullable(existing.getOnHand()).orElse(0D);
                double oldAllocated = Optional.ofNullable(existing.getAllocated()).orElse(0D);

                double newOnHand = oldOnHand + operand;
                double newAvailable = newOnHand - oldAllocated;

                existing.setOnHand(newOnHand);
                existing.setAvailable(newAvailable);

                itemWarehouseHistoryDTOs.add(ItemWarehouseHistoryDTO.buildHistoryChange(oldHistory, existing, invHeaderDTO, lotTransactionDTO, increase));

                return existing;
            }
        });
    }

    public static ItemSiteDTO processItemSiteForGR(
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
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

        // Tong kha dung moi
        double newAvailable = totalQty;

        List<Long> invTransactionIds = transactions.stream().map(InvTransactionDTO::getId).toList();
        Map<String, Object> oldData = new HashMap<>();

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
            oldData = ItemSiteDTO.buildOldData(itemSiteDTO);

            double oldAvailable = Optional.ofNullable(itemSiteDTO.getAvailable()).orElse(0D);
            double oldAvgCost = Optional.ofNullable(itemSiteDTO.getAverageCost()).orElse(0D);
            double oldAmount = oldAvailable * oldAvgCost;

            totalAmount += oldAmount;
            newAvailable += oldAvailable;

            itemSiteDTO.setAvailable(newAvailable);
        }

        // Tinh gia trung binh
        if (newAvailable > 0) {
            BigDecimal amount = BigDecimal.valueOf(totalAmount)
                    .divide(
                            BigDecimal.valueOf(newAvailable),
                            MathContext.DECIMAL128
                    );

            itemSiteDTO.setStandardCost(amount.doubleValue());
            itemSiteDTO.setAverageCost(amount.doubleValue());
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

        // Xu ly phuong thuc khong tinh gia
        if (isNoCost(pricingMethodByMap, itemKey)) {
            itemSiteDTO.setStandardCost(0.0);
            itemSiteDTO.setAverageCost(0.0);
        }

        // Gan Last cost neu co
        if (ObjectUtils.isNotEmpty(lastCost)) {
            itemSiteDTO.setLastCost(lastCost);
        }

        // Them vao History
        ItemSiteHistoryDTO itemSiteHistoryDTO = ItemSiteHistoryDTO.buildHistory(invHeaderDTO, itemSiteDTO, oldData);
        itemSiteHistoryDTO.setQuantity(totalQty);
        itemSiteHistoryDTO.setTransactionIds(invTransactionIds);
        itemSiteHistoryDTOs.add(itemSiteHistoryDTO);

        return itemSiteDTO;
    }

    public static <T> ItemSiteDTO processItemSiteForGI(
            RequestContext context,
            String itemSiteKey,
            InvHeaderDTO invHeaderDTO,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            Map<String, Double> totalAvailableByMap,
            Map<String, String> pricingMethodByMap,
            Map<String, T> lastTransactionByMap,
            List<T> transactions,
            List<ItemSiteHistoryDTO> itemSiteHistoryDTOs,
            Function<T, Double> getQuantity,
            Function<T, Double> getUnitCost,
            Function<T, Double> getStandardCost,
            Function<T, Long> getInvTransactionId
    ) {
        // Xu ly lay hoac tao moi ItemSite
        ItemSiteKey itemKey = convertItemKey(itemSiteKey);

        // Tong quantity
        double totalQty = transactions.stream()
                .mapToDouble(r -> {
                    Double qty = getQuantity.apply(r);
                    return qty == null ? 0D : qty;
                })
                .sum();

        Map<String, Object> oldData = new HashMap<>();

        List<Long> invTransactionIds = transactions.stream().map(getInvTransactionId).collect(Collectors.toList());

        // Xu ly lay hoac tao moi ItemSite
        ItemSiteDTO itemSiteDTO = itemSiteDTOByMap.get(itemKey.toKey());
        if (ObjectUtils.isEmpty(itemSiteDTO)) {
            ItemSite itemSite = ItemSite.of(context, itemKey.siteId, itemKey.itemId, itemKey.unit);
            itemSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());
            itemSiteDTO.setDescription("---> CREATE FROM TRANSACTION ---> GI");

            // Update available
            double totalQtyAvailable = totalAvailableByMap.getOrDefault(itemKey.toKey(), 0D);
            itemSiteDTO.setAvailable(totalQtyAvailable);
        } else {
            // Them vao History cu
            oldData = ItemSiteDTO.buildOldData(itemSiteDTO);

            double oldAvailable = Optional.ofNullable(itemSiteDTO.getAvailable()).orElse(0D);
            double newAvailable = oldAvailable - totalQty;
            itemSiteDTO.setAvailable(newAvailable);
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
        if (!pricingMethodByMap.isEmpty()
                && ApplicationConstants.PricingMethod.SC.name().equals(pricingMethodByMap.get(itemKey.toKey()))) {
            itemSiteDTO.setStandardCost(standardCost);
        }

        // Gán Last cost nếu có
        if (ObjectUtils.isNotEmpty(lastCost)) {
            itemSiteDTO.setLastCost(lastCost);
        }

        // Them vao History
        ItemSiteHistoryDTO itemSiteHistoryDTO = ItemSiteHistoryDTO.buildHistory(invHeaderDTO, itemSiteDTO, oldData);
        itemSiteHistoryDTO.setQuantity(totalQty);
        itemSiteHistoryDTO.setTransactionIds(invTransactionIds);
        itemSiteHistoryDTOs.add(itemSiteHistoryDTO);

        return itemSiteDTO;
    }

    public static <T> ItemSiteDTO processItemSiteForAdjust(
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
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
            Function<T, BigDecimal> getTotalAmount,
            Function<T, Double> getStandardCost,
            Function<T, Long> getInvTransactionId
    ) {
        // Xu ly lay hoac tao moi ItemSite
        ItemSiteKey itemKey = convertItemKey(itemSiteKey);

        // Tong amount = sum(total_amount) || sum(qty & cost), 1 so truong hop se chi dieu chinh don gia
        double totalAdjustAmount = transactions.stream()
                .mapToDouble(r -> {
                    // Luong kiem ke
                    if (Set.of(ApplicationConstants.AdjustType.IN.getValue(), ApplicationConstants.AdjustType.AUDIT.getValue())
                            .contains(invHeaderDTO.getType())
                    ) {
                        Double qty = getQuantity.apply(r);
                        Double cost = getUnitCost.apply(r);
                        return (qty == null || qty == 0D ? 1D : Math.abs(qty)) * (cost == null ? 0D : cost);
                    }
                    // Luong truc tiep, hoa don
                    else {
                        BigDecimal totalAmount = getTotalAmount.apply(r);
                        return totalAmount == null ? 0D : totalAmount.doubleValue();
                    }
                })
                .sum();

        // Tong quantity
        double totalAdjustQty = transactions.stream()
                .mapToDouble(r -> {
                    Double qty = getQuantity.apply(r);
                    return qty == null ? 0D : qty;
                })
                .sum();

        List<Long> invTransactionIds = transactions.stream().map(getInvTransactionId).toList();
        Map<String, Object> oldData = new HashMap<>();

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
            oldData = ItemSiteDTO.buildOldData(itemSiteDTO);
        }

        // So luong cu
        double oldAvailable = Optional.ofNullable(itemSiteDTO.getAvailable()).orElse(0D);
        // Gia trung binh cu
        double oldAvgCost = Optional.ofNullable(itemSiteDTO.getAverageCost()).orElse(0D);
        // Tong gia cu
        double oldAmount = oldAvailable * oldAvgCost;

        // Cap nhap so luong dieu chinh
        // Mau so (So luong moi)
        double denominator = oldAvailable + (totalAdjustQty * (increase ? 1 : -1));
        log.warn("---> Average cost calculation: denominator = {}", denominator);

        // Tu so (So tien moi)
        double numerator = oldAmount + (totalAdjustAmount * (increase ? 1 : -1));
        log.warn("---> Average cost calculation: numerator = {}", numerator);

        // Tu so / mau so
        BigDecimal totalAmount = BigDecimal.valueOf(numerator)
                .divide(
                        BigDecimal.valueOf(denominator),
                        MathContext.DECIMAL128
                );

        itemSiteDTO.setAverageCost(totalAmount.doubleValue());
        itemSiteDTO.setStandardCost(totalAmount.doubleValue());
        itemSiteDTO.setAvailable(denominator);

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

        // Xu ly phuong thuc khong tinh gia
        if (isNoCost(pricingMethodByMap, itemKey)) {
            itemSiteDTO.setStandardCost(0.0);
            itemSiteDTO.setAverageCost(0.0);
        }

        // Gan Last cost neu cc
        if (ObjectUtils.isNotEmpty(lastCost)) {
            itemSiteDTO.setLastCost(lastCost);
        }

        // Them vao History
        ItemSiteHistoryDTO itemSiteHistoryDTO = ItemSiteHistoryDTO.buildHistory(invHeaderDTO, itemSiteDTO, oldData);
        itemSiteHistoryDTO.setQuantity(totalAdjustQty);
        itemSiteHistoryDTO.setTransactionIds(invTransactionIds);
        itemSiteHistoryDTOs.add(itemSiteHistoryDTO);

        return itemSiteDTO;
    }

    public static void processItemSiteForTransfer(
            RequestContext context,
            String sourceItemSiteKey,
            String targetItemSiteKey,
            InvHeaderDTO invHeaderDTO,
            Map<String, Double> totalSourceAvailableByMap,
            Map<String, Double> totalTargetAvailableByMap,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            List<ItemSiteHistoryDTO> histories,
            Double transactionUnitCost
    ) {
        // SOURCE: giam
        processItemSite(
                context,
                convertItemKey(sourceItemSiteKey),
                invHeaderDTO,
                totalSourceAvailableByMap,
                "---> CREATE FROM TRANSACTION ---> TRANSFER SOURCE",
                false,
                itemSiteDTOByMap,
                histories
        );

        // TARGET: tang
        ItemSiteKey sourceKey = convertItemKey(sourceItemSiteKey);
        ItemSiteKey targetKey = convertItemKey(targetItemSiteKey);

        boolean isDifferentSite = !Objects.equals(sourceKey.siteId, targetKey.siteId);

        if (isDifferentSite) {
            // Recalculate average cost for target site
            processItemSiteWithCostRecalculation(
                    context,
                    targetKey,
                    invHeaderDTO,
                    totalTargetAvailableByMap,
                    "---> CREATE FROM TRANSACTION ---> TRANSFER TARGET WITH RECALC",
                    itemSiteDTOByMap,
                    histories,
                    sourceKey,
                    transactionUnitCost
            );
        } else {
            // Same site, just increase available quantity
            processItemSite(
                    context,
                    targetKey,
                    invHeaderDTO,
                    totalTargetAvailableByMap,
                    "---> CREATE FROM TRANSACTION ---> TRANSFER TARGET",
                    true,
                    itemSiteDTOByMap,
                    histories
            );
        }
    }

    private static void processItemSiteWithCostRecalculation(
            RequestContext context,
            ItemSiteKey targetKey,
            InvHeaderDTO invHeaderDTO,
            Map<String, Double> totalAvailableByMap,
            String description,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            List<ItemSiteHistoryDTO> histories,
            ItemSiteKey sourceKey,
            Double transactionUnitCost
    ) {
        String targetKeyStr = targetKey.toKey();
        ItemSiteDTO targetSiteDTO = itemSiteDTOByMap.get(targetKeyStr);

        // Determine the receipt unit cost (from source site average cost, fallback to transaction unit cost)
        ItemSiteDTO sourceSiteDTO = itemSiteDTOByMap.get(sourceKey.toKey());
        double receiptUnitCost = 0.0;
        if (sourceSiteDTO != null && sourceSiteDTO.getAverageCost() != null && sourceSiteDTO.getAverageCost() > 0.0) {
            receiptUnitCost = sourceSiteDTO.getAverageCost();
        } else if (transactionUnitCost != null) {
            receiptUnitCost = transactionUnitCost;
        }

        double transferredQty = totalAvailableByMap.getOrDefault(targetKeyStr, 0.0);
        double transferredAmount = transferredQty * receiptUnitCost;

        double newAvailable = transferredQty;
        double totalAmount = transferredAmount;

        Map<String, Object> oldData = new HashMap<>();

        if (ObjectUtils.isEmpty(targetSiteDTO)) {
            ItemSite itemSite = ItemSite.of(context, targetKey.siteId, targetKey.itemId, targetKey.unit);
            targetSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());
            targetSiteDTO.setDescription(description);
            targetSiteDTO.setAvailable(newAvailable);
        } else {
            oldData = ItemSiteDTO.buildOldData(targetSiteDTO);

            double oldAvailable = Optional.ofNullable(targetSiteDTO.getAvailable()).orElse(0D);
            double oldAvgCost = Optional.ofNullable(targetSiteDTO.getAverageCost()).orElse(0D);
            double oldAmount = oldAvailable * oldAvgCost;

            totalAmount += oldAmount;
            newAvailable += oldAvailable;

            targetSiteDTO.setAvailable(newAvailable);
        }

        // Calculate target average cost
        if (newAvailable > 0) {
            BigDecimal amount = BigDecimal.valueOf(totalAmount)
                    .divide(
                            BigDecimal.valueOf(newAvailable),
                            java.math.MathContext.DECIMAL128
                    );

            targetSiteDTO.setStandardCost(amount.doubleValue());
            targetSiteDTO.setAverageCost(amount.doubleValue());
        } else {
            targetSiteDTO.setStandardCost(0.0);
            targetSiteDTO.setAverageCost(0.0);
        }

        ItemSiteHistoryDTO historyDTO = ItemSiteHistoryDTO.buildHistory(invHeaderDTO, targetSiteDTO, oldData, true);
        historyDTO.setQuantity(transferredQty);
        historyDTO.setAvailable(newAvailable);

        histories.add(historyDTO);
        itemSiteDTOByMap.put(targetKeyStr, targetSiteDTO);
    }

    private static void processItemSite(
            RequestContext context,
            ItemSiteKey itemKey,
            InvHeaderDTO invHeaderDTO,
            Map<String, Double> totalAvailableByMap,
            String description,
            boolean increase,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            List<ItemSiteHistoryDTO> histories
    ) {
        String key = itemKey.toKey();
        ItemSiteDTO itemSiteDTO = itemSiteDTOByMap.get(key);

        Map<String, Object> oldData = new HashMap<>();

        double quantity = totalAvailableByMap.getOrDefault(key, 0.0);
        double newAvailable = quantity * (increase ? 1 : -1);

        if (ObjectUtils.isEmpty(itemSiteDTO)) {
            ItemSite itemSite = ItemSite.of(context, itemKey.siteId, itemKey.itemId, itemKey.unit);
            itemSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());
            itemSiteDTO.setDescription(description);
            itemSiteDTO.setAvailable(newAvailable);
        } else {
            oldData = ItemSiteDTO.buildOldData(itemSiteDTO);
            double oldAvailable = Optional.ofNullable(itemSiteDTO.getAvailable()).orElse(0D);
            newAvailable += oldAvailable;
            itemSiteDTO.setAvailable(newAvailable);
        }

        ItemSiteHistoryDTO historyDTO = ItemSiteHistoryDTO.buildHistory(invHeaderDTO, itemSiteDTO, oldData, increase);
        historyDTO.setQuantity(quantity);
        historyDTO.setAvailable(newAvailable);

        histories.add(historyDTO);
        itemSiteDTOByMap.put(key, itemSiteDTO);
    }

    public static boolean isNoCost(Map<String, String> pricingMethodByMap, ItemSiteKey itemKey) {
        return Optional.ofNullable(pricingMethodByMap.get(itemKey.toKey()))
                .map(ApplicationConstants.PricingMethod::fromValue)
                .filter(ApplicationConstants.PricingMethod.NO_COST::equals)
                .isPresent();
    }

    /*public static void sortLotMasters(List<LotMasterDTO> lotMasterDTOs, String pricingMethod) {
        if ("FIFO".equalsIgnoreCase(pricingMethod)) {
            lotMasterDTOs.sort(Comparator.comparing(LotMasterDTO::getCreateDate));
        } else if ("LIFO".equalsIgnoreCase(pricingMethod)) {
            lotMasterDTOs.sort(Comparator.comparing(LotMasterDTO::getCreateDate).reversed());
        }
        // AVG thi khong can sort
    }*/

    public static void processTransactionDTO(
            LotTransactionDTO dto,
            List<LotMasterDTO> lotMasterDTOs,
            InvHeaderDTO invHeaderDTO,
            String itemWarehouseKey,
            boolean isSync,
            List<LotHistoryDTO> processLotHistories,
            Map<String, String> pricingMethodItemByMap,
            Map<Long, LotMasterDTO> updateLotMasterDTOByMap
    ) {
        double remainQty = Optional.ofNullable(dto.getQuantity()).orElse(0D);

        String unit = pricingMethodItemByMap.get(dto.getItemCode());
        boolean isLot = Objects.equals(ApplicationConstants.PricingMethod.LOT.name(), unit);

        for (LotMasterDTO lotMasterDTO : lotMasterDTOs) {
            if (remainQty <= 0) break;

            // Phuong phap dich danh
            if (!isSync && isLot && !Objects.equals(lotMasterDTO.getId(), dto.getLotCode())) {
                continue;
            }

            double available = Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(0D);
            if (available <= 0) continue;

            double deduct = Math.min(available, remainQty);

            // Giam truoc
            LotMasterDTO oldLotMasterDTO = MapperUtils.copy(lotMasterDTO, new LotMasterDTO());

            // Cap nhap Lot
            double newAvailable = available - deduct;
            lotMasterDTO.setAvailable(newAvailable);
            // lotMasterDTO.setQuantity(newAvailable);

            remainQty -= deduct;

            // Tang sau
            processLotHistories.add(LotHistoryDTO.buildHistory(
                    lotMasterDTO, oldLotMasterDTO, invHeaderDTO, dto,
                    ApplicationConstants.Command.DECREASE.name()
            ));

            // Cap nhap lai map de luu
            lotMasterDTO.setStatus(
                    lotMasterDTO.getAvailable() == 0
                            ? ApplicationConstants.STATE_INACTIVE
                            : ApplicationConstants.STATE_ACTIVE
            );

            String description = String.format("- Xuất kho cho phiếu: %s, Số lượng: %s, Ngày: %s",
                    invHeaderDTO.getCode(),
                    deduct,
                    DateUtils.formatDate(Instant.now(), DateUtils.PATTERN_DATE_FORMAT)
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

    public static String buildKeyItemSite(boolean isCompany, LotTransactionDTO dto) {
        // Group by unit + itemId + siteId
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemCode(), 0)
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemCode(), dto.getSiteCode());
    }

    public static String buildKeyItemSite(boolean isCompany, LotTransactionDTO dto, boolean transfer) {
        String unit = dto.getUnit();
        String itemId = dto.getItemCode();
        String siteId = dto.getSiteCode();

        if (transfer) {
            unit = dto.getLotTransactionTransferDTO().getUnit();
            siteId = dto.getLotTransactionTransferDTO().getSiteCode();
        }

        // Group by unit + itemId + siteId
        return isCompany
                ? StringUtils.buildMultiKey(unit, itemId, "0")
                : StringUtils.buildMultiKey(unit, itemId, siteId);
    }

    public static String buildKeyItemSite(boolean isCompany, InvTransactionDTO dto) {
        // Group by unit + itemId + siteId
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemCode(), 0)
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemCode(), dto.getSiteCode());
    }

    public static String buildKeyItemSite(boolean isCompany, LotMasterDTO dto) {
        // Group by unit + itemId + siteId
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemCode(), 0)
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemCode(), dto.getSiteCode());
    }

    public static String buildKeyItemWarehouse(LotMasterDTO dto) {
        return StringUtils.buildKey(
                dto.getUnit(),
                dto.getItemCode(),
                dto.getSiteCode(),
                dto.getWarehouseCode(),
                dto.getLocationCode()
        );
    }

    public static String buildKeyItemWarehouse(LotTransactionDTO dto) {
        return StringUtils.buildKey(
                dto.getUnit(),
                dto.getItemCode(),
                dto.getSiteCode(),
                dto.getWarehouseCode(),
                dto.getLocationCode()
        );
    }

    public static String buildKeyItemWarehouseSource(LotTransactionDTO dto) {
        return StringUtils.buildKey(
                dto.getUnitBase(),
                dto.getItemCode(),
                dto.getSiteCode(),
                dto.getWarehouseCode(),
                dto.getLocationCode()
        );
    }

    public static String buildKeyItemWarehouseTarget(
            LotTransactionDTO dto,
            LotTransactionTransferDTO transferDTO) {

        return StringUtils.buildKey(
                dto.getUnit(),
                dto.getItemCode(),
                transferDTO.getSiteCode(),
                transferDTO.getWarehouseCode(),
                transferDTO.getLocationCode()
        );
    }

    public static String buildKeyLotMaster(LotMasterDTO dto) {
        return StringUtils.buildKey(
                dto.getId(),
                dto.getUnit(),
                dto.getItemCode(),
                dto.getSiteCode(),
                dto.getWarehouseCode(),
                dto.getLocationCode()
        );
    }

    public static String buildKeyLotTransaction(LotTransactionDTO dto) {
        return StringUtils.buildKey(
                dto.getLotCode(),
                dto.getUnitBase(),
                dto.getItemCode(),
                dto.getSiteCode(),
                dto.getWarehouseCode(),
                dto.getLocationCode()
        );
    }

    public static String buildKeyLotTransaction(
            LotTransactionDTO dto,
            LotTransactionTransferDTO transferDTO
    ) {
        return StringUtils.buildKey(
                dto.getLotCode(),
                dto.getUnitBase(),
                dto.getItemCode(),
                transferDTO.getSiteCode(),
                transferDTO.getWarehouseCode(),
                transferDTO.getLocationCode()
        );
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
