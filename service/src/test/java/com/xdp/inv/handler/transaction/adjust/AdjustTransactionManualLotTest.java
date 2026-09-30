package com.xdp.inv.handler.transaction.adjust;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AdjustTransactionManualLotTest {

    @ParameterizedTest
    @ValueSource(strings = {"ADJ-IN", "ADJ-OUT"})
    void adjustmentIgnoresManualReceiptCatalogButPreservesActualLotSelection(String type) {
        RequestContext context = RequestContext.of(137L, "test");
        InvTransactionDTO request = InvTransactionDTO.builder()
                .id(10L)
                .checkId(10L)
                .itemCode("ITEM-1")
                .lotCode("LOT-1")
                .lotId(20L)
                .useManualLot(true)
                .selectedLotCatalogId(30L)
                .selectedLotCatalogCode("CATALOG-1")
                .build();
        Map<Long, List<InfoMessageDTO>> errors = new HashMap<>();

        // Reference Item intentionally absent: the policy must be applied before
        // either create or update can persist the UI's unrelated GR fields.
        new AdjustTransactionBusiness(null).processRecord(context,
                InvHeader.builder().id(1L).transaction(type).build(), request,
                new RefTransactionResponse(), true, errors);

        assertThat(request.getUseManualLot()).isFalse();
        assertThat(request.getSelectedLotCatalogId()).isNull();
        assertThat(request.getSelectedLotCatalogCode()).isNull();
        assertThat(request.getLotCode()).isEqualTo("LOT-1");
        assertThat(request.getLotId()).isEqualTo(20L);
        assertThat(errors).containsKey(10L);

        InvTransactionDTO created = InvTransactionDTO.create(context, type, request);
        assertThat(created.getUseManualLot()).isFalse();
        assertThat(created.getSelectedLotCatalogId()).isNull();
        InvTransactionDTO existing = InvTransactionDTO.builder()
                .id(10L).useManualLot(true).selectedLotCatalogId(30L).build();
        existing.update(context, type, request);
        assertThat(existing.getUseManualLot()).isFalse();
        assertThat(existing.getSelectedLotCatalogId()).isNull();
    }
}
