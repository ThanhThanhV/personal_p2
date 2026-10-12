package com.xdp.inv.service;

import com.xdp.inv.model.Item;
import com.xdp.inv.repository.ItemUnitUsageRepository;
import com.xdp.inv.repository.ItemUnitUsageRepository.Usage;
import com.xdp.inv.repository.ItemUnitUsageRepository.StockBalance;
import com.xdp.inv.service.external.PoItemUsageClient;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Guard dùng chung; caller giữ khóa Item tới cuối transaction, không cache usage. */
@Service
@RequiredArgsConstructor
public class ItemMutationPolicy {

    private final ItemUnitUsageRepository itemUnitUsageRepository;
    private final PoItemUsageClient poItemUsageClient;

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

    /** Query theo batch; chỉ đọc số dư khi ngừng hoạt động, chỉ gọi PO khi đổi unit. */
    public Map<Long, Map<String, String>> checkChangesBatch(RequestContext context, Collection<Change> changes) {
        Map<Long, Map<String, String>> result = new LinkedHashMap<>();
        Set<Long> inactiveIds = changes.stream()
                .filter(change -> Objects.equals(change.status(), ApplicationConstants.ENTITY_INACTIVE))
                .map(change -> change.item().getId()).collect(Collectors.toSet());
        Map<Long, StockBalance> balances = inactiveIds.isEmpty() ? Map.of()
                : itemUnitUsageRepository.findBlockingStock(context.getCompanyId(), inactiveIds);
        List<Change> changedItems = changes.stream()
                .filter(change -> change.unitChanged() || change.pricingChanged()
                        || Objects.equals(change.status(), ApplicationConstants.ENTITY_INACTIVE))
                .toList();
        if (changedItems.isEmpty()) {
            return result;
        }
        Set<Long> itemIds = changedItems.stream().filter(change -> change.unitChanged() || change.pricingChanged())
                .map(change -> change.item().getId()).collect(Collectors.toSet());
        Set<Long> unitItemIds = changedItems.stream().filter(Change::unitChanged)
                .map(change -> change.item().getId()).collect(Collectors.toSet());
        Map<Long, Usage> usages = itemIds.isEmpty() ? Map.of()
                : itemUnitUsageRepository.findUsage(context.getCompanyId(), itemIds, unitItemIds);
        Set<String> poItemCodes = new LinkedHashSet<>();
        for (Change change : changedItems) {
            Item item = change.item();
            Map<String, String> errors = result.computeIfAbsent(item.getId(), ignored -> new LinkedHashMap<>());
            StockBalance balance = balances.get(item.getId());
            if (Objects.equals(change.status(), ApplicationConstants.ENTITY_INACTIVE) && balance != null) {
                errors.put("status", MessageContext.getMessage(ValidationCode.item_validate_inactive_stock.getMsg(),
                        stockArguments(item, balance)));
            }
            if (!change.unitChanged() && !change.pricingChanged()) {
                continue;
            }
            Usage usage = usages.get(item.getId());
            if (usage == null) {
                throw new BusinessException(ValidationCode.item_not_found_or_inactive);
            }
            if (usage.headerCode() != null) {
                if (change.unitChanged()) {
                    errors.put("unit", MessageContext.getMessage(ValidationCode.item_unit_inventory_usage.getMsg(),
                            new Object[]{item.getCode(), usage.headerCode(), usage.status()}));
                }
                if (change.pricingChanged()) {
                    errors.put("pricingMethod", MessageContext.getMessage(ValidationCode.item_pricing_inventory_usage.getMsg(),
                            new Object[]{item.getCode(), usage.headerCode(), usage.status()}));
                }
            }
            if (change.unitChanged() && !usage.storageSources().isEmpty()) {
                String sources = usage.storageSources().stream()
                        .map(source -> MessageContext.getMessage(source.getMessageKey()))
                        .collect(Collectors.joining(", "));
                String storageError = MessageContext.getMessage(ValidationCode.item_unit_storage_usage.getMsg(),
                        new Object[]{item.getCode(), sources});
                errors.merge("unit", storageError, (documentError, dataError) -> documentError + " " + dataError);
            }
            if (change.unitChanged() && !errors.containsKey("unit")) {
                poItemCodes.add(item.getCode());
            }
            result.put(item.getId(), errors);
        }
        // Kho đã chứng minh chặn thì không gọi PO. Price-only cũng không gọi PO.
        if (!poItemCodes.isEmpty()) {
            Map<String, Map<String, Boolean>> poUsages;
            try {
                poUsages = poItemUsageClient.checkUsageBatch(context, poItemCodes);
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
                String sources = poUsages.get(item.getCode()).entrySet().stream()
                        .filter(Map.Entry::getValue).sorted(Map.Entry.comparingByKey())
                        .map(entry -> MessageContext.getMessage(
                                "item.validate.usage.source." + entry.getKey().toLowerCase(Locale.ROOT)))
                        .collect(Collectors.joining(", "));
                if (!sources.isEmpty()) {
                    result.get(item.getId()).put("unit", MessageContext.getMessage(
                            ValidationCode.item_unit_po_usage.getMsg(), new Object[]{item.getCode(), sources}));
                }
            }
        }
        return result;
    }

    public void validateChanges(RequestContext context, Item item, String unit, String pricingMethod) {
        Map<String, String> errors = checkChanges(context, item, unit, pricingMethod);
        if (!errors.isEmpty()) {
            throw new BusinessException(ValidationCode.item_mutation_blocked, String.join(" ", errors.values()));
        }
    }

    public void validateStatus(RequestContext context, Item item, Integer status) {
        if (!Objects.equals(status, ApplicationConstants.ENTITY_INACTIVE)) {
            return;
        }
        StockBalance balance = itemUnitUsageRepository.findBlockingStock(
                context.getCompanyId(), Set.of(item.getId())).get(item.getId());
        if (balance != null) {
            throw new BusinessException(ValidationCode.item_validate_inactive_stock.getCode(),
                    MessageContext.getMessage(ValidationCode.item_validate_inactive_stock.getMsg(), stockArguments(item, balance)));
        }
    }

    private Object[] stockArguments(Item item, StockBalance balance) {
        return new Object[]{item.getCode(), Objects.toString(balance.warehouseCode(), "-"),
                balance.onHand() == null ? "0" : balance.onHand().toPlainString(),
                balance.allocated() == null ? "0" : balance.allocated().toPlainString(),
                Objects.toString(balance.lotCode(), "-"),
                balance.available() == null ? "0" : balance.available().toPlainString()};
    }
}
