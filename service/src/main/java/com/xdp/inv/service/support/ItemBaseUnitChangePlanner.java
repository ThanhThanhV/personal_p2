package com.xdp.inv.service.support;

import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.model.Item;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.CodeValidator;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Lập bộ quy đổi thay thế trước khi sửa Item hoặc ghi lịch sử.
 * Bộ gửi trong request là cấu hình đầy đủ; không giữ cạnh cũ hay suy ra tỷ lệ.
 */
public final class ItemBaseUnitChangePlanner {

    private ItemBaseUnitChangePlanner() {
    }

    public static List<ItemExchangeRequest> prepare(
            Item item,
            String requestedUnit,
            List<ItemExchangeRequest> requestedRules
    ) {
        String oldUnit = CodeValidator.normalizeUnit(item.getUnit());
        String newUnit = CodeValidator.validateAndNormalizeUnit(requestedUnit);
        if (requestedRules == null) {
            // null là thiếu cấu hình, khác với [] chủ động bỏ toàn bộ quy đổi.
            // Chặn cả MD sync thiếu payload để tránh mất cấu hình một cách ngầm định.
            throw new BusinessException(
                    ValidationCode.item_exchange_base_change_config_required, oldUnit, newUnit);
        }
        List<ItemExchangeRequest> rules = requestedRules.stream()
                .map(ItemBaseUnitChangePlanner::copy)
                .collect(Collectors.toCollection(ArrayList::new));
        for (ItemExchangeRequest rule : rules) {
            String from = CodeValidator.validateAndNormalizeUnit(rule.getFromUnit());
            String to = CodeValidator.validateAndNormalizeUnit(rule.getToUnit());
            rule.setFromUnit(from);
            rule.setToUnit(to);
            if (Objects.equals(from, oldUnit) && Objects.equals(to, oldUnit)) {
                // Identity cũ chỉ được giữ nếu payload yêu cầu; nó không còn
                // là đơn vị gốc nên không được giữ khóa bảo vệ identity gốc.
                rule.setLock(false);
            }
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
}
