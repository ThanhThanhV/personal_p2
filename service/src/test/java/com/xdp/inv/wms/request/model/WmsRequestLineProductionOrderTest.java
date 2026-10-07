package com.xdp.inv.wms.request.model;

import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WmsRequestLineProductionOrderTest {

    @Test
    void clearsProductionOrderPairWhenClientExplicitlySendsBlankCode() {
        WmsRequestLine line = WmsRequestLine.builder()
                .prdOrdId(10L)
                .prdOrdCode("LSX-001")
                .build();

        line.updateFromDTO(
                RequestContext.of(137L, "tester"),
                WmsRequestLineDTO.builder().prdOrdCode("").build());

        assertThat(line.getPrdOrdId()).isNull();
        assertThat(line.getPrdOrdCode()).isNull();
    }

    @Test
    void preservesProductionOrderPairWhenLegacyClientOmitsBothFields() {
        WmsRequestLine line = WmsRequestLine.builder()
                .prdOrdId(10L)
                .prdOrdCode("LSX-001")
                .build();

        line.updateFromDTO(
                RequestContext.of(137L, "tester"),
                WmsRequestLineDTO.builder().build());

        assertThat(line.getPrdOrdId()).isEqualTo(10L);
        assertThat(line.getPrdOrdCode()).isEqualTo("LSX-001");
    }
}
