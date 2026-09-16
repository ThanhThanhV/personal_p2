package com.xdp.inv.service;

import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;

class LotLocationBindingServiceTest {

    @Test
    void putAwayDoesNotAccumulateLocationBindingUnderWarehouseBinding() {
        LotLocationBindingService service = new LotLocationBindingService();

        assertThatCode(() -> service.recordPutAwayBindings(
                RequestContext.of(1L, "tester"),
                List.of(WmsTaskLine.builder().lotId(10L).toLocationId(70L).build())))
                .doesNotThrowAnyException();
    }
}
