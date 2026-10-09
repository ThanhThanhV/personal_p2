package com.xdp.inv.service;

import com.xdp.inv.model.Item;
import com.xdp.inv.repository.ItemUnitUsageRepository;
import com.xdp.inv.repository.ItemUnitUsageRepository.Usage;
import com.xdp.inv.service.external.PoItemUsageClient;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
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

    public record Change(Item item, String unit, String pricingMethod) {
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

    /** Một DB query + tối đa một PO request cho cả tập; các vòng lặp chỉ xử lý bộ nhớ. */
    public Map<Long, Map<String, String>> checkChangesBatch(RequestContext context, Collection<Change> changes) {
        List<Change> changedItems = changes.stream()
                .filter(change -> change.unitChanged() || change.pricingChanged())
                .toList();
        if (changedItems.isEmpty()) {
            return Map.of();
        }
        Set<Long> itemIds = changedItems.stream().map(change -> change.item().getId()).collect(Collectors.toSet());
        Set<Long> unitItemIds = changedItems.stream().filter(Change::unitChanged)
                .map(change -> change.item().getId()).collect(Collectors.toSet());
        Map<Long, Usage> usages = itemUnitUsageRepository.findUsage(context.getCompanyId(), itemIds, unitItemIds);
        Map<Long, Map<String, String>> result = new LinkedHashMap<>();
        Set<String> poItemCodes = new LinkedHashSet<>();
        for (Change change : changedItems) {
            Item item = change.item();
            Usage usage = usages.get(item.getId());
            if (usage == null) {
                throw new BusinessException(ValidationCode.item_not_found_or_inactive);
            }
            Map<String, String> errors = new LinkedHashMap<>();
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
}
