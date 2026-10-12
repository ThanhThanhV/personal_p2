package com.xdp.inv.service.support;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/** Kiem tra moi don vi active co duong quy doi ve don vi goc cua Item. */
public final class ItemExchangeGraphValidator {

    private ItemExchangeGraphValidator() {
    }

    public static void validate(ItemDTO item, boolean bidirectional) {
        String itemReference = item == null ? null
                : item.getCode() != null && !item.getCode().isBlank() ? item.getCode()
                : Objects.toString(item.getId(), null);
        if (item == null || item.getExchanges() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_exchange_item_config_missing,
                    itemReference);
        }
        String baseUnit = CodeValidator.validateAndNormalizeUnit(item.getUnit());
        List<ItemExchangeDTO> activeRules = item.getExchanges().stream()
                .filter(Objects::nonNull)
                .filter(rule -> Objects.equals(
                        rule.getStatus(), ApplicationConstants.ENTITY_ACTIVE))
                .toList();
        boolean hasBaseIdentity = activeRules.stream().anyMatch(rule ->
                baseUnit.equals(CodeValidator.validateAndNormalizeUnit(rule.getFromUnit()))
                        && baseUnit.equals(CodeValidator.validateAndNormalizeUnit(rule.getToUnit())));
        if (!hasBaseIdentity) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_exchange_base_unit_missing,
                    itemReference);
        }

        if (bidirectional) {
            ItemExchangeBidirectionalGraph.compile(item);
        }

        Map<String, List<String>> reverseEdges = new HashMap<>();
        Map<String, Boolean> wholeQuantityPolicies = new HashMap<>();
        Set<String> units = new TreeSet<>();
        for (ItemExchangeDTO rule : activeRules) {
            String from = CodeValidator.validateAndNormalizeUnit(rule.getFromUnit());
            String to = CodeValidator.validateAndNormalizeUnit(rule.getToUnit());
            boolean wholeQuantityOnly = Boolean.TRUE.equals(rule.getWholeQuantityOnly());
            Boolean previousPolicy = wholeQuantityPolicies.putIfAbsent(from, wholeQuantityOnly);
            if (previousPolicy != null && previousPolicy != wholeQuantityOnly) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.item_exchange_whole_quantity_conflict,
                        itemReference, from);
            }
            if (Boolean.TRUE.equals(item.getSerialRequired()) && !wholeQuantityOnly) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.item_exchange_serial_decimal_invalid);
            }
            units.add(from);
            units.add(to);
            reverseEdges.computeIfAbsent(to, ignored -> new ArrayList<>()).add(from);
            if (bidirectional) {
                reverseEdges.computeIfAbsent(from, ignored -> new ArrayList<>()).add(to);
            }
        }

        Set<String> canReachBase = new HashSet<>();
        Deque<String> pending = new ArrayDeque<>();
        canReachBase.add(baseUnit);
        pending.add(baseUnit);
        while (!pending.isEmpty()) {
            String target = pending.removeFirst();
            for (String source : reverseEdges.getOrDefault(target, List.of())) {
                if (canReachBase.add(source)) {
                    pending.addLast(source);
                }
            }
        }

        Set<String> disconnected = new TreeSet<>(units);
        disconnected.removeAll(canReachBase);
        if (!disconnected.isEmpty()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_exchange_base_path_missing,
                    itemReference, String.join(", ", disconnected), baseUnit);
        }
    }
}
