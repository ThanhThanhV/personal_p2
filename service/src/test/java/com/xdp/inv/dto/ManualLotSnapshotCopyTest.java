package com.xdp.inv.dto;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ManualLotSnapshotCopyTest {

    @Test
    void transactionCreatePreservesManualSelectionSnapshot() {
        InvTransactionDTO source = InvTransactionDTO.builder()
                .useManualLot(true)
                .selectedLotCatalogId(10L)
                .build();

        InvTransactionDTO result = InvTransactionDTO.create(
                RequestContext.builder().companyId(1L).requester("tester").build(),
                "GR",
                source);

        assertThat(result.getUseManualLot()).isTrue();
        assertThat(result.getSelectedLotCatalogId()).isEqualTo(10L);
    }

    @Test
    void transactionUpdatePreservesManualSelectionSnapshot() {
        RequestContext context = RequestContext.builder().companyId(1L).requester("tester").build();
        InvTransactionDTO target = InvTransactionDTO.builder().build();
        InvTransactionDTO source = InvTransactionDTO.builder()
                .useManualLot(true)
                .selectedLotCatalogId(10L)
                .build();

        target.update(context, "GR", source);

        assertThat(target.getUseManualLot()).isTrue();
        assertThat(target.getSelectedLotCatalogId()).isEqualTo(10L);
    }

    @Test
    void lotCopyPreservesCatalogIdentity() {
        LotMasterDTO source = LotMasterDTO.builder()
                .lotCatalogId(10L)
                .lotBindingId(20L)
                .build();

        LotMasterDTO result = LotMasterDTO.copy(source);

        assertThat(result.getLotCatalogId()).isEqualTo(10L);
        assertThat(result.getLotBindingId()).isEqualTo(20L);
    }
}
