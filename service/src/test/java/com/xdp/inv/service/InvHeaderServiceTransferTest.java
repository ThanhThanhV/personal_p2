package com.xdp.inv.service;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.wms.operation.service.WmsSerialService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class InvHeaderServiceTransferTest {

    @Test
    void sumsAllSourceLinesOfTheSameLotBeforeCheckingAvailability() {
        List<LotTransaction> transactions = List.of(
                transaction(101L, "source", "40"),
                transaction(101L, "source", "35"),
                transaction(101L, "target", "75"),
                transaction(202L, "source", "12")
        );

        Map<Long, BigDecimal> quantities = InvHeaderService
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

        Map<Long, BigDecimal> quantities = InvHeaderService.sumSourceQuantitiesByLot(
                transactions,
                transaction -> transaction.getQuantity().multiply(BigDecimal.TEN)
        );

        assertEquals(new BigDecimal("70"), quantities.get(101L));
    }

    @Test
    void transferV2ReusesExistingTransferSerialDraftLifecycle() {
        InvHeaderService service = mock(
                InvHeaderService.class, Answers.CALLS_REAL_METHODS);
        WmsSerialService serialService = mock(WmsSerialService.class);
        ReflectionTestUtils.setField(service, "wmsSerialService", serialService);
        RequestContext context = RequestContext.of(1L, "test");
        InvHeader header = InvHeader.builder()
                .id(100L)
                .transaction("TRANSFER")
                .build();

        Assertions.assertDoesNotThrow(() -> {
            ReflectionTestUtils.invokeMethod(
                    service, "createSerial", context, header);
            ReflectionTestUtils.invokeMethod(
                    service, "updateSerial", context, header);
        });

        verify(serialService).createTransferSerialDraft(context, 100L);
        verify(serialService).updateTransferSerialDraft(context, 100L);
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
