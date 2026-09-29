package com.xdp.inv.handler.sync;

import com.xdp.inv.handler.sync.adjust.InvoiceAdjustSyncHandler;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.CoElementService;
import com.xdp.inv.service.LotService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class BaseSyncHandlerAdjustmentLotSelectionTest {

    private final InvoiceAdjustSyncHandler handler = new InvoiceAdjustSyncHandler(
            mock(LotService.class), mock(CoElementService.class), mock(SerialFacade.class));
    private final RequestContext context = RequestContext.of(137L, "test");

    @ParameterizedTest
    @ValueSource(strings = {"ADJ-IN", "ADJ-OUT"})
    void adjustmentDropsGrCatalogDuringTransactionInitialization(String type) {
        InvTransactionDTO row = row();

        handler.copyTransaction(context, InvHeaderDTO.builder().id(1L).transaction(type).build(),
                row, null, true);

        assertThat(row.getUseManualLot()).isFalse();
        assertThat(row.getSelectedLotCatalogId()).isNull();
        assertThat(row.getSelectedLotCatalogCode()).isNull();
        assertThat(row.getLotId()).isEqualTo(20L);
        assertThat(row.getLotCode()).isEqualTo("LOT-1");
    }

    @Test
    void goodsReceiptKeepsManualCatalogForItsOwnPolicy() {
        InvTransactionDTO row = row();

        handler.copyTransaction(context, InvHeaderDTO.builder().id(1L).transaction("GR").build(),
                row, null, true);

        assertThat(row.getUseManualLot()).isTrue();
        assertThat(row.getSelectedLotCatalogId()).isEqualTo(30L);
        assertThat(row.getSelectedLotCatalogCode()).isEqualTo("CATALOG-1");
    }

    private static InvTransactionDTO row() {
        return InvTransactionDTO.builder()
                .lotId(20L).lotCode("LOT-1")
                .useManualLot(true).selectedLotCatalogId(30L)
                .selectedLotCatalogCode("CATALOG-1").build();
    }
}
