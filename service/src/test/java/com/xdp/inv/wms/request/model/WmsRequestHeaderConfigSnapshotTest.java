package com.xdp.inv.wms.request.model;

import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WmsRequestHeaderConfigSnapshotTest {

    @Test
    void exposesFrozenConfigVersionToClients() {
        WmsRequestHeader header = WmsRequestHeader.builder()
                .id(10L)
                .companyId(1L)
                .code("REQ-GI-001")
                .type("REQ-GI")
                .state("IN_PROGRESS")
                .wmsConfigVersion("WMS-2027")
                .build();

        WmsRequestHeaderDTO dto = header.toDTO();

        assertEquals("WMS-2027", dto.getWmsConfigVersion());
    }
}
