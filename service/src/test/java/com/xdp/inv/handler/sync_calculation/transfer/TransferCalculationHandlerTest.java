package com.xdp.inv.handler.sync_calculation.transfer;

import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionTransferDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TransferCalculationHandlerTest {

    private final TransferV2CalculationHandler handler = new TransferV2CalculationHandler();

    @Test
    void acceptsExactlyOneSourceAndOneTargetForEachReference() {
        LotTransactionDTO source = transaction("TRN-1", "source", "10");
        LotTransactionDTO target = transaction("TRN-1", "target", "10");

        assertNull(handler.validateTransferPairs(List.of(source, target)));
    }

    @Test
    void acceptsNestedTargetFromSyncPayload() {
        LotTransactionDTO source = transaction("TRN-1", "source", "10");
        source.setLotTransactionTransferDTO(LotTransactionTransferDTO.builder()
                .refCode("TRN-1")
                .refType("target")
                .quantity(new BigDecimal("10"))
                .build());

        assertNull(handler.validateTransferPairs(List.of(source)));
    }

    @Test
    void rejectsDuplicateSourceReference() {
        List<LotTransactionDTO> transactions = List.of(
                transaction("TRN-1", "source", "5"),
                transaction("TRN-1", "source", "5"),
                transaction("TRN-1", "target", "10")
        );

        assertEquals(
                ApplicationConstants.ValidationCode.lot_transaction_validate_duplicate_transfer_ref_code,
                handler.validateTransferPairs(transactions)
        );
    }

    @Test
    void rejectsMissingTarget() {
        assertEquals(
                ApplicationConstants.ValidationCode.lot_transaction_validate_invalid_transfer_pair,
                handler.validateTransferPairs(List.of(
                        transaction("TRN-1", "source", "10")
                ))
        );
    }

    @Test
    void rejectsDifferentSourceAndTargetQuantities() {
        assertEquals(
                ApplicationConstants.ValidationCode.lot_transaction_validate_not_equals_transfer_quantity,
                handler.validateTransferPairs(List.of(
                        transaction("TRN-1", "source", "10"),
                        transaction("TRN-1", "target", "9")
                ))
        );
    }

    private LotTransactionDTO transaction(
            String refCode,
            String refType,
            String quantity
    ) {
        return LotTransactionDTO.builder()
                .refCode(refCode)
                .refType(refType)
                .quantity(new BigDecimal(quantity))
                .build();
    }
}
