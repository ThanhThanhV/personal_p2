package com.xdp.inv.handler.sync.adjust;

import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.CoElementService;
import com.xdp.inv.service.LotService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Kiểm tra đường sync hóa đơn; thay biên lưu DB bằng capture, không mock routing. */
class InvoiceAdjustSyncRoutingTest {
    @ParameterizedTest
    @CsvSource({"ADJ-IN,true", "ADJ-OUT,true", "ADJ-IN,false", "ADJ-OUT,false"})
    void hoaDonTuDongTinhQuaADJConThuCongChiLuuDraft(String transaction, boolean syncAuto) {
        TestHandler handler = new TestHandler();
        RequestContext context = RequestContext.of(137L, "invoice-test");
        InvHeaderDTO header = InvHeaderDTO.builder().id(100L).type("INVOICE")
                .transaction(transaction).syncAuto(syncAuto).build();
        InvTransactionDTO row = InvTransactionDTO.builder().id(200L).quantity(BigDecimal.ZERO)
                .totalAmount(new BigDecimal("1000")).adjustDiffAmount(new BigDecimal("1000")).build();
        HeaderRequest request = HeaderRequest.builder().header(header).invTransactions(List.of(row)).build();
        if (syncAuto) {
            when(handler.factory.calculateSync(context, "ADJ", request, false))
                    .thenReturn(Map.of("status", "success"));
        }

        assertThat(handler.run(context, syncAuto, request)).containsEntry("status", "success");
        if (syncAuto) {
            verify(handler.factory).calculateSync(context, "ADJ", request, false);
            assertThat(handler.saved).isNull();
        } else {
            verifyNoInteractions(handler.factory);
            assertThat(handler.saved).isSameAs(request);
        }
        assertThat(header.getType()).isEqualTo("INVOICE");
        assertThat(header.getTransaction()).isEqualTo(transaction);
        assertThat(row.getQuantity()).isEqualByComparingTo("0");
        assertThat(row.getTotalAmount()).isEqualByComparingTo("1000");
    }

    private static class TestHandler extends InvoiceAdjustSyncHandler {
        final CalculationHandlerFactory factory = mock(CalculationHandlerFactory.class);
        HeaderRequest saved;

        TestHandler() {
            super(mock(LotService.class), mock(CoElementService.class), mock(SerialFacade.class));
        }

        @Override
        protected CalculationHandlerFactory getCalculationHandlerFactory() {
            return factory;
        }

        @Override
        protected void saveBatchAll(RequestContext context, HeaderRequest request) {
            saved = request;
        }

        Map<String, Object> run(RequestContext context, boolean syncAuto, HeaderRequest request) {
            return handleProcess(context, syncAuto, ApplicationConstants.TransactionType.ADJ, request);
        }
    }
}
