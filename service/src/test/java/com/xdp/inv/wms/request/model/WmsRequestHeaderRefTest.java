package com.xdp.inv.wms.request.model;

import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WmsRequestHeaderRefTest {

    @Test
    void keepsSourceDocumentRefFromCreatePayload() {
        WmsRequestHeaderDTO payload = WmsRequestHeaderDTO.builder()
                .code("REQ-GI-001")
                .type("REQ-GI")
                .refType("MAINTENANCE_ORDER")
                .refId(677118891727616L)
                .build();

        WmsRequestHeader header = WmsRequestHeader.of(RequestContext.of(1L, "u1"), payload);
        WmsRequestHeaderDTO dto = header.toDTO();

        assertEquals("MAINTENANCE_ORDER", dto.getRefType());
        assertEquals(677118891727616L, dto.getRefId());
    }

    @Test
    void updateWithoutRefKeepsExistingRef() {
        WmsRequestHeader header = WmsRequestHeader.builder()
                .id(10L)
                .companyId(1L)
                .code("REQ-GI-001")
                .type("REQ-GI")
                .refType("MAINTENANCE_ORDER")
                .refId(5L)
                .build();

        header.updateFromDTO(RequestContext.of(1L, "u1"), WmsRequestHeaderDTO.builder().description("x").build());

        assertEquals("MAINTENANCE_ORDER", header.getRefType());
        assertEquals(5L, header.getRefId());
    }
}
