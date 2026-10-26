package com.xdp.inv.model;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class InvHeaderTransferRoutingTest {

    private static final RequestContext CONTEXT = RequestContext.of(137L, "test");

    @ParameterizedTest
    @ValueSource(strings = {"TRANSFER", "TRN"})
    void releaseVaPostedNhanDienDuocV2VaDuLieuLichSu(String transaction) {
        InvHeader header = InvHeader.builder().transaction(transaction).status(2).build();
        header.markWmsTransferExecutionState(InvHeader.WMS_TRANSFER_RELEASED);
        assertThat(header.isReleasedTransfer()).isFalse();
        assertThat(header.isPostedTransfer()).isFalse();
        header.setStatus(1);
        assertThat(header.isReleasedTransfer()).isTrue();
        assertThat(header.isPostedTransfer()).isFalse();
        header.markWmsTransferExecutionState(InvHeader.WMS_TRANSFER_POSTED);
        assertThat(header.isReleasedTransfer()).isFalse();
        assertThat(header.isPostedTransfer()).isTrue();
        header.markWmsTransferExecutionState(InvHeader.WMS_TRANSFER_CANCELLED);
        assertThat(header.isReleasedTransfer()).isFalse();
        assertThat(header.isPostedTransfer()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GR", "GI", "ADJ-IN", "ADJ-OUT"})
    void markerTransferKhongDuocNhanNhamChoLoaiPhieuKhac(String transaction) {
        InvHeader header = InvHeader.builder().transaction(transaction).status(1).build();
        header.markWmsTransferExecutionState(InvHeader.WMS_TRANSFER_RELEASED);
        assertThat(header.isReleasedTransfer()).isFalse();
        header.markWmsTransferExecutionState(InvHeader.WMS_TRANSFER_POSTED);
        assertThat(header.isPostedTransfer()).isFalse();
    }

    @Test
    void explicitTransferUsesV2RoutingWithInvTransferMasterType() {
        InvHeaderDTO dto = InvHeaderDTO.builder()
                .transCode("INV-21").transType("INV_TRN")
                .transaction("TRANSFER")
                .build();

        InvHeader header = InvHeader.of(CONTEXT, dto);

        assertThat(header.getTransType()).isEqualTo("INV_TRN");
        assertThat(header.getTransaction()).isEqualTo("TRANSFER");
        assertThat(dto.getTransaction()).isEqualTo("TRANSFER");
    }

    @Test
    void legacyMasterTypeWithoutExplicitAliasStillRoutesToTransferV2() {
        InvHeader header = InvHeader.of(CONTEXT, InvHeaderDTO.builder()
                .transCode("INV-21").transType("INV_TRN")
                .build());

        assertThat(header.getTransaction()).isEqualTo("TRANSFER");
    }

    @Test
    void updatingExistingTransferPreservesV2RoutingWithInvTransferMasterType() {
        InvHeader header = InvHeader.builder().transaction("TRANSFER").build();

        header.update(CONTEXT, InvHeaderDTO.builder()
                .transCode("INV-21").transType("INV_TRN")
                .build());

        assertThat(header.getTransType()).isEqualTo("INV_TRN");
        assertThat(header.getTransaction()).isEqualTo("TRANSFER");
    }
}
