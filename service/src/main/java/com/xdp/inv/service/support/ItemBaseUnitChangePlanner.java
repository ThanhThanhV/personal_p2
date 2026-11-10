package com.xdp.inv.service.support;

import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.model.Item;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.CodeValidator;

import java.util.ArrayList;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Collection;
import java.util.Set;
import java.util.HashSet;
import java.util.stream.Stream;
import java.util.stream.Collectors;

/**
 * Lập bộ quy đổi thay thế trước khi sửa Item hoặc ghi lịch sử.
 * Đổi tên gốc chưa sử dụng hoặc nối gốc cũ tới đơn vị đã có bằng tỷ lệ chính xác.
 * Chế độ hai chiều dùng cạnh nghịch đảo trong bộ nhớ, không lưu thêm tỷ lệ nghịch đảo.
 */
public final class ItemBaseUnitChangePlanner {

    private ItemBaseUnitChangePlanner() {
    }

    @Deprecated(forRemoval = true)
    public static List<ItemExchangeRequest> prepare(
            Item item,
            String requestedUnit,
            List<ItemExchangeRequest> requestedRules
    ) {
        return prepare(item, requestedUnit, requestedRules, false);
    }

    @Deprecated(forRemoval = true)
    public static List<ItemExchangeRequest> prepare(
            Item item,
            String requestedUnit,
            List<ItemExchangeRequest> requestedRules,
            boolean bidirectional
    ) {
        return prepare(item.toItemDto(), requestedUnit, requestedRules, bidirectional);
    }

    public static List<ItemExchangeRequest> prepare(
            ItemDTO item, String requestedUnit, List<ItemExchangeRequest> requestedRules, boolean bidirectional
    ) {
        String oldUnit = CodeValidator.normalizeUnit(item.getUnit());
        String newUnit = CodeValidator.validateAndNormalizeUnit(requestedUnit);
        if (requestedRules == null) {
            // null là thiếu cấu hình, khác với [] chủ động bỏ toàn bộ quy đổi.
            // REST/import phai gui bo thay the; MD sync nap cac canh active tu DB truoc khi goi planner.
            throw new BusinessException(
                    ValidationCode.item_exchange_base_change_config_required, oldUnit, newUnit);
        }
        List<ItemExchangeRequest> rules = requestedRules.stream()
                .map(ItemBaseUnitChangePlanner::copy)
                .collect(Collectors.toCollection(ArrayList::new));
        boolean hasNewUnit = false;
        boolean hasOldUnit = false;
        boolean hasOldConversion = false;
        boolean hasBridge = false;
        boolean oldWholeQuantityOnly = Boolean.TRUE.equals(item.getSerialRequired());
        for (ItemExchangeRequest rule : rules) {
            String from = CodeValidator.validateAndNormalizeUnit(rule.getFromUnit());
            String to = CodeValidator.validateAndNormalizeUnit(rule.getToUnit());
            rule.setFromUnit(from);
            rule.setToUnit(to);
            hasNewUnit |= newUnit.equals(from) || newUnit.equals(to);
            hasOldUnit |= oldUnit.equals(from) || oldUnit.equals(to);
            hasOldConversion |= !from.equals(to) && (oldUnit.equals(from) || oldUnit.equals(to));
            hasBridge |= oldUnit.equals(from) && newUnit.equals(to);
            if (oldUnit.equals(from)) {
                oldWholeQuantityOnly = Boolean.TRUE.equals(rule.getWholeQuantityOnly());
            }
            if (Objects.equals(from, oldUnit) && Objects.equals(to, oldUnit)) {
                // Identity cũ chỉ được giữ nếu payload yêu cầu; nó không còn
                // là đơn vị gốc nên không được giữ khóa bảo vệ identity gốc.
                rule.setLock(false);
            }
        }
        if (!hasNewUnit) {
            // Đơn vị mới chưa thuộc đồ thị: đổi tên gốc, giữ tỷ lệ của các cạnh.
            for (ItemExchangeRequest rule : rules) {
                if (oldUnit.equals(rule.getFromUnit())) rule.setFromUnit(newUnit);
                if (oldUnit.equals(rule.getToUnit())) rule.setToUnit(newUnit);
            }
        } else if (hasOldUnit && !hasOldConversion) {
            rules.removeIf(rule -> oldUnit.equals(rule.getFromUnit()) && oldUnit.equals(rule.getToUnit()));
        } else if (hasOldUnit && !hasBridge && !bidirectional) {
            ItemExchangeBidirectionalGraph graph = ItemExchangeBidirectionalGraph.compile(ItemDTO.builder()
                    .id(item.getId()).code(item.getCode()).unit(oldUnit)
                    .exchanges(rules.stream().map(ItemBaseUnitChangePlanner::toDto).toList()).build());
            // Tính tỷ lệ, không áp dụng ràng buộc số lượng serial cho chính tỷ lệ quy đổi.
            BigDecimal rate;
            try {
                rate = graph.convert(oldUnit, newUnit, BigDecimal.ONE);
            } catch (BusinessException exception) {
                if (!ValidationCode.transaction_validate_not_found_quantity_exchange.getCode().equals(exception.getCode())) {
                    throw exception;
                }
                throw new BusinessException(ValidationCode.item_exchange_base_path_missing,
                        item.getCode() != null ? item.getCode() : Objects.toString(item.getId(), null),
                        oldUnit, newUnit);
            }
            rules.add(ItemExchangeRequest.builder()
                    .itemId(item.getId()).itemCode(item.getCode())
                    .fromUnit(oldUnit).toUnit(newUnit).rate(rate)
                    .wholeQuantityOnly(oldWholeQuantityOnly).lock(false).build());
        }
        return rules;
    }

