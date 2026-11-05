package com.xdp.inv.service;

import com.xdp.inv.model.Item;
import com.xdp.inv.repository.ItemUnitUsageRepository;
import com.xdp.inv.repository.ItemUnitUsageRepository.StockBalance;
import com.xdp.inv.repository.ItemUnitUsageRepository.Usage;
import com.xdp.inv.service.external.PoItemUsageClient;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * @deprecated Guard mutation của Item Inventory legacy; cấu hình Item hiện do MD quản lý.
 * Kiểm tra số liệu sử dụng cho MD tiếp tục qua ItemUsageService.
 */
@Deprecated(forRemoval = true)
@Service
@RequiredArgsConstructor
public class ItemMutationPolicy {

    private final ItemUnitUsageRepository itemUnitUsageRepository;
    private final PoItemUsageClient poItemUsageClient;

    @Deprecated(forRemoval = true)
    public record Change(Item item, String unit, String pricingMethod, Integer status) {
        public Change(Item item, String unit, String pricingMethod) {
            this(item, unit, pricingMethod, null);
        }

        public boolean unitChanged() {
            return unit != null && !Objects.equals(CodeValidator.normalizeUnit(item.getUnit()),
                    CodeValidator.normalizeUnit(unit));
        }

        public boolean pricingChanged() {
            return pricingMethod != null && !Objects.equals(
                    CodeValidator.normalizePricingMethod(item.getPricingMethod()),
                    CodeValidator.normalizePricingMethod(pricingMethod));
        }
    }

    public Map<String, String> checkChanges(RequestContext context, Item item, String unit, String pricingMethod) {
        return checkChangesBatch(context, List.of(new Change(item, unit, pricingMethod)))
                .getOrDefault(item.getId(), Map.of());
    }

    /** Doc usage theo batch; ngung su dung phai kiem tra ca phieu kho, so du va PO. */
    public Map<Long, Map<String, String>> checkChangesBatch(RequestContext context, Collection<Change> changes) {
        return checkChangesBatch(context, changes, null);
    }

    /** Gom ID mot lan; doc stock/usage va goi PO theo batch ben ngoai cac vong validate. */
    private Map<Long, Map<String, String>> checkChangesBatch(
            RequestContext context, Collection<Change> changes, Map<Long, StockBalance> knownBalances
    ) {
        Map<Long, Map<String, String>> result = new LinkedHashMap<>();
        List<Change> changedItems = new ArrayList<>();
        Set<Long> itemIds = new LinkedHashSet<>();
        Set<Long> unitItemIds = new LinkedHashSet<>();
        Set<Long> inactiveIds = new LinkedHashSet<>();
        for (Change change : changes) {
            boolean unitChanged = change.unitChanged();
            boolean inactive = Objects.equals(change.status(), ApplicationConstants.ENTITY_INACTIVE);
            if (!unitChanged && !change.pricingChanged() && !inactive) {
                continue;
            }
            changedItems.add(change);
            Long itemId = change.item().getId();
            itemIds.add(itemId);
            if (unitChanged) {
                unitItemIds.add(itemId);
            }
            if (inactive) {
                inactiveIds.add(itemId);
            }
        }
        if (changedItems.isEmpty()) {
            return result;
        }
        Map<Long, StockBalance> balances = knownBalances;
        if (balances == null) {
            balances = inactiveIds.isEmpty() ? Map.of()
                    : itemUnitUsageRepository.findBlockingStock(context.getCompanyId(), inactiveIds);
        }
        Map<Long, Usage> usages = itemUnitUsageRepository.findUsage(context.getCompanyId(), itemIds, unitItemIds);
        Set<String> poItemCodes = new LinkedHashSet<>();
        boolean includePoDocuments = false;
        for (Change change : changedItems) {
            Item item = change.item();
            boolean unitChanged = change.unitChanged();
            boolean pricingChanged = change.pricingChanged();
            boolean inactive = Objects.equals(change.status(), ApplicationConstants.ENTITY_INACTIVE);
            Map<String, String> errors = result.computeIfAbsent(item.getId(), ignored -> new LinkedHashMap<>());
            StockBalance balance = balances.get(item.getId());
            if (inactive && balance != null) {
                errors.put("status", MessageContext.getMessage(ValidationCode.item_validate_inactive_stock.getMsg(),
                        stockArguments(item, balance)));
            }
            Usage usage = usages.get(item.getId());
            if (usage == null) {
                throw new BusinessException(ValidationCode.item_not_found_or_inactive);
            }
            if (usage.headerCode() != null) {
                if (inactive) {
                    errors.merge("status", MessageContext.getMessage(
                            ValidationCode.item_validate_inactive_inventory_usage.getMsg(),
                            new Object[]{item.getCode(), usage.headerCode(), MessageContext.getMessage(
                                    "item.validate.usage.status." + usage.status())}),
                            (stockError, documentError) -> stockError + " " + documentError);
                }
                if (unitChanged) {
                    errors.put("unit", MessageContext.getMessage(ValidationCode.item_unit_inventory_usage.getMsg(),
                            new Object[]{item.getCode(), usage.headerCode(), usage.status().toString()}));
                }
                if (pricingChanged) {
                    errors.put("pricingMethod", MessageContext.getMessage(ValidationCode.item_pricing_inventory_usage.getMsg(),
                            new Object[]{item.getCode(), usage.headerCode(), usage.status().toString()}));
                }
            }
            if (unitChanged && !usage.storageSources().isEmpty()) {
                String sources = usage.storageSources().stream()
                        .map(source -> MessageContext.getMessage(source.getMessageKey()))
                        .collect(Collectors.joining(", "));
                String storageError = MessageContext.getMessage(ValidationCode.item_unit_storage_usage.getMsg(),
                        new Object[]{item.getCode(), sources});
                errors.merge("unit", storageError, (documentError, dataError) -> documentError + " " + dataError);
            }
            if ((unitChanged && !errors.containsKey("unit"))
                    || (inactive && !errors.containsKey("status"))) {
                poItemCodes.add(item.getCode());
                if (inactive && !errors.containsKey("status")) {
                    includePoDocuments = true;
                }
            }
        }
        // Kho da chan thi khong goi PO cho truong do; chi doi phuong phap gia cung khong goi PO.
        if (!poItemCodes.isEmpty()) {
            Map<String, Map<String, Boolean>> poUsages = Map.of();
            Map<String, PoItemUsageClient.UsageDetails> poDetails = Map.of();
            try {
                if (includePoDocuments) {
                    poDetails = poItemUsageClient.checkUsageDetailsBatch(context, poItemCodes);
                } else {
                    poUsages = poItemUsageClient.checkUsageBatch(context, poItemCodes);
                }
            } catch (BusinessException exception) {
                if (Objects.equals(exception.getCode(), ValidationCode.item_unit_usage_batch_limit.getCode())) {
                    throw exception;
                }
                BusinessException failure = new BusinessException(ValidationCode.item_unit_usage_check_failed);
                failure.addSuppressed(exception);
                throw failure;
            }
            for (Change change : changedItems) {
                Item item = change.item();
                if (!poItemCodes.contains(item.getCode())) {
                    continue;
                }
                Map<String, Boolean> flags = includePoDocuments
                        ? poDetails.get(item.getCode()).sources() : poUsages.get(item.getCode());
                String sources = flags.entrySet().stream()
                        .filter(Map.Entry::getValue).sorted(Map.Entry.comparingByKey())
                        .map(entry -> MessageContext.getMessage(
                                "item.validate.usage.source." + entry.getKey().toLowerCase(Locale.ROOT)))
                        .collect(Collectors.joining(", "));
                if (!sources.isEmpty()) {
                    Map<String, String> errors = result.get(item.getId());
                    if (change.unitChanged() && !errors.containsKey("unit")) {
                        errors.put("unit", MessageContext.getMessage(
                                ValidationCode.item_unit_po_usage.getMsg(), new Object[]{item.getCode(), sources}));
                    }
                    if (Objects.equals(change.status(), ApplicationConstants.ENTITY_INACTIVE)
                            && !errors.containsKey("status")) {
                        PoItemUsageClient.UsageDetails detail = poDetails.get(item.getCode());
                        errors.put("status", detail.documentCode() == null
                                ? MessageContext.getMessage("item.validate.inactive.po_reference_usage",
                                        new Object[]{item.getCode(), sources})
                                : MessageContext.getMessage(ValidationCode.item_validate_inactive_po_usage.getMsg(),
                                        new Object[]{item.getCode(), detail.documentCode(), MessageContext.getMessage(
                                                "item.validate.usage.status." + detail.documentStatus())}));
                    }
                }
            }
        }
        return result;
    }

