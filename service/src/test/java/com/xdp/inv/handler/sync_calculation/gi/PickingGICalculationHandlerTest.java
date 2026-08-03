package com.xdp.inv.handler.sync_calculation.gi;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PickingGICalculationHandlerTest {

    @Mock
    GICalculationHandler giCalculationHandler;

    PickingGICalculationHandler handler;

    @BeforeEach
    void setUp() {
        handler = new PickingGICalculationHandler(giCalculationHandler);
    }

    @Test
    void exposesDedicatedPickingType() {
        assertEquals("GI_PICKING", handler.getType());
    }

    @Test
    void delegatesCalculateToGiCoreExactlyOnce() {
        RequestContext context = RequestContext.of(1L, "tester");
        InvHeaderDTO header = new InvHeaderDTO();
        Map<String, Object> expected = Map.of("result", "ok");

        when(giCalculationHandler.calculate(context, 5, header, true)).thenReturn(expected);

        Map<String, Object> actual = handler.calculate(context, 5, header, true);

        assertSame(expected, actual);
        verify(giCalculationHandler).calculate(context, 5, header, true);
        verifyNoMoreInteractions(giCalculationHandler);
    }

    @Test
    void delegatesCalculateSyncToGiCoreExactlyOnce() {
        RequestContext context = RequestContext.of(1L, "tester");
        HeaderRequest request = new HeaderRequest();
        Map<String, Object> expected = Map.of("result", "ok");

        when(giCalculationHandler.calculateSync(context, request, false)).thenReturn(expected);

        Map<String, Object> actual = handler.calculateSync(context, request, false);

        assertSame(expected, actual);
        verify(giCalculationHandler).calculateSync(context, request, false);
        verifyNoMoreInteractions(giCalculationHandler);
    }
}
