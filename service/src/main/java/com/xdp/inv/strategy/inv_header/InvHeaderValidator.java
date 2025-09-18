package com.xdp.inv.strategy.inv_header;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.ValidateUtils;
import org.apache.commons.lang3.ObjectUtils;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public class InvHeaderValidator {

    private InvHeaderValidator() {
    }

    public static Map<String, Object> validate(
            InvHeader invHeader,
            List<LotMaster> lotMasters,
            String checkType,
            boolean isThrow
    ) {
        Map<String, Object> result = validateCore(invHeader, checkType, isThrow);

        if (isError(result)) {
            return result;
        }

        if (ObjectUtils.isEmpty(lotMasters)) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_not_found, isThrow);
        }

        return result;
    }

    public static Map<String, Object> validate(
            InvHeader invHeader,
            String checkType,
            boolean isThrow
    ) {
        return validateCore(invHeader, checkType, isThrow);
    }

    // -----------------------
    // Ham chung
    // -----------------------
    private static Map<String, Object> validateCore(
            InvHeader invHeader,
            String checkType,
            boolean isThrow
    ) {
        Map<String, Object> result = Map.of("status", "success");

        if (ObjectUtils.isEmpty(invHeader)) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_inv_header_not_found, isThrow);
        }

        Long invHeaderId = invHeader.getId();
        if (ObjectUtils.isEmpty(invHeaderId) || invHeaderId <= 0) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_inv_header_not_found, isThrow);
        }

        if (!Objects.equals(invHeader.getTransaction(), checkType)) {
            return result;
        }

        if (Set.of(
                ApplicationConstants.STATUS_REJECTED,
                ApplicationConstants.STATUS_CANCELLED,
                ApplicationConstants.STATUS_APPROVED
        ).contains(invHeader.getStatus())) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_support_state, isThrow);
        }

        return result;
    }

    private static boolean isError(Map<String, Object> result) {
        return "error".equals(result.get("status"));
    }

}
