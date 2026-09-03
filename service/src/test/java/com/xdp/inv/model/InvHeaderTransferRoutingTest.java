package com.xdp.inv.model;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InvHeaderTransferRoutingTest {

    private static final RequestContext CONTEXT = RequestContext.of(137L, "test");

    @Test
    void explicitTransferUsesV2RoutingWithLegacyTrnMasterType() {
        InvHeaderDTO dto = InvHeaderDTO.builder()
                .transCode("INV-21").transType("TRN")
                .transaction("TRANSFER")
                .build();

        InvHeader header = InvHeader.of(CONTEXT, dto);

        assertThat(header.getTransType()).isEqualTo("TRN");
        assertThat(header.getTransaction()).isEqualTo("TRANSFER");
        assertThat(dto.getTransaction()).isEqualTo("TRANSFER");
    }

    @Test
    void legacyMasterTypeWithoutExplicitAliasStillRoutesToTransferV2() {
        InvHeader header = InvHeader.of(CONTEXT, InvHeaderDTO.builder()
                .transCode("INV-21").transType("TRN")
                .build());

        assertThat(header.getTransaction()).isEqualTo("TRANSFER");
    }

    @Test
    void updatingExistingTransferPreservesV2RoutingWhenMasterTypeIsTrn() {
        InvHeader header = InvHeader.builder().transaction("TRANSFER").build();

        header.update(CONTEXT, InvHeaderDTO.builder()
                .transCode("INV-21").transType("TRN")
                .build());

        assertThat(header.getTransType()).isEqualTo("TRN");
        assertThat(header.getTransaction()).isEqualTo("TRANSFER");
    }
}
