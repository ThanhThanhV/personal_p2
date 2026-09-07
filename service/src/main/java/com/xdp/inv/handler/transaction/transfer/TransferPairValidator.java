package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.model.LotTransaction;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionTransferDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Kiểm tra cấu trúc cặp SOURCE/TARGET dùng chung cho lúc gửi duyệt và ghi sổ TRN. */
public final class TransferPairValidator {

    private TransferPairValidator() {
    }

    public static ApplicationConstants.ValidationCode validateDTOs(
            List<LotTransactionDTO> transactions
    ) {
        List<TransferLeg> legs = transactions.stream()
                .map(transaction -> {
                    LotTransactionTransferDTO nested = transaction == null
                            ? null
                            : transaction.getLotTransactionTransferDTO();

                    return transaction == null
                            ? null
                            : new TransferLeg(
                                    transaction.getRefCode(),
                                    transaction.getRefType(),
                                    transaction.getQuantity(),
                                    nested != null,
                                    nested != null ? nested.getQuantity() : null
                            );
                })
                .toList();

        return validate(legs);
    }

    public static ApplicationConstants.ValidationCode validateEntities(
            List<LotTransaction> transactions
    ) {
        List<TransferLeg> legs = transactions.stream()
                .map(transaction -> transaction == null
                        ? null
                        : new TransferLeg(
                                transaction.getRefCode(),
                                transaction.getRefType(),
                                transaction.getQuantity(),
                                false,
                                null
                        ))
                .toList();

        return validate(legs);
    }

    private static ApplicationConstants.ValidationCode validate(
            List<TransferLeg> legs
    ) {
        Map<String, List<TransferLeg>> sourcesByRefCode = new HashMap<>();
        Map<String, List<TransferLeg>> targetsByRefCode = new HashMap<>();

        for (TransferLeg leg : legs) {
            if (leg == null || ObjectUtils.isEmpty(leg.refCode())) {
                return ApplicationConstants.ValidationCode.lot_transaction_validate_invalid_transfer_pair;
            }

            if (isType(leg, ApplicationConstants.TransferType.SOURCE)) {
                sourcesByRefCode.computeIfAbsent(
                        leg.refCode(),
                        ignored -> new ArrayList<>()
                ).add(leg);
            } else if (isType(leg, ApplicationConstants.TransferType.TARGET)) {
                targetsByRefCode.computeIfAbsent(
                        leg.refCode(),
                        ignored -> new ArrayList<>()
                ).add(leg);
            } else {
                return ApplicationConstants.ValidationCode.lot_transaction_validate_invalid_transfer_pair;
            }
        }

        if (sourcesByRefCode.isEmpty()) {
            return ApplicationConstants.ValidationCode.lot_transaction_validate_invalid_transfer_pair;
        }

        Set<String> allRefCodes = new HashSet<>(sourcesByRefCode.keySet());
        allRefCodes.addAll(targetsByRefCode.keySet());

        for (String refCode : allRefCodes) {
            List<TransferLeg> sources = sourcesByRefCode.getOrDefault(refCode, List.of());
            List<TransferLeg> targets = targetsByRefCode.getOrDefault(refCode, List.of());

            if (sources.size() > 1 || targets.size() > 1) {
                return ApplicationConstants.ValidationCode.lot_transaction_validate_duplicate_transfer_ref_code;
            }

            if (sources.size() != 1) {
                return ApplicationConstants.ValidationCode.lot_transaction_validate_invalid_transfer_pair;
            }

            TransferLeg source = sources.getFirst();
            TransferLeg target = targets.isEmpty() ? null : targets.getFirst();
            if (target == null && !source.hasNestedTarget()) {
                return ApplicationConstants.ValidationCode.lot_transaction_validate_invalid_transfer_pair;
            }

            BigDecimal sourceQuantity = Optional.ofNullable(source.quantity())
                    .orElse(BigDecimal.ZERO);
            BigDecimal targetQuantity = target != null
                    ? Optional.ofNullable(target.quantity()).orElse(BigDecimal.ZERO)
                    : Optional.ofNullable(source.nestedTargetQuantity()).orElse(sourceQuantity);

            if (sourceQuantity.compareTo(targetQuantity) != 0) {
                return ApplicationConstants.ValidationCode.lot_transaction_validate_not_equals_transfer_quantity;
            }
        }

        return null;
    }

    private static boolean isType(
            TransferLeg leg,
            ApplicationConstants.TransferType type
    ) {
        return type.getValue().equalsIgnoreCase(
                Optional.ofNullable(leg.refType()).orElse("")
        );
    }

    private record TransferLeg(
            String refCode,
            String refType,
            BigDecimal quantity,
            boolean hasNestedTarget,
            BigDecimal nestedTargetQuantity
    ) {
    }
}
