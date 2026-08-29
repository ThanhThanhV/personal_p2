package com.xdp.inv.handler.sync_calculation.common;

import com.xdp.inv.model.ItemSite;
import com.xdp.inv.service.LotService;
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

    /**
     * Kiểm tra snapshot STANDARD_COST mà không làm thay đổi giá thực tế của chứng từ.
     * unitCost/totalAmount luôn mang giá nhập thực tế; standardCost là đường giá độc lập.
     */
    public static void validateStandardCostSnapshot(InvTransactionDTO transaction) {
        if (!ApplicationConstants.PricingMethod.isStandardCost(transaction.getPricingMethod())) {
            return;
        }
        requireStandardCost(transaction.getStandardCost());
    }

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
            ItemSite itemSite = ItemSite.of(context, itemKey.siteId, itemKey.itemId, itemKey.unit);
            itemSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());
            itemSiteDTO.setDescription("---> CREATE FROM TRANSACTION ---> GR");

            // Update available
            BigDecimal totalQtyAvailable = totalAvailableByMap.getOrDefault(itemKey.toKey(), BigDecimal.ZERO);
            if (totalQtyAvailable.compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.item_site_validate_not_enough_quantity,
                        itemKey.toKey());
            }
            itemSiteDTO.setAvailable(totalQtyAvailable);
        } else {
            // Them vao History cu
            oldData = ItemSiteDTO.buildOldData(itemSiteDTO);

            BigDecimal oldAvailable = Optional.ofNullable(itemSiteDTO.getAvailable()).orElse(BigDecimal.ZERO);
            BigDecimal oldAvgCost = Optional.ofNullable(itemSiteDTO.getAverageCost()).orElse(BigDecimal.ZERO);
            WacCalculator.State state = WacCalculator.opening(oldAvailable, oldAvgCost);
            if (totalQty.compareTo(BigDecimal.ZERO) > 0) {
                state = WacCalculator.increase(state, totalQty,
                        totalAmount.divide(totalQty, MathContext.DECIMAL128));
            }
            totalAmount = state.amount();
            newAvailable = state.quantity();

            itemSiteDTO.setAvailable(newAvailable);
        }

        boolean standardCostMethod = ApplicationConstants.PricingMethod.isStandardCost(
                pricingMethodByMap.get(itemKey.toKey()));

        // Mọi phương pháp vẫn duy trì WAC realtime. Standard Cost được quản lý độc lập.
        if (newAvailable.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal amount = totalAmount.divide(newAvailable, MathContext.DECIMAL128);

            itemSiteDTO.setAverageCost(amount);
            if (!standardCostMethod) {
                itemSiteDTO.setStandardCost(amount);
            }
        }

        // Lay lastCost
        BigDecimal lastCost = lastInvTransactionDTO.getUnitCost();

        // Lay standardCost
        BigDecimal standardCost = lastInvTransactionDTO.getStandardCost();

        // Xu ly phuong thuc tinh gia SC
        if (standardCostMethod) {
            itemSiteDTO.setStandardCost(requireStandardCost(standardCost));
        }

        // Xu ly phuong thuc khong tinh gia
        if (isNoCost(pricingMethodByMap, itemKey)) {
            itemSiteDTO.setStandardCost(BigDecimal.ZERO);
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
        boolean createdItemSite = ObjectUtils.isEmpty(itemSiteDTO);

        log.debug("---> [GI][ItemSite] lookup key={} found={} | mapKeys={}",
                itemKey.toKey(), itemSiteDTO != null, itemSiteDTOByMap.keySet());

        if (createdItemSite) {
            log.warn("---> [GI][ItemSite] NOT FOUND → sẽ INSERT mới | siteId={} itemId={} unit={} | CẢNH BÁO: nếu record đã tồn tại sẽ duplicate!",
                    itemKey.siteId, itemKey.itemId, itemKey.unit);
            ItemSite itemSite = ItemSite.of(context, itemKey.siteId, itemKey.itemId, itemKey.unit);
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

            if (newAvailable.compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.item_site_validate_not_enough_quantity,
                        itemKey.toKey());
            }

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
        if (createdItemSite && !pricingMethodByMap.isEmpty()
                && ApplicationConstants.PricingMethod.isStandardCost(pricingMethodByMap.get(itemKey.toKey()))) {
            itemSiteDTO.setStandardCost(requireStandardCost(standardCost));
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
            Function<T, BigDecimal> getUnitCostAtTime,
            Function<T, BigDecimal> getTotalAmount,
            Function<T, BigDecimal> getStandardCost,
            Function<T, Long> getInvTransactionId
    ) {
        // Xu ly lay hoac tao moi ItemSite
        ItemSiteKey itemKey = convertItemKey(itemSiteKey);

        // Tong amount = sum(total_amount) || sum(qty & cost), 1 so truong hop se chi dieu chinh don gia
        boolean standardCostMethod = ApplicationConstants.PricingMethod.isStandardCost(
                pricingMethodByMap.get(itemKey.toKey()));
        boolean manualSpecificCostMethod = ApplicationConstants.PricingMethod.isManualSpecificCost(
                pricingMethodByMap.get(itemKey.toKey()));

        BigDecimal totalAdjustAmount = transactions.stream()
                .map(r -> {
                    // MANUAL_SPECIFIC_COST chỉ thay giá vốn trình bày của chiều xuất.
                    // Giá trị tồn/WAC của ADJ-OUT phải giảm theo giá gốc lớp lô:
                    // amount = ABS(quantity) * unitCostAtTime.
                    if (manualSpecificCostMethod && !increase) {
                        return MapUtils.safe(getQuantity.apply(r)).abs()
                                .multiply(MapUtils.safe(getUnitCostAtTime.apply(r)));
                    }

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
            ItemSite itemSite = ItemSite.of(context, itemKey.siteId, itemKey.itemId, itemKey.unit);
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
        WacCalculator.State state = WacCalculator.opening(oldAvailable, oldAvgCost);
        state = increase
                ? WacCalculator.increaseAmount(state, totalAdjustQty, totalAdjustAmount)
                : WacCalculator.decreaseAmount(state, totalAdjustQty, totalAdjustAmount);
        BigDecimal denominator = state.quantity();

        log.warn("---> Average cost calculation: denominator = {}", denominator);

        // Tu so (So tien moi)
        BigDecimal numerator = state.amount();

        log.warn("---> Average cost calculation: numerator = {}", numerator);

        // Tu so / mau so
        BigDecimal totalAmount = state.averageCost();

        itemSiteDTO.setAverageCost(totalAmount);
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
        if (standardCostMethod) {
            if (increase || itemSiteDTO.getStandardCost() == null) {
                itemSiteDTO.setStandardCost(requireStandardCost(standardCost));
            }
        } else {
            itemSiteDTO.setStandardCost(totalAmount);
        }

        // Xu ly phuong thuc khong tinh gia
        if (isNoCost(pricingMethodByMap, itemKey)) {
            itemSiteDTO.setStandardCost(BigDecimal.ZERO);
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
            BigDecimal transactionUnitCost,
            String pricingMethod,
            BigDecimal standardCost,
            Long invTransactionId
    ) {
        int historyStartIndex = histories.size();
        String documentReference = ObjectUtils.isNotEmpty(invHeaderDTO.getCode())
                ? invHeaderDTO.getCode()
                : ObjectUtils.isNotEmpty(invHeaderDTO.getDocumentNo())
                  ? invHeaderDTO.getDocumentNo()
                  : String.valueOf(invHeaderDTO.getId());

        // SOURCE: giam
        processItemSite(
                context,
                convertItemKey(sourceItemSiteKey),
                invHeaderDTO,
                totalSourceAvailableByMap,
                "Điều chuyển xuất theo phiếu " + documentReference,
                false,
                itemSiteDTOByMap,
                histories
        );

        // TARGET: tang
        ItemSiteKey sourceKey = convertItemKey(sourceItemSiteKey);
        ItemSiteKey targetKey = convertItemKey(targetItemSiteKey);

        boolean isDifferentPricingBucket = !Objects.equals(sourceKey, targetKey);

        if (isDifferentPricingBucket) {
            // Only the receiving pricing bucket recalculates average cost.
            processItemSiteWithCostRecalculation(
                    context,
                    targetKey,
                    invHeaderDTO,
                    totalTargetAvailableByMap,
                    "Điều chuyển nhập và tính lại giá theo phiếu " + documentReference,
                    itemSiteDTOByMap,
                    histories,
                    sourceKey,
                    transactionUnitCost,
                    pricingMethod,
                    standardCost
            );
        } else {
            // Same pricing bucket: transfer only changes storage quantity.
            processItemSite(
                    context,
                    targetKey,
                    invHeaderDTO,
                    totalTargetAvailableByMap,
                    "Điều chuyển nhập theo phiếu " + documentReference,
                    true,
                    itemSiteDTOByMap,
                    histories
            );
        }
        if (invTransactionId != null) {
            histories.subList(historyStartIndex, histories.size())
                    .forEach(history -> history.setTransactionIds(List.of(invTransactionId)));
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
            BigDecimal transactionUnitCost,
            String pricingMethod,
            BigDecimal standardCost
    ) {
        String targetKeyStr = targetKey.toKey();
        ItemSiteDTO targetSiteDTO = itemSiteDTOByMap.get(targetKeyStr);

        // Determine the receipt unit cost
        ItemSiteDTO sourceSiteDTO = itemSiteDTOByMap.get(sourceKey.toKey());

        BigDecimal receiptUnitCost = BigDecimal.ZERO;

        // TRANSFER truyền vào giá bình quân gia quyền của đúng các lớp lot đã
        // phân bổ. Đây phải là nguồn ưu tiên để WAC đích và tổng giá trị chứng
        // từ khớp nhau; averageCost nguồn chỉ là fallback cho dữ liệu legacy.
        if (transactionUnitCost != null) {
            receiptUnitCost = transactionUnitCost;
        } else if (sourceSiteDTO != null
                && sourceSiteDTO.getAverageCost() != null
                && sourceSiteDTO.getAverageCost().compareTo(BigDecimal.ZERO) > 0) {
            receiptUnitCost = sourceSiteDTO.getAverageCost();
        }

        BigDecimal transferredQty = totalAvailableByMap.getOrDefault(targetKeyStr, BigDecimal.ZERO);
        BigDecimal transferredAmount = transferredQty.multiply(receiptUnitCost);

        WacCalculator.State targetState = WacCalculator.opening(BigDecimal.ZERO, BigDecimal.ZERO);

        Map<String, Object> oldData = new HashMap<>();

        boolean createdTargetSite = ObjectUtils.isEmpty(targetSiteDTO);
        if (createdTargetSite) {
            ItemSite itemSite = ItemSite.of(context, targetKey.siteId, targetKey.itemId, targetKey.unit);
            targetSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());
            targetSiteDTO.setDescription(description);
        } else {
            oldData = ItemSiteDTO.buildOldData(targetSiteDTO);

            BigDecimal oldAvailable = Optional.ofNullable(targetSiteDTO.getAvailable()).orElse(BigDecimal.ZERO);
            BigDecimal oldAvgCost = Optional.ofNullable(targetSiteDTO.getAverageCost()).orElse(BigDecimal.ZERO);
            targetState = WacCalculator.opening(oldAvailable, oldAvgCost);
        }

        targetState = WacCalculator.increaseAmount(targetState, transferredQty, transferredAmount);
        targetSiteDTO.setAvailable(targetState.quantity());
        targetSiteDTO.setAverageCost(targetState.averageCost());
        if (ApplicationConstants.PricingMethod.isStandardCost(pricingMethod)) {
            if (createdTargetSite || targetSiteDTO.getStandardCost() == null) {
                targetSiteDTO.setStandardCost(requireStandardCost(standardCost));
            }
        } else {
            targetSiteDTO.setStandardCost(targetState.averageCost());
        }

        ItemSiteHistoryDTO historyDTO = ItemSiteHistoryDTO.buildHistory(invHeaderDTO, targetSiteDTO, oldData, true);
        historyDTO.setQuantity(transferredQty);
        historyDTO.setAvailable(targetState.quantity());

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
            ItemSite itemSite = ItemSite.of(context, itemKey.siteId, itemKey.itemId, itemKey.unit);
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

        if (!increase && newAvailable.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_site_validate_not_enough_quantity,
                    key);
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

    /**
     * Giá chuẩn là cấu hình bắt buộc, không được suy ra từ WAC hoặc giá lô.
     */
    public static BigDecimal requireStandardCost(BigDecimal standardCost) {
        if (standardCost == null || standardCost.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_validate_required_standard_cost);
        }
        return standardCost;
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
            boolean isSourceOther,
            List<LotHistoryDTO> processLotHistories,
            Map<Long, String> pricingMethodItemByMap,
            Map<Long, LotMasterDTO> updateLotMasterDTOByMap
    ) {
        BigDecimal requestedQty = Optional.ofNullable(dto.getQuantity()).orElse(BigDecimal.ZERO);
        BigDecimal remainQty = requestedQty;
        String pricingMethod = pricingMethodItemByMap.get(dto.getItemId());

        List<LotMasterDTO> candidateLots = resolveCandidateLots(
                dto, lotMasterDTOs, pricingMethod, isSourceOther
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
                    dto.getLotId(),
                    requestedQty,
                    remainQty
            );
        }
    }

    static List<LotMasterDTO> resolveCandidateLots(
            LotTransactionDTO dto,
            List<LotMasterDTO> lotMasterDTOs,
            String pricingMethod,
            boolean isSourceOther
    ) {
        List<LotMasterDTO> lots = Optional.ofNullable(lotMasterDTOs)
                .orElse(Collections.emptyList());

        // LotTransaction da duoc gan lotId sau khi phan bo. Buoc phe duyet chi tru dung lot nay.
        if (dto.getLotId() != null) {
            return lots.stream()
                    .filter(lot -> Objects.equals(lot.getId(), dto.getLotId()))
                    .toList();
        }

        // Luong sync chua co lotId duoc phep phan bo tren cac lot cung itemWarehouseKey.
        if (isSourceOther) {
            return lots;
        }

        if (ApplicationConstants.PricingMethod.isSpecificLotSelection(pricingMethod)) {
            return Collections.emptyList();
        }

        List<LotMasterDTO> candidates = new ArrayList<>(lots);
        candidates.sort(LotService.issueComparator(pricingMethod));

        return candidates;
    }

    public static String buildKeyItemSite(boolean isCompany, LotTransactionDTO dto) {
        // Khóa nội bộ dùng ID; code chỉ phục vụ API/hiển thị.
        String unit = dto.getUnit() != null ? dto.getUnit().trim() : null;
        return isCompany
                ? StringUtils.buildMultiKey(unit, dto.getItemId(), 0L)
                : StringUtils.buildMultiKey(unit, dto.getItemId(), dto.getSiteId());
    }

    public static String buildKeyItemSite(boolean isCompany, LotTransactionDTO dto, boolean transfer) {
        String unit = dto.getUnit();
        Long itemId = dto.getItemId();
        Long siteId = dto.getSiteId();

        if (transfer) {
            unit = dto.getLotTransactionTransferDTO().getUnit();
            siteId = dto.getLotTransactionTransferDTO().getSiteId();
        }

        // Group by unit + itemId + siteId
        return isCompany
                ? StringUtils.buildMultiKey(unit, itemId, 0L)
                : StringUtils.buildMultiKey(unit, itemId, siteId);
    }

    public static String buildKeyItemSite(boolean isCompany, InvTransactionDTO dto) {
        // Group by unit + itemId + siteId
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnitBase(), dto.getItemId(), 0L)
                : StringUtils.buildMultiKey(dto.getUnitBase(), dto.getItemId(), dto.getSiteId());
    }

    public static String buildKeyItemSite(boolean isCompany, LotMasterDTO dto) {
        // Group by unit + itemId + siteId
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), 0L)
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
    }

    public static String buildKeyItemWarehouse(LotMasterDTO dto) {
        return StringUtils.buildKey(
                dto.getUnit(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId()
        );
    }

    public static String buildKeyItemWarehouse(LotTransactionDTO dto) {
        return StringUtils.buildKey(
                dto.getUnit(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId()
        );
    }

    public static String buildKeyItemWarehouseSource(LotTransactionDTO dto) {
        return StringUtils.buildKey(
                dto.getUnitBase(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId()
        );
    }

    public static String buildKeyItemWarehouseTarget(
            LotTransactionDTO dto,
            LotTransactionTransferDTO transferDTO
    ) {
        return StringUtils.buildKey(
                dto.getUnit(),
                dto.getItemId(),
                transferDTO.getSiteId(),
                transferDTO.getWarehouseId(),
                transferDTO.getLocationId()
        );
    }

    public static String buildKeyLotMaster(LotMasterDTO dto) {
        return StringUtils.buildKey(
                dto.getId(),
                dto.getUnit(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId()
        );
    }

    public static String buildKeyLotTransaction(LotTransactionDTO dto) {
        return StringUtils.buildKey(
                dto.getLotId(),
                dto.getUnitBase(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId()
        );
    }

    public static ItemSiteKey convertItemKey(String itemSiteKey) {
        try {
            String[] parts = StringUtils.splitKey(itemSiteKey, 3);

            if (ObjectUtils.isEmpty(parts) || parts.length != 3) {
                throw new IllegalArgumentException("Invalid itemSiteKey: " + itemSiteKey);
            }

            String unit = parts[0];
            Long itemId = Long.valueOf(parts[1]);
            Long siteId = "NULL".equalsIgnoreCase(parts[2]) ? 0L : Long.parseLong(parts[2]);

            return new ItemSiteKey(unit, itemId, siteId);
        } catch (Exception e) {
            throw new BusinessException("Failed to convert itemSiteKey: " + itemSiteKey, e);
        }
    }

    public record ItemSiteKey(
            String unit,
            Long itemId,
            Long siteId
    ) {
        public String toKey() {
            return StringUtils.buildMultiKey(unit, String.valueOf(itemId), siteId == null ? 0L : siteId);
        }
    }

}
