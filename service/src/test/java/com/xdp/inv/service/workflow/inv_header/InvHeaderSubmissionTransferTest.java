package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotTransaction;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class InvHeaderSubmissionTransferTest {

    @Test
    void sumsAllSourceLinesOfTheSameLotBeforeCheckingAvailability() {
        List<LotTransaction> transactions = List.of(
                transaction(101L, "source", "40"),
                transaction(101L, "source", "35"),
                transaction(101L, "target", "75"),
                transaction(202L, "source", "12")
        );

        Map<Long, BigDecimal> quantities = InvHeaderSubmissionValidator
                .sumSourceQuantitiesByLot(transactions);

        assertEquals(new BigDecimal("75"), quantities.get(101L));
        assertEquals(new BigDecimal("12"), quantities.get(202L));
        assertFalse(quantities.containsKey(null));
    }

    @Test
    void sumsConvertedBaseQuantityInsteadOfRawTransactionUnit() {
        List<LotTransaction> transactions = List.of(
                transaction(101L, "source", "4"),
                transaction(101L, "source", "3")
        );

        Map<Long, BigDecimal> quantities = InvHeaderSubmissionValidator.sumSourceQuantitiesByLot(
                transactions,
                transaction -> transaction.getQuantity().multiply(BigDecimal.TEN)
        );

        assertEquals(new BigDecimal("70"), quantities.get(101L));
    }

    private LotTransaction transaction(
            Long lotId,
            String refType,
            String quantity
    ) {
        return LotTransaction.builder()
                .lotId(lotId)
                .refType(refType)
                .quantity(new BigDecimal(quantity))
                .build();
    }
}
