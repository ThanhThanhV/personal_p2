package com.xdp.inv.handler.sync_calculation.common;

import com.xdp.inv.model.LotMaster;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.apache.commons.lang3.ObjectUtils;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public class CalculationValidator {

    private CalculationValidator() {
    }

    public static Map<String, Object> validate(
            InvHeaderDTO invHeaderDTO,
            List<LotMaster> lotMasters,
            Integer prevStatus,
            String checkType,
            boolean isThrow
    ) {
        Set<Integer> invalidStatuses = Set.of(
                ApplicationConstants.STATUS_REJECTED,
                ApplicationConstants.STATUS_CANCELLED,
                ApplicationConstants.STATUS_APPROVED
        );
        Map<String, Object> result = validateBase(invHeaderDTO, prevStatus, checkType, invalidStatuses, isThrow);

        if (isError(result)) {
            return result;
        }

        if (ObjectUtils.isEmpty(lotMasters)) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_not_found, isThrow);
        }

        return result;
    }

    public static Map<String, Object> validate(
            InvHeaderDTO invHeaderDTO,
            Integer prevStatus,
            String checkType,
            Set<Integer> invalidStatuses,
            boolean isThrow
    ) {
        return validateBase(invHeaderDTO, prevStatus, checkType, invalidStatuses, isThrow);
    }

    // -----------------------
    // Ham chung
    // -----------------------
    private static Map<String, Object> validateBase(
            InvHeaderDTO invHeaderDTO,
            Integer prevStatus,
            String checkType,
            Set<Integer> invalidStatuses,
            boolean isThrow
    ) {
        Map<String, Object> result = Map.of("status", "success");

        if (ObjectUtils.isEmpty(invHeaderDTO)) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_inv_header_not_found, isThrow);
        }

        Long invHeaderId = invHeaderDTO.getId();
        if (ObjectUtils.isEmpty(invHeaderId) || invHeaderId <= 0) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_inv_header_not_found, isThrow);
        }

        if (!Objects.equals(invHeaderDTO.getTransaction(), checkType)) {
            return result;
        }

        if (invalidStatuses.contains(prevStatus)) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_support_state, isThrow);
        }

        return result;
    }

    private static boolean isError(Map<String, Object> result) {
        return "error".equals(result.get("status"));
    }

}
