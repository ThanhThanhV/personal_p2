package com.xdp.inv.migrate;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;

/** Quy ước giá dùng chung cho các công cụ migrate/sửa dữ liệu kho thủ công. */
@Slf4j
final class MigrationPricingUtils {

    private MigrationPricingUtils() {
    }

    static BigDecimal valuationUnitCost(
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

    static BigDecimal requireStandardCost(BigDecimal standardCost, String referenceType, Object referenceValue) {
        if (standardCost != null && standardCost.compareTo(BigDecimal.ZERO) > 0) {
            return standardCost;
        }
        ApplicationConstants.ValidationCode code =
                ApplicationConstants.ValidationCode.item_validate_required_standard_cost;
        log.warn("{} | {}={}", MessageContext.getMessage(code.getMsg()), referenceType, referenceValue);
        throw new BusinessException(code);
    }
}
