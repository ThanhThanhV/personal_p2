package com.xdp.inv.handler.sync_calculation;

import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.handler.sync_calculation.gi.PickingGICalculationHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CalculationHandlerFactoryTest {

    @Mock
    CalculationHandler<InvHeaderDTO> regularGiHandler;

    @Mock
    CalculationHandler<InvHeaderDTO> pickingGiHandler;

    CalculationHandlerFactory factory;

    @BeforeEach
    void setUp() {
        when(regularGiHandler.getType()).thenReturn("GI");
        when(pickingGiHandler.getType()).thenReturn(PickingGICalculationHandler.TYPE);
        factory = new CalculationHandlerFactory(List.of(regularGiHandler, pickingGiHandler), org.mockito.Mockito.mock(InvHeaderWriter.class));
    }

    @Test
    void routesPickingGiOnlyToDedicatedHandler() {
        RequestContext context = RequestContext.of(1L, "tester");
        InvHeaderDTO header = new InvHeaderDTO();
        Map<String, Object> expected = Map.of("route", PickingGICalculationHandler.TYPE);
        when(pickingGiHandler.calculate(context, 5, header, true)).thenReturn(expected);

        Map<String, Object> actual = factory.calculate(
                context, PickingGICalculationHandler.TYPE, 5, header, true);

        assertSame(expected, actual);
        verify(pickingGiHandler).calculate(context, 5, header, true);
        verify(regularGiHandler, never()).calculate(context, 5, header, true);
    }

    @Test
    void routesRegularGiOnlyToRegularHandler() {
        RequestContext context = RequestContext.of(1L, "tester");
        InvHeaderDTO header = new InvHeaderDTO();
        Map<String, Object> expected = Map.of("route", "GI");
        when(regularGiHandler.calculate(context, 5, header, true)).thenReturn(expected);

        Map<String, Object> actual = factory.calculate(context, "GI", 5, header, true);

        assertSame(expected, actual);
        verify(regularGiHandler).calculate(context, 5, header, true);
        verify(pickingGiHandler, never()).calculate(context, 5, header, true);
    }

    @Test
    void rejectsUnknownCalculationType() {
        RequestContext context = RequestContext.of(1L, "tester");

        assertThrows(BusinessException.class,
                () -> factory.calculate(context, "UNKNOWN", 5, new InvHeaderDTO(), true));
    }
}