    private static ItemExchangeRequest copy(ItemExchangeRequest request) {
        if (request == null) {
            throw new BusinessException(ValidationCode.item_exchange_request_required);
        }
        // Copy để normalization và bổ sung identity không sửa object của caller.
        return ItemExchangeRequest.builder()
                .itemId(request.getItemId())
                .itemCode(request.getItemCode())
                .fromUnit(request.getFromUnit())
                .toUnit(request.getToUnit())
                .rate(request.getRate())
                .wholeQuantityOnly(request.getWholeQuantityOnly())
                .lock(request.getLock())
                .build();
    }

    public static ItemExchangeDTO toDto(ItemExchangeRequest request) {
        return ItemExchangeDTO.builder()
                .fromUnit(request.getFromUnit())
                .toUnit(request.getToUnit())
                .rate(request.getRate())
                .wholeQuantityOnly(request.getWholeQuantityOnly())
                .lock(request.getLock())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .build();
    }

    public static List<ItemExchangeRequest> prepareValidated(
            ItemDTO item,
            String newUnit,
            boolean serialRequired,
            List<ItemExchangeRequest> requestedRules,
            Set<String> knownUnits,
            boolean bidirectional
    ) {
        List<ItemExchangeRequest> rules = ItemBaseUnitChangePlanner.prepare(
                item, newUnit, requestedRules, bidirectional);
        String normalizedNewUnit = CodeValidator.validateAndNormalizeUnit(newUnit);
        if (rules.stream().noneMatch(rule -> normalizedNewUnit.equals(rule.getFromUnit())
                && normalizedNewUnit.equals(rule.getToUnit()))) {
            boolean baseWholeQuantityOnly = serialRequired || rules.stream()
                    .filter(rule -> normalizedNewUnit.equals(rule.getFromUnit()))
                    .findFirst()
                    .map(rule -> Boolean.TRUE.equals(rule.getWholeQuantityOnly()))
                    .orElse(false);
            rules.add(ItemExchangeRequest.builder()
                    .itemId(item.getId())
                    .itemCode(item.getCode())
                    .fromUnit(normalizedNewUnit)
                    .toUnit(normalizedNewUnit)
                    .rate(BigDecimal.ONE)
                    .wholeQuantityOnly(baseWholeQuantityOnly)
                    .lock(true)
                    .build());
        }
        rules.forEach(rule -> normalizeAndValidateRequest(rule, serialRequired));
        validateKnownUnits(rules, knownUnits);
        Set<String> keys = new HashSet<>();
        for (ItemExchangeRequest rule : rules) {
            String key = rule.getFromUnit() + "->" + rule.getToUnit();
            if (!keys.add(key)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_exchange_duplicate, key);
            }
            BigDecimal rate = rule.getRate().stripTrailingZeros();
            // NUMERIC(38,12) không được âm thầm làm tròn payload hoặc tỷ lệ mới.
            if (rate.scale() > 12 || rate.precision() - rate.scale() > 26) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_exchange_precision_exceeded,
                        rule.getRate().toPlainString());
            }
        }
        ItemExchangeGraphValidator.validate(ItemDTO.builder()
                .id(item.getId())
                .code(item.getCode())
                .unit(normalizedNewUnit)
                .serialRequired(serialRequired)
                .exchanges(rules.stream().map(ItemBaseUnitChangePlanner::toDto).toList())
                .build(),
                bidirectional);
        return rules;
    }

    private static void normalizeAndValidateRequest(ItemExchangeRequest request, boolean serialRequired) {
        if (request == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_exchange_request_required);
        }
        request.setFromUnit(CodeValidator.validateAndNormalizeUnit(request.getFromUnit()));
        request.setToUnit(CodeValidator.validateAndNormalizeUnit(request.getToUnit()));
        if (request.getRate() == null || request.getRate().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_exchange_rate_positive);
        }
        if (request.getFromUnit().equals(request.getToUnit())
                && request.getRate().compareTo(BigDecimal.ONE) != 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_exchange_identity_rate_invalid);
        }
        if (serialRequired && Boolean.FALSE.equals(request.getWholeQuantityOnly())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_exchange_serial_decimal_invalid);
        }
        request.setWholeQuantityOnly(serialRequired
                || Boolean.TRUE.equals(request.getWholeQuantityOnly()));
    }

    private static void validateKnownUnits(Collection<ItemExchangeRequest> requests, Set<String> knownUnits) {
        requests.stream()
                .flatMap(request -> Stream.of(request.getFromUnit(), request.getToUnit()))
                .map(CodeValidator::validateAndNormalizeUnit)
                .filter(unit -> !knownUnits.contains(unit))
                .findFirst()
                .ifPresent(unit -> {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.item_validate_not_found_unit,
                            unit);
                });
    }

}
