package com.xdp.inv.migrate.service.support;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;

/** Quy ước giá dùng chung cho các công cụ migrate/sửa dữ liệu kho thủ công. */
@Slf4j
public final class MigrationPricingSupport {

    private MigrationPricingSupport() {
    }

    public static BigDecimal valuationUnitCost(
            String pricingMethod,
            BigDecimal standardCost,
            BigDecimal actualUnitCost,
            Long itemId
    ) {
        if (!ApplicationConstants.PricingMethod.isStandardCost(pricingMethod)) {
            return actualUnitCost == null ? BigDecimal.ZERO : actualUnitCost;
        }
        return requireStandardCost(standardCost, "itemId", itemId);
    }

    public static BigDecimal requireStandardCost(BigDecimal standardCost, String referenceType, Object referenceValue) {
        if (standardCost != null && standardCost.compareTo(BigDecimal.ZERO) > 0) {
            return standardCost;
        }
        ApplicationConstants.ValidationCode code =
                ApplicationConstants.ValidationCode.item_validate_required_standard_cost;
        log.warn("{} | {}={}", MessageContext.getMessage(code.getMsg()), referenceType, referenceValue);
        throw new BusinessException(code);
    }

    /**
     * Giá xuất của dữ liệu migrate. MANUAL_SPECIFIC_COST cho phép giá người dùng
     * khác giá gốc lô; bỏ trống/0 thì giữ quy ước fallback về giá gốc.
     */
    public static BigDecimal issueUnitCost(
            String pricingMethod,
            BigDecimal requestedUnitCost,
            BigDecimal originalUnitCost
    ) {
        BigDecimal original = originalUnitCost == null ? BigDecimal.ZERO : originalUnitCost;
        if (!ApplicationConstants.PricingMethod.isManualSpecificCost(pricingMethod)) {
            return requestedUnitCost == null ? original : requestedUnitCost;
        }
        if (requestedUnitCost == null || requestedUnitCost.compareTo(BigDecimal.ZERO) == 0) {
            return original;
        }
        if (requestedUnitCost.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_transaction_unit_cost_required);
        }
        return requestedUnitCost;
    }

    public static BigDecimal costVarianceAmount(
            String pricingMethod,
            BigDecimal quantity,
            BigDecimal issueUnitCost,
            BigDecimal originalUnitCost
    ) {
        if (!ApplicationConstants.PricingMethod.isManualSpecificCost(pricingMethod)) {
            return null;
        }
        BigDecimal qty = quantity == null ? BigDecimal.ZERO : quantity.abs();
        BigDecimal issue = issueUnitCost == null ? BigDecimal.ZERO : issueUnitCost;
        BigDecimal original = originalUnitCost == null ? BigDecimal.ZERO : originalUnitCost;
        return qty.multiply(issue.subtract(original));
    }
}
