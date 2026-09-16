package com.xdp.inv.service;

import com.xdp.inv.dto.request.LotPickItem;
import com.xdp.inv.dto.request.LotPickRequest;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.utils.MapUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Service xử lý xuất kho (GI - Goods Issue) với logic:
 * 1. Tính toán số lượng theo đơn vị cơ sở
 * 2. Kiểm tra tồn kho
 * 3. Tính toán lot allocation theo phương pháp tính giá
 * 4. Tạo/cập nhật LotTransaction
 * 5. Cập nhật ItemWarehouse (allocated, available)
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class GoodsIssueService {

    private final ItemExchangeService itemExchangeService;
    private final ItemWarehouseRepo itemWarehouseRepo;
    private final LotMasterRepo lotMasterRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final ItemSiteRepo itemSiteRepo;
    private final SiteClient siteClient;
    private final WarehouseRepo warehouseRepo;

    /**
     * Xử lý xuất kho cho InvTransaction với transaction type = "GI"
     *
     * @param context        RequestContext
     * @param item           Item object
     * @param invTransaction InvTransaction cần xử lý
     */
    @Transactional
    public void processGoodsIssue(RequestContext context, Item item, InvTransaction invTransaction) {
        log.info("Processing goods issue for InvTransaction: {}, Item: {}, Quantity: {}",
                invTransaction.getId(), invTransaction.getItemId(), invTransaction.getQuantity());

        try {
            // 1. Tính toán số lượng theo đơn vị cơ sở
            BigDecimal baseQuantity = itemExchangeService.calculateBaseQuantity(context, invTransaction);
            log.debug("Converted quantity to base unit: {} {}", baseQuantity, item.getUnit());

            // 2. Kiểm tra và xử lý update case (nếu có LotTransaction cũ)
            boolean needsRecalculation = handleUpdateCase(context, item, invTransaction, baseQuantity);

            // Nếu cần tính toán lại (create mới hoặc update với số lượng khác)
            if (needsRecalculation) {
                // 3. Kiểm tra tồn kho
                validateInventoryAvailability(context, item, invTransaction, baseQuantity);

                // 4. Tìm kiếm và tính toán lot allocation
                List<LotAllocationResult> lotAllocations = calculateLotAllocation(context, item, invTransaction, baseQuantity);

                // 5. Tạo/cập nhật LotTransaction
                createOrUpdateLotTransactions(context, item, invTransaction, lotAllocations);

                // 6. Cập nhật ItemWarehouse
                updateItemWarehouse(context, item, invTransaction, baseQuantity);
            }

            log.info("Successfully processed goods issue for InvTransaction: {}", invTransaction.getId());

        } catch (Exception e) {
            log.error("Error processing goods issue for InvTransaction {}: {}", invTransaction.getId(), e.getMessage(), e);
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid,
                    "Failed to process goods issue: " + e.getMessage());
        }
    }


    /**
     * Tính toán và thực hiện PICK lot cho đơn mua hàng
     *
     * @param context RequestContext
     * @param request LotPickRequest
     * @return LotPickResponse
     */
    @Transactional(readOnly = true)
    public List<LotPickItem> calculateLotPick(RequestContext context, LotPickRequest request) {
        if (request == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        if (request.getItemCode() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_item_id_required);
        }
        if (request.getWarehouseCode() == null || request.getSiteCode() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        if (request.getQuantity() == null || request.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_quantity_required);
        }

        try {
            // 1) Determine base unit and convert requested quantity if needed
            Optional<ItemDTO> itemOpt = itemExchangeService.getItemWithExchanges(context, request.getItemCode());
            if (itemOpt.isEmpty()) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
            }
            ItemDTO itemInfo = itemOpt.get();
            var site = siteClient.getMapByCodes(context, Set.of(request.getSiteCode())).get(request.getSiteCode());
            Warehouse warehouse = warehouseRepo.findByCompanyIdAndCode(context.getCompanyId(), request.getWarehouseCode())
                    .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.request_invalid));
            if (site == null || !Objects.equals(site.getId(), warehouse.getSiteId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
            }
            request.setItemId(itemInfo.getId());
            request.setSiteId(site.getId());
            request.setWarehouseId(warehouse.getId());
            String baseUnit = itemInfo.getUnit();
            String requestUnit = request.getUnit();

            BigDecimal requiredQuantity = request.getQuantity();
            if (requestUnit != null && baseUnit != null && !Objects.equals(requestUnit, baseUnit)) {
                requiredQuantity = itemExchangeService.convertQuantity(
                        context,
                        request.getItemCode(),
                        requestUnit,
                        baseUnit,
                        request.getQuantity()
                );
                if (requiredQuantity == null || requiredQuantity.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid,
                            "Failed to convert quantity to base unit");
                }
            }

            // 2) Validate warehouse availability in base unit
            Optional<ItemWarehouse> itemWarehouseOpt = itemWarehouseRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnit(
                    context.getCompanyId(),
                    request.getSiteId(),
                    request.getWarehouseId(),
                    request.getItemId(),
                    baseUnit
            );
            if (itemWarehouseOpt.isEmpty()) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
            }
            BigDecimal available = itemWarehouseOpt.get().getAvailable() != null
                    ? itemWarehouseOpt.get().getAvailable() : BigDecimal.ZERO;
            BigDecimal pickQuantity = BigDecimal.ZERO;
            if (request.getTransactionId() != null) {
                pickQuantity = getLotTransactionService().getPickQuantity(context, request.getTransactionId());
                available = available.add(pickQuantity);
            }

            if (available.compareTo(requiredQuantity) < 0) {
                throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid,
                        String.format("Insufficient inventory. Required: %s, Available: %s", requiredQuantity, available));
            }
            // 3) Find available lots by allocation method (FIFO/FEFO) in base unit
            String method = itemInfo.getPricingMethod() != null ? itemInfo.getPricingMethod().toUpperCase() : "FIFO";
            // API này chỉ tính danh sách lot gợi ý cho người dùng. Với LOT, việc bắt buộc
            // chọn lot đích danh được validate khi tạo/xử lý giao dịch, không chặn ở bước gợi ý.
            List<LotMaster> availableLots = sortLotsForIssue(
                    lotMasterRepo.findAvailableLotsForAllocationByIds(
                            context.getCompanyId(), request.getItemId(), baseUnit,
                            request.getWarehouseId(), request.getSiteId(),
                            ApplicationConstants.ENTITY_ACTIVE
                    ).stream()
                            .filter(lot -> LotService.isNotExpired(
                                    lot.getExpiredDate(), businessTime(context)))
                            .toList(),
                    method
            );
            if (availableLots.isEmpty()) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
            }

            // 4) Get item price from ItemSite based on pricing method
            BigDecimal itemPrice = getItemPriceFromItemSite(context, request.getItemCode(), request.getSiteCode(), baseUnit, itemInfo.getPricingMethod());

            // 5) Calculate pick items with price
            List<LotPickItem> pickItems = new ArrayList<>();
            BigDecimal remaining = requiredQuantity;
            for (LotMaster lot : availableLots) {
                if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                    break;
                }
                BigDecimal lotAvailable = lot.getAvailable() != null ? lot.getAvailable() : BigDecimal.ZERO;
                if (lotAvailable.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                BigDecimal pickQty = remaining.min(lotAvailable);
                LotPickItem pickItem = LotPickItem.of(lot, lotAvailable, pickQty);
                // Override unit cost with ItemSite price if available
                if (isSitePricedMethod(method) && itemPrice != null) {
                    pickItem.setUnitCost(itemPrice);
                }
                pickItems.add(pickItem);
                remaining = remaining.subtract(pickQty);
            }
            return pickItems;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Error calculating lot pick: {}", e.getMessage(), e);
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid, e.getMessage());
        }
    }

    /**
     * Lấy giá item từ ItemSite theo phương pháp tính giá
     */
    private BigDecimal getItemPriceFromItemSite(RequestContext context, String itemCode, String siteCode, String unit, String pricingMethod) {
        Optional<ItemDTO> item = itemExchangeService.getItemWithExchanges(context, itemCode);
        var site = siteClient.getMapByCodes(context, Set.of(siteCode)).get(siteCode);
        if (item.isEmpty() || site == null) {
            return null;
        }
        return getItemPriceFromItemSite(
                context, item.get().getId(), site.getId(), unit, pricingMethod);
    }

    private BigDecimal getItemPriceFromItemSite(
            RequestContext context,
            Long itemId,
            Long siteId,
            String unit,
            String pricingMethod
    ) {
        try {
            Optional<ItemSite> itemSiteOpt = itemSiteRepo.findByCompanyIdAndSiteIdAndItemIdAndUnit(
                    context.getCompanyId(), siteId, itemId, unit);

            if (itemSiteOpt.isEmpty()) {
                log.debug("ItemSite not found for itemId {} at siteId {} with unit {}", itemId, siteId, unit);
                return null;
            }

            ItemSite itemSite = itemSiteOpt.get();
            String method = pricingMethod != null
                    ? pricingMethod.trim().toUpperCase(Locale.ROOT)
                    : ApplicationConstants.PricingMethod.FIFO.getValue();
            ApplicationConstants.PricingMethod pricingMethodType =
                    ApplicationConstants.PricingMethod.fromValue(method);

            return switch (pricingMethodType) {
                case NO_COST -> BigDecimal.ZERO;
                case STANDARD_COST -> itemSite.getStandardCost();
                case MOVING_AVERAGE, AVERAGE_PERIOD -> itemSite.getAverageCost();
                // MANUAL_SPECIFIC_COST không lấy giá từ ItemSite; giá cuối cùng do transaction truyền vào.
                case FIFO, LIFO, FEFO, LOT, MANUAL_SPECIFIC_COST -> itemSite.getLastCost();
            };
        } catch (Exception e) {
            log.error("Error getting item price from ItemSite for itemId {}: {}", itemId, e.getMessage(), e);
            return null;
        }
    }

    /**
     * Hủy 1 item GI: hoàn lại allocated ở ItemWarehouse và chuyển LotTransaction sang CANCELLED
     */
    @Transactional
    public Map<String, Object> cancelGoodsIssueItem(RequestContext context, InvHeader invHeader, InvTransaction invTransaction) {
        try {
            // 1) Tìm các reservation hiện tại theo header + transaction
            List<LotTransaction> existingReservations = lotTransactionRepo.findByInvHeaderAndInvTransactionId(
                    context.getCompanyId(), invHeader.getId(), invTransaction.getId());

            if (existingReservations.isEmpty()) {
                return Map.of("message", "No reservations found to cancel", "cancelledCount", 0);
            }

            // 2) Gom nhóm để hoàn lại allocated theo item/warehouse/site/unit
            Map<StockKey, BigDecimal> allocatedReductions = new HashMap<>();
            for (LotTransaction reservation : existingReservations) {
                if (!ApplicationConstants.STATUS_NEW.equals(reservation.getStatus())) {
                    continue;
                }
                StockKey key = new StockKey(
                        reservation.getItemId(), reservation.getSiteId(),
                        reservation.getWarehouseId(), reservation.getUnit());
                allocatedReductions.merge(key, reservation.getQuantity(), BigDecimal::add);
            }

            // 3) Cập nhật ItemWarehouse (giảm allocated)
            for (Map.Entry<StockKey, BigDecimal> entry : allocatedReductions.entrySet()) {
                StockKey key = entry.getKey();
                BigDecimal quantity = entry.getValue();

                updateItemWarehouseAllocated(
                        context, key.itemId(), key.siteId(), key.warehouseId(),
                        key.unit(), quantity, false);
            }

            // 4) Cập nhật trạng thái reservation -> CANCELLED
            int affected = 0;
            for (LotTransaction reservation : existingReservations) {
                if (ApplicationConstants.STATUS_NEW.equals(reservation.getStatus())) {
                    reservation.updateStatus(ApplicationConstants.STATUS_CANCELLED, "Cancelled by GI item");
                    affected++;
                }
            }
            if (affected > 0) {
                lotTransactionRepo.saveAll(existingReservations);
            }

            return Map.of(
                    "message", "Reservations cancelled successfully",
                    "cancelledCount", affected,
                    "totalQuantity", existingReservations.stream()
                            .map(x -> MapUtils.safe(x.getQuantity()))
                            .reduce(BigDecimal.ZERO, BigDecimal::add)
            );
        } catch (Exception e) {
            log.error("Error cancelling GI item reservations: {}", e.getMessage(), e);
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid,
                    "Failed to cancel GI item: " + e.getMessage());
        }
    }

    /**
     * Cập nhật allocated của ItemWarehouse, có xử lý chuyển đổi đơn vị về đơn vị cơ sở trước khi cập nhật
     */
    private void updateItemWarehouseAllocated(RequestContext context,
                                              Long itemId,
                                              Long siteId,
                                              Long warehouseId,
                                              String unit,
                                              BigDecimal quantity,
                                              boolean isAdd) {
        if (quantity == null || quantity.abs().compareTo(ApplicationConstants.EPSILON) < 0) {
            return;
        }

        try {
            Optional<ItemDTO> itemResponseOpt = itemExchangeService.getItemWithExchanges(context, itemId);
            if (itemResponseOpt.isEmpty()) {
                log.warn("Item not found for warehouse allocation update: {}", itemId);
                return;
            }

            ItemDTO itemResponse = itemResponseOpt.get();
            String baseUnit = itemResponse.getUnit();
            String requestUnit = unit;

            String warehouseUnit = baseUnit;
            BigDecimal adjustedQuantity = quantity;

            if (requestUnit != null && baseUnit != null && !Objects.equals(requestUnit, baseUnit)) {
                adjustedQuantity = itemExchangeService.convertQuantity(
                        context, itemResponse.getCode(), requestUnit, baseUnit, quantity);
                if (adjustedQuantity == null || adjustedQuantity.compareTo(BigDecimal.ZERO) <= 0) {
                    log.warn("Failed to convert quantity for warehouse allocation. Using original unit {}.", requestUnit);
                    adjustedQuantity = quantity;
                    warehouseUnit = requestUnit;
                }
            }

            Optional<ItemWarehouse> itemWarehouseOpt =
                    itemWarehouseRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnit(
                            context.getCompanyId(), siteId, warehouseId, itemId, warehouseUnit);
            if (itemWarehouseOpt.isPresent()) {
                ItemWarehouse iw = itemWarehouseOpt.get();
                BigDecimal currentAllocated = iw.getAllocated() != null ? iw.getAllocated() : BigDecimal.ZERO;
                BigDecimal newAllocated = isAdd ? currentAllocated.add(adjustedQuantity) : currentAllocated.subtract(adjustedQuantity);
                newAllocated = newAllocated.max(BigDecimal.ZERO);
                iw.setAllocated(newAllocated);
                iw.setUpdateBy(context.getRequester());
                iw.setModifiedDate(context.getRequestTime());
                BigDecimal onHand = iw.getOnHand() != null ? iw.getOnHand() : BigDecimal.ZERO;
                iw.setAvailable(onHand.subtract(newAllocated));
                itemWarehouseRepo.save(iw);
            } else {
                log.warn("ItemWarehouse not found for allocated update: cid={}, site={}, wh={}, item={}, unit={}",
                        context.getCompanyId(), siteId, warehouseId, itemId, warehouseUnit);
            }
        } catch (Exception e) {
            log.error("Error updating ItemWarehouse allocated quantity: {}", e.getMessage(), e);
        }
    }

    /**
     * Hủy toàn bộ phiếu xuất hàng (theo InvHeader):
     * - Hoàn lại allocated ở ItemWarehouse cho tất cả reservation còn NEW
     * - Chuyển toàn bộ LotTransaction liên quan sang trạng thái CANCELLED
     */
    @Transactional
    public Map<String, Object> cancelGoodsIssue(RequestContext context, Long invHeaderId, String reason) {
        try {
            // 1) Lấy tất cả reservation theo invHeader ở trạng thái NEW
            List<LotTransaction> reservedActions = lotTransactionRepo.findByInvHeaderAndPickStatus(
                    context.getCompanyId(), invHeaderId, ApplicationConstants.STATUS_NEW);

            if (reservedActions.isEmpty()) {
                return Map.of("processedCount", 0, "message", "Không có reservation nào để hủy");
            }

            // 2) Gom nhóm để hoàn lại allocated theo item/warehouse/site/unit
            Map<StockKey, BigDecimal> allocatedReductions = new HashMap<>();
            for (LotTransaction action : reservedActions) {
                StockKey key = new StockKey(
                        action.getItemId(), action.getSiteId(), action.getWarehouseId(), action.getUnit());
                allocatedReductions.merge(key, action.getQuantity(), BigDecimal::add);
            }

            // 3) Cập nhật ItemWarehouse allocated (trừ allocated vì hủy)
            for (Map.Entry<StockKey, BigDecimal> entry : allocatedReductions.entrySet()) {
                StockKey key = entry.getKey();
                BigDecimal quantity = entry.getValue();
                updateItemWarehouseAllocated(
                        context, key.itemId(), key.siteId(), key.warehouseId(),
                        key.unit(), quantity, false);
            }

            // 4) Chuyển trạng thái reservation -> CANCELLED
            for (LotTransaction action : reservedActions) {
                action.updateStatus(ApplicationConstants.STATUS_CANCELLED, reason != null ? reason : "Cancelled GI header");
            }

            lotTransactionRepo.saveAll(reservedActions);

            Map<String, Object> result = new HashMap<>();
            result.put("processedCount", reservedActions.size());
            result.put(
                    "totalQuantity",
                    reservedActions.stream()
                            .map(x -> MapUtils.safe(x.getQuantity()))
                            .reduce(BigDecimal.ZERO, BigDecimal::add)
            );
            return result;
        } catch (Exception e) {
            log.error("Error cancelling goods issue for header {}: {}", invHeaderId, e.getMessage(), e);
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid,
                    "Failed to cancel goods issue: " + e.getMessage());
        }
    }


    /**
     * Xử lý trường hợp update InvTransaction - tính toán chênh lệch và cập nhật
     *
     * @return true nếu cần tính toán lại, false nếu không cần
     */
    private boolean handleUpdateCase(RequestContext context, Item item,
                                     InvTransaction invTransaction, BigDecimal newBaseQuantity) {
        // Tìm tất cả LotTransaction cũ cho InvTransaction này
        List<LotTransaction> existingLotTransactions = lotTransactionRepo.findByInvHeaderAndInvTransactionId(
                context.getCompanyId(),
                invTransaction.getInvHeaderId(),
                invTransaction.getId()
        );

        if (!existingLotTransactions.isEmpty()) {
            log.info("Found {} existing LotTransactions for update case", existingLotTransactions.size());

            // Tính tổng số lượng cũ đã được allocate
            BigDecimal oldTotalAllocated = existingLotTransactions.stream()
                    .map(x -> MapUtils.safe(x.getQuantity()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            log.debug("Old allocated quantity: {}, New required quantity: {}", oldTotalAllocated, newBaseQuantity);

            // Nếu số lượng mới khác số lượng cũ, cần xử lý chênh lệch
            if (!Objects.equals(oldTotalAllocated, newBaseQuantity)) {
                BigDecimal quantityDifference = newBaseQuantity.subtract(oldTotalAllocated);

                if (quantityDifference.compareTo(BigDecimal.ZERO) > 0) {
                    // Cần thêm số lượng
                    log.info("Need to allocate additional quantity: {}", quantityDifference);
                    handleQuantityIncrease(context, item, invTransaction, quantityDifference);
                } else {
                    // Cần giảm số lượng
                    log.info("Need to reduce allocated quantity: {}", quantityDifference.abs());

                    handleQuantityDecrease(
                            context,
                            item,
                            invTransaction,
                            existingLotTransactions,
                            quantityDifference.abs()
                    );
                }

                // Cập nhật ItemWarehouse với chênh lệch
                updateItemWarehouseDifference(context, item, invTransaction, quantityDifference);

                return false; // Đã xử lý xong, không cần tính toán lại
            } else {
                // Nếu số lượng không thay đổi, không cần làm gì thêm
                log.info("Quantity unchanged ({}), no need to recalculate allocation", newBaseQuantity);
                return false; // Không cần tính toán lại
            }
        }

        // Không có LotTransaction cũ, cần tính toán mới
        return true;
    }

    /**
     * Xử lý tăng số lượng - tìm lot khả dụng và tạo LotTransaction mới
     */
    private void handleQuantityIncrease(RequestContext context, Item item, InvTransaction invTransaction, BigDecimal additionalQuantity) {
        // Tìm lot khả dụng cho số lượng cần thêm
        List<LotMaster> availableLots = sortLotsForIssue(lotMasterRepo.findAvailableLotsForAllocationByIds(
                context.getCompanyId(),
                invTransaction.getItemId(),
                item.getUnit(),
                invTransaction.getWarehouseId(),
                invTransaction.getSiteId(),
                ApplicationConstants.ENTITY_ACTIVE
        ).stream().filter(lot -> LotService.isNotExpired(
                lot.getExpiredDate(), businessTime(context))).toList(),
                resolvePricingMethod(item, invTransaction));

        if (availableLots.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
        }

        // Tính toán allocation cho số lượng cần thêm
        List<LotAllocationResult> additionalAllocations = performLotAllocation(
                availableLots, new ArrayList<>(), additionalQuantity);
        applyIssueCost(context, item, invTransaction, additionalAllocations);

        // Tạo LotTransaction mới cho số lượng thêm
        List<LotTransaction> newLotTransactions = new ArrayList<>();
        for (LotAllocationResult allocation : additionalAllocations) {
            LotTransaction lotTransaction = LotTransaction.createReserve(
                    context, invTransaction, item, allocation.getLotId(),
                    allocation.getAllocateQuantity(), allocation.getUnitCost()
            );
            newLotTransactions.add(lotTransaction);
        }

        if (!newLotTransactions.isEmpty()) {
            lotTransactionRepo.saveAll(newLotTransactions);
            log.info("Created {} new LotTransactions for additional quantity: {}",
                    newLotTransactions.size(), additionalQuantity);
        }
    }

    /**
     * Xử lý giảm số lượng - cập nhật hoặc xóa LotTransaction hiện tại
     */
    private void handleQuantityDecrease(RequestContext context, Item item, InvTransaction invTransaction,
                                        List<LotTransaction> existingLotTransactions, BigDecimal reduceQuantity) {
        BigDecimal remainingToReduce = reduceQuantity;

        // Sắp xếp theo thứ tự để giảm (có thể theo LIFO hoặc FIFO)
        existingLotTransactions.sort(Comparator.comparing(LotTransaction::getCreateDate).reversed()); // LIFO

        List<LotTransaction> toUpdate = new ArrayList<>();
        List<LotTransaction> toDelete = new ArrayList<>();

        for (LotTransaction lotTransaction : existingLotTransactions) {
            if (remainingToReduce.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }
            BigDecimal currentQuantity = lotTransaction.getQuantity();
            if (currentQuantity.compareTo(remainingToReduce) <= 0) {
                // Xóa LotTransaction này hoàn toàn
                toDelete.add(lotTransaction);
                remainingToReduce = remainingToReduce.subtract(currentQuantity);
            } else {
                // Giảm số lượng của LotTransaction này
                lotTransaction.setQuantity(currentQuantity.subtract(remainingToReduce));
                lotTransaction.setUpdateBy(context.getRequester());
                lotTransaction.setModifiedDate(context.getRequestTime());
                toUpdate.add(lotTransaction);
                remainingToReduce = BigDecimal.ZERO;
            }
        }

        // Thực hiện cập nhật database
        if (!toUpdate.isEmpty()) {
            lotTransactionRepo.saveAll(toUpdate);
            log.info("Updated {} LotTransactions for quantity reduction", toUpdate.size());
        }

        if (!toDelete.isEmpty()) {
            lotTransactionRepo.deleteAll(toDelete);
            log.info("Deleted {} LotTransactions for quantity reduction", toDelete.size());
        }
    }

    /**
     * Cập nhật ItemWarehouse với chênh lệch số lượng
     */
    private void updateItemWarehouseDifference(RequestContext context, Item item,
                                               InvTransaction invTransaction, BigDecimal quantityDifference) {
        Optional<ItemWarehouse> itemWarehouseOpt = itemWarehouseRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnit(
                context.getCompanyId(),
                invTransaction.getSiteId(),
                invTransaction.getWarehouseId(),
                invTransaction.getItemId(),
                item.getUnit()
        );

        if (itemWarehouseOpt.isPresent()) {
            ItemWarehouse itemWarehouse = itemWarehouseOpt.get();
            // Cập nhật allocated quantity với chênh lệch
            BigDecimal currentAllocated = itemWarehouse.getAllocated() != null ? itemWarehouse.getAllocated() : BigDecimal.ZERO;
            BigDecimal newAllocated = currentAllocated.add(quantityDifference);
            newAllocated = newAllocated.max(BigDecimal.ZERO);

            itemWarehouse.setAllocated(newAllocated);
            itemWarehouse.setUpdateBy(context.getRequester());
            itemWarehouse.setModifiedDate(context.getRequestTime());

            // Tính lại available = onHand - allocated
            BigDecimal onHand = itemWarehouse.getOnHand() != null ? itemWarehouse.getOnHand() : BigDecimal.ZERO;
            itemWarehouse.setAvailable(onHand.subtract(newAllocated));

            itemWarehouseRepo.save(itemWarehouse);

            log.debug("Updated ItemWarehouse with difference for item {}: allocated {} -> {}, available {} -> {}",
                    invTransaction.getItemId(), currentAllocated, newAllocated,
                    itemWarehouse.getAvailable().subtract(quantityDifference), itemWarehouse.getAvailable());
        }
    }

    /**
     * Kiểm tra tồn kho có đủ không
     */
    private void validateInventoryAvailability(RequestContext context, Item item, InvTransaction invTransaction, BigDecimal requiredQuantity) {
        // Tìm ItemWarehouse record
        Optional<ItemWarehouse> itemWarehouseOpt = itemWarehouseRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnit(
                context.getCompanyId(),
                invTransaction.getSiteId(),
                invTransaction.getWarehouseId(),
                invTransaction.getItemId(),
                item.getUnit()
        );

        if (itemWarehouseOpt.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
        }

        ItemWarehouse itemWarehouse = itemWarehouseOpt.get();
        BigDecimal availableQuantity = itemWarehouse.getAvailable() != null ? itemWarehouse.getAvailable() : BigDecimal.ZERO;

        if (availableQuantity.compareTo(requiredQuantity) < 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid,
                    String.format("Insufficient inventory. Required: %s, Available: %s", requiredQuantity, availableQuantity));
        }

        log.debug("Inventory validation passed. Available: {}, Required: {}", availableQuantity, requiredQuantity);
    }

    /**
     * Tính toán lot allocation theo phương pháp tính giá
     */
    private List<LotAllocationResult> calculateLotAllocation(RequestContext context, Item item,
                                                             InvTransaction invTransaction, BigDecimal requiredQuantity) {
        // Tìm tất cả LotTransaction với status = 5 (NEW) cho item này
        List<LotTransaction> existingReservations = lotTransactionRepo.findByInvHeaderAndPickStatus(
                context.getCompanyId(),
                invTransaction.getInvHeaderId(),
                ApplicationConstants.STATUS_NEW
        );
        // Tìm các lot khả dụng
        List<LotMaster> availableLots = getAvailableLotsForPick(context, item, invTransaction);
        if (availableLots.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
        }
        // Tính toán allocation
        List<LotAllocationResult> allocations = performLotAllocation(
                availableLots, existingReservations, requiredQuantity);
        applyIssueCost(context, item, invTransaction, allocations);
        return allocations;
    }


    private List<LotMaster> getAvailableLotsForPick(RequestContext context, Item item, InvTransaction invTransaction) {
        String method = resolvePricingMethod(item, invTransaction);
        List<LotMaster> results = lotMasterRepo.findAvailableLotsForAllocationByIds(
                context.getCompanyId(),
                invTransaction.getItemId(),
                item.getUnit(),
                invTransaction.getWarehouseId(),
                invTransaction.getSiteId(),
                ApplicationConstants.ENTITY_ACTIVE
        ).stream().filter(lot -> LotService.isNotExpired(
                lot.getExpiredDate(), businessTime(context))).toList();

        if (ApplicationConstants.PricingMethod.isSpecificLotSelection(method)) {
            if (invTransaction.getLotId() == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_found);
            }
            results = results.stream()
                    .filter(lot -> Objects.equals(lot.getId(), invTransaction.getLotId()))
                    .toList();
        }

        return sortLotsForIssue(results, method);
    }

    private static Instant businessTime(RequestContext context) {
        return context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
    }

    private void applyIssueCost(
            RequestContext context,
            Item item,
            InvTransaction transaction,
            List<LotAllocationResult> allocations
    ) {
        String method = resolvePricingMethod(item, transaction);
        if (ApplicationConstants.PricingMethod.isManualSpecificCost(method)) {
            BigDecimal manualCost = transaction.getUnitCost();
            if (manualCost != null && manualCost.compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_unit_cost_required);
            }
            if (manualCost != null && manualCost.compareTo(BigDecimal.ZERO) > 0) {
                allocations.forEach(allocation -> allocation.setUnitCost(manualCost));
            }
            return;
        }
        if (!isSitePricedMethod(method)) {
            return;
        }

        BigDecimal issueCost = getItemPriceFromItemSite(
                context, transaction.getItemId(), transaction.getSiteId(), item.getUnit(), method);
        if (issueCost == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_site_validate_not_found);
        }
        allocations.forEach(allocation -> allocation.setUnitCost(issueCost));
    }

    private static String resolvePricingMethod(Item item, InvTransaction transaction) {
        String method = transaction.getPricingMethod() != null
                ? transaction.getPricingMethod()
                : item.getPricingMethod();
        return method == null ? ApplicationConstants.PricingMethod.FIFO.name()
                : method.toUpperCase(Locale.ROOT);
    }

    private static boolean isSitePricedMethod(String method) {
        return ApplicationConstants.PricingMethod.isAverage(method)
                || ApplicationConstants.PricingMethod.isStandardCost(method)
                || ApplicationConstants.PricingMethod.NO_COST.name().equals(method);
    }

    static List<LotMaster> sortLotsForIssue(List<LotMaster> lots, String pricingMethod) {
        Comparator<Instant> ascendingDate = Comparator.nullsLast(Comparator.naturalOrder());
        Comparator<Instant> descendingDate = Comparator.nullsLast(Comparator.reverseOrder());
        Comparator<Long> ascendingId = Comparator.nullsLast(Comparator.naturalOrder());
        Comparator<Long> descendingId = Comparator.nullsLast(Comparator.reverseOrder());
        Comparator<LotMaster> fifo = Comparator
                .comparing(LotMaster::getReceiverDate, ascendingDate)
                .thenComparing(LotMaster::getCreateDate, ascendingDate)
                .thenComparing(LotMaster::getId, ascendingId);
        Comparator<LotMaster> lifo = Comparator
                .comparing(LotMaster::getReceiverDate, descendingDate)
                .thenComparing(LotMaster::getCreateDate, descendingDate)
                .thenComparing(LotMaster::getId, descendingId);

        ApplicationConstants.PricingMethod method = ApplicationConstants.PricingMethod.fromValue(
                pricingMethod.trim().toUpperCase(Locale.ROOT));
        Comparator<LotMaster> comparator = switch (method) {
            case FEFO -> Comparator.comparing(LotMaster::getExpiredDate, ascendingDate)
                    .thenComparing(fifo);
            case LIFO -> lifo;
            default -> fifo;
        };
        return lots.stream().sorted(comparator).toList();
    }


    /**
     * Thực hiện tính toán lot allocation
     */
    private List<LotAllocationResult> performLotAllocation(List<LotMaster> availableLots,
                                                           List<LotTransaction> existingReservations,
                                                           BigDecimal requiredQuantity) {
        List<LotAllocationResult> allocations = new ArrayList<>();
        BigDecimal remainingQuantity = requiredQuantity;
        // Tạo map để track số lượng đã reserve cho từng lot
        Map<Long, BigDecimal> reservedByLot = existingReservations.stream()
                .collect(Collectors.groupingBy(
                        LotTransaction::getLotId,
                        Collectors.mapping(
                                x -> MapUtils.safe(x.getQuantity()),
                                Collectors.reducing(BigDecimal.ZERO, BigDecimal::add)
                        )
                ));

        for (LotMaster lot : availableLots) {
            if (remainingQuantity.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }

            // Tính số lượng khả dụng thực tế (available - reserved)
            BigDecimal reservedQuantity = reservedByLot.getOrDefault(lot.getId(), BigDecimal.ZERO);
            BigDecimal actualAvailable = lot.getAvailable().subtract(reservedQuantity);

            if (actualAvailable.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            // Tính số lượng cần allocate từ lot này
            BigDecimal allocateQuantity = remainingQuantity.min(actualAvailable);

            LotAllocationResult allocation = new LotAllocationResult();
            allocation.setLotId(lot.getId());
            allocation.setAvailableQuantity(actualAvailable);
            allocation.setAllocateQuantity(allocateQuantity);
            allocation.setUnitCost(lot.getUnitCost());
            allocation.setOriginalLotUnitCost(lot.getUnitCost());
            allocation.setExpiredDate(lot.getExpiredDate());
            allocation.setReceiverDate(lot.getReceiverDate());

            allocations.add(allocation);
            remainingQuantity = remainingQuantity.subtract(allocateQuantity);
        }

        if (remainingQuantity.compareTo(BigDecimal.ZERO) > 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid,
                    String.format("Insufficient lot availability. Remaining required: %s", remainingQuantity));
        }

        return allocations;
    }

    /**
     * Tạo hoặc cập nhật LotTransaction
     */
    private void createOrUpdateLotTransactions(RequestContext context, Item item, InvTransaction invTransaction, List<LotAllocationResult> allocations) {
        List<LotTransaction> lotTransactions = new ArrayList<>();

        for (LotAllocationResult allocation : allocations) {
            // Kiểm tra xem đã có LotTransaction cho lot này chưa
            List<LotTransaction> existingTransactions = lotTransactionRepo.findByInvHeaderAndInvTransactionId(
                    context.getCompanyId(),
                    invTransaction.getInvHeaderId(),
                    invTransaction.getId()
            );

            Optional<LotTransaction> existingTransaction = existingTransactions.stream()
                    .filter(lt -> Objects.equals(lt.getLotId(), allocation.getLotId()))
                    .findFirst();

            if (existingTransaction.isPresent()) {
                // Cập nhật LotTransaction hiện tại
                LotTransaction lotTransaction = existingTransaction.get();
                lotTransaction.setQuantity(allocation.getAllocateQuantity());
                lotTransaction.setUnitCost(allocation.getUnitCost());
                lotTransaction.setUnitCostAtTime(allocation.getOriginalLotUnitCost());
                lotTransaction.setUpdateBy(context.getRequester());
                lotTransaction.setModifiedDate(context.getRequestTime());
                lotTransactions.add(lotTransaction);
            } else {
                // Tạo LotTransaction mới
                LotTransaction lotTransaction = LotTransaction.createReserve(
                        context, invTransaction, item, allocation.getLotId(),
                        allocation.getAllocateQuantity(), allocation.getUnitCost());
                lotTransaction.setUnitCostAtTime(allocation.getOriginalLotUnitCost());
                lotTransactions.add(lotTransaction);
            }
        }
        if (!lotTransactions.isEmpty()) {
            lotTransactionRepo.saveAll(lotTransactions);
            log.debug("Created/updated {} lot transactions", lotTransactions.size());
        }
    }

    /**
     * Cập nhật ItemWarehouse (allocated, available)
     */
    private void updateItemWarehouse(RequestContext context, Item item, InvTransaction invTransaction, BigDecimal allocatedQuantity) {
        Optional<ItemWarehouse> itemWarehouseOpt = itemWarehouseRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnit(
                context.getCompanyId(),
                invTransaction.getSiteId(),
                invTransaction.getWarehouseId(),
                invTransaction.getItemId(),
                item.getUnit()
        );

        if (itemWarehouseOpt.isPresent()) {
            ItemWarehouse itemWarehouse = itemWarehouseOpt.get();
            // Tính tổng số lượng đã allocated cho item này
            BigDecimal currentAllocated = itemWarehouse.getAllocated() != null ? itemWarehouse.getAllocated() : BigDecimal.ZERO;
            BigDecimal newAllocated = currentAllocated.add(allocatedQuantity);
            // Cập nhật allocated
            itemWarehouse.setAllocated(newAllocated);
            itemWarehouse.setUpdateBy(context.getRequester());
            itemWarehouse.setModifiedDate(context.getRequestTime());

            // Tính lại available = onHand - allocated
            BigDecimal onHand = itemWarehouse.getOnHand() != null ? itemWarehouse.getOnHand() : BigDecimal.ZERO;
            itemWarehouse.setAvailable(onHand.subtract(newAllocated));

            itemWarehouseRepo.save(itemWarehouse);

            log.debug("Updated ItemWarehouse for item {}: allocated {} -> {}, available {} -> {}",
                    invTransaction.getItemId(), currentAllocated, newAllocated,
                    itemWarehouse.getAvailable().add(allocatedQuantity), itemWarehouse.getAvailable());
        }
    }

    /**
     * Inner class để lưu kết quả allocation
     */
    private static class LotAllocationResult {
        private Long lotId;
        private BigDecimal availableQuantity;
        private BigDecimal allocateQuantity;
        private BigDecimal unitCost;
        private BigDecimal originalLotUnitCost;

        /*@JsonFormat(
                shape = JsonFormat.Shape.STRING,
                pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
                timezone = "Asia/Ho_Chi_Minh"
        )*/
        private Instant expiredDate;

        /*@JsonFormat(
                shape = JsonFormat.Shape.STRING,
                pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
                timezone = "Asia/Ho_Chi_Minh"
        )*/
        private Instant receiverDate;

        // Getters and Setters
        public Long getLotId() {
            return lotId;
        }

        public void setLotId(Long lotId) {
            this.lotId = lotId;
        }

        public BigDecimal getAvailableQuantity() {
            return availableQuantity;
        }

        public void setAvailableQuantity(BigDecimal availableQuantity) {
            this.availableQuantity = availableQuantity;
        }

        public BigDecimal getAllocateQuantity() {
            return allocateQuantity;
        }

        public void setAllocateQuantity(BigDecimal allocateQuantity) {
            this.allocateQuantity = allocateQuantity;
        }

        public BigDecimal getUnitCost() {
            return unitCost;
        }

        public void setUnitCost(BigDecimal unitCost) {
            this.unitCost = unitCost;
        }

        public BigDecimal getOriginalLotUnitCost() {
            return originalLotUnitCost;
        }

        public void setOriginalLotUnitCost(BigDecimal originalLotUnitCost) {
            this.originalLotUnitCost = originalLotUnitCost;
        }

        public Instant getExpiredDate() {
            return expiredDate;
        }

        public void setExpiredDate(Instant expiredDate) {
            this.expiredDate = expiredDate;
        }

        public Instant getReceiverDate() {
            return receiverDate;
        }

        public void setReceiverDate(Instant receiverDate) {
            this.receiverDate = receiverDate;
        }
    }

    private record StockKey(Long itemId, Long siteId, Long warehouseId, String unit) {
    }

    public LotTransactionService getLotTransactionService() {
        return StaticContextAccessor.getBean(LotTransactionService.class);
    }
}