    public void validateChanges(RequestContext context, Item item, String unit, String pricingMethod) {
        validateChanges(context, item, unit, pricingMethod, null);
    }

    /** REST va MD sync dung cung guard batch, kiem tra truoc khi sua managed entity. */
    public void validateChanges(RequestContext context, Item item, String unit, String pricingMethod, Integer status) {
        Map<String, String> errors = checkChangesBatch(context, List.of(new Change(item, unit, pricingMethod, status)))
                .getOrDefault(item.getId(), Map.of());
        if (!errors.isEmpty()) {
            throw new BusinessException(ValidationCode.item_mutation_blocked, String.join(" ", errors.values()));
        }
    }

    /** Disable giu loi so du cu; da doc stock thi truyen snapshot de tranh query lap. */
    public void validateStatus(RequestContext context, Item item, Integer status) {
        if (!Objects.equals(status, ApplicationConstants.ENTITY_INACTIVE)) {
            return;
        }
        StockBalance balance = itemUnitUsageRepository.findBlockingStock(
                context.getCompanyId(), Set.of(item.getId())).get(item.getId());
        if (balance != null) {
            throw new BusinessException(ValidationCode.item_validate_inactive_stock.getCode(),
                    MessageContext.getMessage(ValidationCode.item_validate_inactive_stock.getMsg(),
                            stockArguments(item, balance)));
        }
        Map<String, String> errors = checkChangesBatch(context, List.of(new Change(item, null, null, status)), Map.of())
                .getOrDefault(item.getId(), Map.of());
        if (!errors.isEmpty()) {
            throw new BusinessException(ValidationCode.item_mutation_blocked, String.join(" ", errors.values()));
        }
    }

    static Object[] stockArguments(Item item, StockBalance balance) {
        return new Object[]{item.getCode(), Objects.toString(balance.warehouseCode(), "-"),
                balance.onHand() == null ? "0" : balance.onHand().toPlainString(),
                balance.allocated() == null ? "0" : balance.allocated().toPlainString(),
                Objects.toString(balance.lotCode(), "-"),
                balance.available() == null ? "0" : balance.available().toPlainString()};
    }
}
