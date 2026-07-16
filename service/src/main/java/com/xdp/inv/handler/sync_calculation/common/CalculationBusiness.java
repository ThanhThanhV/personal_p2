package com.xdp.inv.handler.sync_calculation.common;

import com.xdp.inv.model.ItemSite;
import com.xdp.inv.service.SyncInvoiceService;
import com.xdp.inv.utils.MapUtils;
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
            BigDecimal quantity, // null = thi dung lotMasterDTO.getAvailable()
            Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap,
            List<ItemWarehouseHistoryDTO> itemWarehouseHistoryDTOs,
            boolean increase // Tang
    ) {
        BigDecimal qty = Optional.ofNullable(quantity)
                .orElse(Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(BigDecimal.ZERO));

        BigDecimal operand = qty.multiply(
                increase ? BigDecimal.ONE : BigDecimal.ONE.negate()
        );

        return itemWareHouseDTOByMap.compute(key, (k, existing) -> {
            if (ObjectUtils.isEmpty(existing)) {
                // Tao moi
                ItemWarehouseDTO dto = MapperUtils.copy(lotMasterDTO, new ItemWarehouseDTO());
                dto.setId(snowflakeId.nextId());
                dto.setVersion(0L);
                dto.setAllocated(BigDecimal.ZERO);
                dto.setStatus(ApplicationConstants.STATE_ACTIVE);

                dto.setAvailable(operand);
                dto.setOnHand(operand);

                itemWarehouseHistoryDTOs.add(ItemWarehouseHistoryDTO.buildHistoryChange(dto, invHeaderDTO, lotTransactionDTO));
                return dto;
            } else {
                // History truoc update
                ItemWarehouseDTO oldHistory = MapperUtils.copy(existing, new ItemWarehouseDTO());

                // Update
                BigDecimal oldOnHand = Optional.ofNullable(existing.getOnHand()).orElse(BigDecimal.ZERO);
                BigDecimal oldAllocated = Optional.ofNullable(existing.getAllocated()).orElse(BigDecimal.ZERO);

                BigDecimal newOnHand = oldOnHand.add(operand);
                BigDecimal newAvailable = newOnHand.subtract(oldAllocated);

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
            Map<String, BigDecimal> totalAvailableByMap,
            Map<String, String> pricingMethodByMap,
            Map<String, InvTransactionDTO> lastTransactionByMap,
            List<InvTransactionDTO> transactions,
            List<ItemSiteHistoryDTO> itemSiteHistoryDTOs
    ) {
        // Xu ly lay hoac tao moi ItemSite
        ItemSiteKey itemKey = convertItemKey(itemSiteKey);

        InvTransactionDTO lastInvTransactionDTO = lastTransactionByMap.getOrDefault(itemKey.toKey(), new InvTransactionDTO());

        BigDecimal totalAmount = transactions.stream()
                .map(r -> Optional.ofNullable(r.getTotalAmount()).orElse(BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // Tong quantity
        BigDecimal totalQty = transactions.stream()
                .map(r -> Optional.ofNullable(r.getQuantity()).orElse(BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // Tong kha dung moi
        BigDecimal newAvailable = totalQty;

        List<Long> invTransactionIds = transactions.stream().map(InvTransactionDTO::getId).toList();
        Map<String, Object> oldData = new HashMap<>();

        ItemSiteDTO itemSiteDTO = itemSiteDTOByMap.get(itemKey.toKey());
        if (ObjectUtils.isEmpty(itemSiteDTO)) {
            ItemSite itemSite = ItemSite.of(context, itemKey.siteCode, itemKey.itemCode, itemKey.unit);
            itemSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());
            itemSiteDTO.setDescription("---> CREATE FROM TRANSACTION ---> GR");

            // Update available
            BigDecimal totalQtyAvailable = totalAvailableByMap.getOrDefault(itemKey.toKey(), BigDecimal.ZERO);
            itemSiteDTO.setAvailable(totalQtyAvailable);
        } else {
            // Them vao History cu
            oldData = ItemSiteDTO.buildOldData(itemSiteDTO);

            BigDecimal oldAvailable = Optional.ofNullable(itemSiteDTO.getAvailable()).orElse(BigDecimal.ZERO);
            BigDecimal oldAvgCost = Optional.ofNullable(itemSiteDTO.getAverageCost()).orElse(BigDecimal.ZERO);
            BigDecimal oldAmount = oldAvailable.multiply(oldAvgCost);

            totalAmount = totalAmount.add(oldAmount);
            newAvailable = newAvailable.add(oldAvailable);

            itemSiteDTO.setAvailable(newAvailable);
        }

        // Tinh gia trung binh
        if (newAvailable.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal amount = totalAmount.divide(newAvailable, MathContext.DECIMAL128);

            itemSiteDTO.setStandardCost(amount);
            itemSiteDTO.setAverageCost(amount);
        }

        // Lay lastCost
        BigDecimal lastCost = lastInvTransactionDTO.getUnitCost();

        // Lay standardCost
        BigDecimal standardCost = lastInvTransactionDTO.getStandardCost();

        // Xu ly phuong thuc tinh gia SC
        if (!pricingMethodByMap.isEmpty()
                && ApplicationConstants.PricingMethod.SC.name()
                .equals(pricingMethodByMap.get(itemKey.toKey()))) {
            itemSiteDTO.setStandardCost(standardCost);
        }

        // Xu ly phuong thuc khong tinh gia
        if (isNoCost(pricingMethodByMap, itemKey)) {
            itemSiteDTO.setStandardCost(BigDecimal.ZERO);
            itemSiteDTO.setAverageCost(BigDecimal.ZERO);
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
            Map<String, BigDecimal> totalAvailableByMap,
            Map<String, String> pricingMethodByMap,
            Map<String, T> lastTransactionByMap,
            List<T> transactions,
            List<ItemSiteHistoryDTO> itemSiteHistoryDTOs,
            Function<T, BigDecimal> getQuantity,
            Function<T, BigDecimal> getUnitCost,
            Function<T, BigDecimal> getStandardCost,
            Function<T, Long> getInvTransactionId
    ) {
        // Xu ly lay hoac tao moi ItemSite
        ItemSiteKey itemKey = convertItemKey(itemSiteKey);

        // Tong quantity
        BigDecimal totalQty = transactions.stream()
                .map(r -> Optional.ofNullable(getQuantity.apply(r)).orElse(BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Map<String, Object> oldData = new HashMap<>();

        List<Long> invTransactionIds = transactions.stream().map(getInvTransactionId).collect(Collectors.toList());

        // Xu ly lay hoac tao moi ItemSite
        ItemSiteDTO itemSiteDTO = itemSiteDTOByMap.get(itemKey.toKey());

        if (ObjectUtils.isEmpty(itemSiteDTO)) {
            ItemSite itemSite = ItemSite.of(context, itemKey.siteCode, itemKey.itemCode, itemKey.unit);
            itemSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());
            itemSiteDTO.setDescription("---> CREATE FROM TRANSACTION ---> GI");

            // Update available
            BigDecimal totalQtyAvailable = totalAvailableByMap.getOrDefault(itemKey.toKey(), BigDecimal.ZERO);
            itemSiteDTO.setAvailable(totalQtyAvailable);
        } else {
            // Them vao History cu
            oldData = ItemSiteDTO.buildOldData(itemSiteDTO);

            BigDecimal oldAvailable = Optional.ofNullable(itemSiteDTO.getAvailable()).orElse(BigDecimal.ZERO);
            BigDecimal newAvailable = oldAvailable.subtract(totalQty);

            itemSiteDTO.setAvailable(newAvailable);
        }

        // Lay lastCost
        BigDecimal lastCost = Optional.ofNullable(lastTransactionByMap.get(itemKey.toKey()))
                .map(getUnitCost)
                .orElse(null);

        // Lay standardCost
        BigDecimal standardCost = Optional.ofNullable(lastTransactionByMap.get(itemKey.toKey()))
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
            Map<String, BigDecimal> totalAvailableByMap,
            Map<String, String> pricingMethodByMap,
            Map<String, T> lastTransactionByMap,
            List<T> transactions,
            List<ItemSiteHistoryDTO> itemSiteHistoryDTOs,
            boolean increase,
            Function<T, BigDecimal> getQuantity,
            Function<T, BigDecimal> getUnitCost,
            Function<T, BigDecimal> getTotalAmount,
            Function<T, BigDecimal> getStandardCost,
            Function<T, Long> getInvTransactionId
    ) {
        // Xu ly lay hoac tao moi ItemSite
        ItemSiteKey itemKey = convertItemKey(itemSiteKey);

        // Tong amount = sum(total_amount) || sum(qty & cost), 1 so truong hop se chi dieu chinh don gia
        BigDecimal totalAdjustAmount = transactions.stream()
                .map(r -> {
                    // Luong kiem ke
                    if (Set.of(ApplicationConstants.AdjustType.IN.getValue(), ApplicationConstants.AdjustType.AUDIT.getValue())
                            .contains(invHeaderDTO.getType())
                    ) {
                        BigDecimal qty = MapUtils.safe(getQuantity.apply(r));
                        BigDecimal cost = MapUtils.safe(getUnitCost.apply(r));

                        BigDecimal calcQty = qty.compareTo(BigDecimal.ZERO) == 0
                                ? BigDecimal.ONE
                                : qty.abs();

                        return calcQty.multiply(cost);
                    }

                    // Luong truc tiep, hoa don
                    BigDecimal totalAmount = getTotalAmount.apply(r);
                    return MapUtils.safe(totalAmount);
                })
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // Tong quantity
        BigDecimal totalAdjustQty = transactions.stream()
                .map(r -> MapUtils.safe(getQuantity.apply(r)))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<Long> invTransactionIds = transactions.stream().map(getInvTransactionId).toList();
        Map<String, Object> oldData = new HashMap<>();

        ItemSiteDTO itemSiteDTO = itemSiteDTOByMap.get(itemKey.toKey());
        if (ObjectUtils.isEmpty(itemSiteDTO)) {
            ItemSite itemSite = ItemSite.of(context, itemKey.siteCode, itemKey.itemCode, itemKey.unit);
            itemSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());
            itemSiteDTO.setDescription("---> CREATE FROM TRANSACTION ---> ADJUST, TYPE: " + increase);

            // Update available
            BigDecimal totalQtyAvailable = totalAvailableByMap.getOrDefault(itemKey.toKey(), BigDecimal.ZERO);
            itemSiteDTO.setAvailable(totalQtyAvailable);
        } else {
            // Them vao History cu
            oldData = ItemSiteDTO.buildOldData(itemSiteDTO);
        }

        // So luong cu
        BigDecimal oldAvailable = Optional.ofNullable(itemSiteDTO.getAvailable()).orElse(BigDecimal.ZERO);
        // Gia trung binh cu
        BigDecimal oldAvgCost = Optional.ofNullable(itemSiteDTO.getAverageCost()).orElse(BigDecimal.ZERO);
        // Tong gia cu
        BigDecimal oldAmount = oldAvailable.multiply(oldAvgCost);

        // Cap nhap so luong dieu chinh
        // Mau so (So luong moi)
        BigDecimal denominator = increase
                ? oldAvailable.add(totalAdjustQty)
                : oldAvailable.subtract(totalAdjustQty);

        log.warn("---> Average cost calculation: denominator = {}", denominator);

        // Tu so (So tien moi)
        BigDecimal numerator = increase
                ? oldAmount.add(totalAdjustAmount)
                : oldAmount.subtract(totalAdjustAmount);

        log.warn("---> Average cost calculation: numerator = {}", numerator);

        // Tu so / mau so
        BigDecimal totalAmount = denominator.compareTo(BigDecimal.ZERO) == 0
                ? BigDecimal.ZERO
                : numerator.divide(denominator, MathContext.DECIMAL128);

        itemSiteDTO.setAverageCost(totalAmount);
        itemSiteDTO.setStandardCost(totalAmount);
        itemSiteDTO.setAvailable(denominator);

        // Lay lastCost
        BigDecimal lastCost = Optional.ofNullable(lastTransactionByMap.get(itemKey.toKey()))
                .map(getUnitCost)
                .orElse(null);

        // Lay standardCost
        BigDecimal standardCost = Optional.ofNullable(lastTransactionByMap.get(itemKey.toKey()))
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
            itemSiteDTO.setStandardCost(BigDecimal.ZERO);
            itemSiteDTO.setAverageCost(BigDecimal.ZERO);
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
            Map<String, BigDecimal> totalSourceAvailableByMap,
            Map<String, BigDecimal> totalTargetAvailableByMap,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            List<ItemSiteHistoryDTO> histories,
            BigDecimal transactionUnitCost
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

        boolean isDifferentSite = !Objects.equals(sourceKey.siteCode, targetKey.siteCode);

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
            Map<String, BigDecimal> totalAvailableByMap,
            String description,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            List<ItemSiteHistoryDTO> histories,
            ItemSiteKey sourceKey,
            BigDecimal transactionUnitCost
    ) {
        String targetKeyStr = targetKey.toKey();
        ItemSiteDTO targetSiteDTO = itemSiteDTOByMap.get(targetKeyStr);

        // Determine the receipt unit cost
        ItemSiteDTO sourceSiteDTO = itemSiteDTOByMap.get(sourceKey.toKey());

        BigDecimal receiptUnitCost = BigDecimal.ZERO;

        if (sourceSiteDTO != null
                && sourceSiteDTO.getAverageCost() != null
                && sourceSiteDTO.getAverageCost().compareTo(BigDecimal.ZERO) > 0) {
            receiptUnitCost = sourceSiteDTO.getAverageCost();
        } else if (transactionUnitCost != null) {
            receiptUnitCost = transactionUnitCost;
        }

        BigDecimal transferredQty = totalAvailableByMap.getOrDefault(targetKeyStr, BigDecimal.ZERO);
        BigDecimal transferredAmount = transferredQty.multiply(receiptUnitCost);

        BigDecimal newAvailable = transferredQty;
        BigDecimal totalAmount = transferredAmount;

        Map<String, Object> oldData = new HashMap<>();

        if (ObjectUtils.isEmpty(targetSiteDTO)) {
            ItemSite itemSite = ItemSite.of(context, targetKey.siteCode, targetKey.itemCode, targetKey.unit);
            targetSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());
            targetSiteDTO.setDescription(description);
            targetSiteDTO.setAvailable(newAvailable);
        } else {
            oldData = ItemSiteDTO.buildOldData(targetSiteDTO);

            BigDecimal oldAvailable = Optional.ofNullable(targetSiteDTO.getAvailable()).orElse(BigDecimal.ZERO);
            BigDecimal oldAvgCost = Optional.ofNullable(targetSiteDTO.getAverageCost()).orElse(BigDecimal.ZERO);
            BigDecimal oldAmount = oldAvailable.multiply(oldAvgCost);

            totalAmount = totalAmount.add(oldAmount);
            newAvailable = newAvailable.add(oldAvailable);

            targetSiteDTO.setAvailable(newAvailable);
        }

        if (newAvailable.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal amount = totalAmount.divide(newAvailable, MathContext.DECIMAL128);

            targetSiteDTO.setStandardCost(amount);
            targetSiteDTO.setAverageCost(amount);
        } else {
            targetSiteDTO.setStandardCost(BigDecimal.ZERO);
            targetSiteDTO.setAverageCost(BigDecimal.ZERO);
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
            Map<String, BigDecimal> totalAvailableByMap,
            String description,
            boolean increase,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            List<ItemSiteHistoryDTO> histories
    ) {
        String key = itemKey.toKey();
        ItemSiteDTO itemSiteDTO = itemSiteDTOByMap.get(key);

        Map<String, Object> oldData = new HashMap<>();

        BigDecimal quantity = totalAvailableByMap.getOrDefault(key, BigDecimal.ZERO);

        BigDecimal newAvailable = increase
                ? quantity
                : quantity.negate();

        if (ObjectUtils.isEmpty(itemSiteDTO)) {
            ItemSite itemSite = ItemSite.of(context, itemKey.siteCode, itemKey.itemCode, itemKey.unit);
            itemSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());
            itemSiteDTO.setDescription(description);
            itemSiteDTO.setAvailable(newAvailable);
        } else {
            oldData = ItemSiteDTO.buildOldData(itemSiteDTO);

            BigDecimal oldAvailable = Optional.ofNullable(itemSiteDTO.getAvailable())
                    .orElse(BigDecimal.ZERO);

            newAvailable = newAvailable.add(oldAvailable);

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
        BigDecimal requestedQty = Optional.ofNullable(dto.getQuantity()).orElse(BigDecimal.ZERO);
        BigDecimal remainQty = requestedQty;
        String pricingMethod = pricingMethodItemByMap.get(dto.getItemCode());

        List<LotMasterDTO> candidateLots = resolveCandidateLots(
                dto, lotMasterDTOs, pricingMethod, isSync
        );

        for (LotMasterDTO lotMasterDTO : candidateLots) {
            if (remainQty.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }

            BigDecimal available = Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(BigDecimal.ZERO);
            if (available.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            BigDecimal deduct = available.min(remainQty);

            // Giam truoc
            LotMasterDTO oldLotMasterDTO = MapperUtils.copy(lotMasterDTO, new LotMasterDTO());

            // Cap nhap Lot
            BigDecimal newAvailable = available.subtract(deduct);
            lotMasterDTO.setAvailable(newAvailable);

            remainQty = remainQty.subtract(deduct);

            processLotHistories.add(LotHistoryDTO.buildHistory(
                    lotMasterDTO, oldLotMasterDTO, invHeaderDTO, dto,
                    ApplicationConstants.Command.DECREASE.name()
            ));

            lotMasterDTO.setStatus(
                    lotMasterDTO.getAvailable().compareTo(BigDecimal.ZERO) == 0
                            ? ApplicationConstants.STATE_INACTIVE
                            : ApplicationConstants.STATE_ACTIVE
            );

            String description = String.format("- Xuất kho cho phiếu: %s, Số lượng: %s, Ngày: %s",
                    invHeaderDTO.getCode(),
                    deduct,
                    DateUtils.formatDate(Instant.now(), DateUtils.PATTERN_DATE_FORMAT)
            );

            lotMasterDTO.setDescription(description);

            lotMasterDTO.setTotalAmount(
                    newAvailable.multiply(
                            Optional.ofNullable(lotMasterDTO.getUnitCost()).orElse(BigDecimal.ZERO)
                    )
            );

            updateLotMasterDTOByMap.put(lotMasterDTO.getId(), lotMasterDTO);
        }

        if (remainQty.compareTo(BigDecimal.ZERO) > 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.lot_transaction_validate_insufficient_availability_detail,
                    itemWarehouseKey,
                    dto.getLotCode(),
                    requestedQty,
                    remainQty
            );
        }
    }

    private static List<LotMasterDTO> resolveCandidateLots(
            LotTransactionDTO dto,
            List<LotMasterDTO> lotMasterDTOs,
            String pricingMethod,
            boolean isSync
    ) {
        List<LotMasterDTO> lots = Optional.ofNullable(lotMasterDTOs)
                .orElse(Collections.emptyList());

        // Luong sync co co che phan bo rieng va phai giu nguyen hanh vi cu:
        // duoc phep su dung cac LotMaster cung itemWarehouseKey.
        if (isSync) {
            return lots;
        }

        // LotTransaction duoc tao sau khi phan bo FIFO/LIFO/FEFO/AVERAGE va da gan lotCode.
        // Khi da co lotCode, buoc phe duyet chi duoc tru dung LotMaster co code tuong ung.
        if (StringUtils.isNotBlank(dto.getLotCode())) {
            return lots.stream()
                    .filter(lot -> Objects.equals(lot.getCode(), dto.getLotCode()))
                    .toList();
        }

        if (Objects.equals(ApplicationConstants.PricingMethod.LOT.name(), pricingMethod)) {
            return Collections.emptyList();
        }

        List<LotMasterDTO> candidates = new ArrayList<>(lots);
        Comparator<Instant> dateComparator = Comparator.nullsLast(Comparator.naturalOrder());
        Comparator<LotMasterDTO> fifoComparator = Comparator
                .comparing(LotMasterDTO::getReceiverDate, dateComparator)
                .thenComparing(LotMasterDTO::getCreateDate, dateComparator)
                .thenComparing(LotMasterDTO::getCode, Comparator.nullsLast(Comparator.naturalOrder()));

        if (Objects.equals(ApplicationConstants.PricingMethod.LIFO.name(), pricingMethod)) {
            Comparator<Instant> reverseDateComparator = Comparator.nullsLast(Comparator.reverseOrder());
            candidates.sort(
                    Comparator.comparing(LotMasterDTO::getReceiverDate, reverseDateComparator)
                            .thenComparing(LotMasterDTO::getCreateDate, reverseDateComparator)
                            .thenComparing(LotMasterDTO::getCode, Comparator.nullsLast(Comparator.reverseOrder()))
            );
        } else if (Objects.equals(ApplicationConstants.PricingMethod.FEFO.name(), pricingMethod)) {
            candidates.sort(
                    Comparator.comparing(LotMasterDTO::getExpiredDate, dateComparator)
                            .thenComparing(fifoComparator)
            );
        } else {
            // FIFO va AVERAGE deu dung thu tu on dinh khi request khong chi dinh lotCode.
            candidates.sort(fifoComparator);
        }

        return candidates;
    }

    public static String buildKeyItemSite(boolean isCompany, LotTransactionDTO dto) {
        // Group by unit + itemCode + siteCode
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemCode())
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

        // Group by unit + itemCode + siteCode
        return isCompany
                ? StringUtils.buildMultiKey(unit, itemId, "0")
                : StringUtils.buildMultiKey(unit, itemId, siteId);
    }

    public static String buildKeyItemSite(boolean isCompany, InvTransactionDTO dto) {
        // Group by unit + itemCode + siteCode
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemCode(), 0)
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemCode(), dto.getSiteCode());
    }

    public static String buildKeyItemSite(boolean isCompany, LotMasterDTO dto) {
        // Group by unit + itemCode + siteCode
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
                dto.getCode(),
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

    /*public static String buildKeyLotTransaction(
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
    }*/

    public static ItemSiteKey convertItemKey(String itemSiteKey) {
        String[] parts = StringUtils.splitKey(itemSiteKey, 3);

        if (ObjectUtils.isEmpty(parts) || parts.length != 3) {
            throw new IllegalArgumentException("Invalid itemSiteKey: " + itemSiteKey);
        }

        String unit = parts[0];
        String itemCode = parts[1];
        String siteCode = "NULL".equalsIgnoreCase(parts[2])
                ? StringUtils.EMPTY
                : parts[2];

        return new ItemSiteKey(unit, itemCode, siteCode);
    }

    public record ItemSiteKey(
            String unit,
            String itemCode,
            String siteCode
    ) {
        public String toKey() {
            return StringUtils.buildMultiKey(unit, String.valueOf(itemCode), ObjectUtils.isEmpty(siteCode) ? StringUtils.EMPTY : siteCode);
        }
    }

}
