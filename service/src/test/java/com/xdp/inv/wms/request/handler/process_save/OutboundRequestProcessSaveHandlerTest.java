package com.xdp.inv.wms.request.handler.process_save;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.mrp.sdk.api.SharedPrdMatIssueAPI;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReq;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReqDTO;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReqLineDTO;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboundRequestProcessSaveHandlerTest {
    private static final Long COMPANY_ID = 137L;
    private static final Long ORDER_ID = 10_001L;
    private static final Long OTHER_ORDER_ID = 10_002L;
    private static final Long MATERIAL_ID = 20_001L;

    @Mock
    private SharedPrdMatIssueAPI prdMatIssueAPI;

    private OutboundRequestProcessSaveHandler handler;

    @BeforeEach
    void setUp() {
        handler = new OutboundRequestProcessSaveHandler(prdMatIssueAPI);
    }

    @Test
    void acceptsMaterialLinesWithinMrpRequirement() {
        when(prdMatIssueAPI.calculateMatReqs(any(RequestContext.class), any(PrdOrdMatReq.class)))
                .thenReturn(List.of(requirement("LSX-001", new BigDecimal("10"))));

        assertThatCode(() -> handler.preProcess(
                RequestContext.of(COMPANY_ID, "tester"),
                new WmsRequestHeaderDTO(),
                List.of(line("LSX-001", 6D), line("LSX-001", 4D))))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsProductionOrderCodeThatDoesNotMatchMrp() {
        when(prdMatIssueAPI.calculateMatReqs(any(RequestContext.class), any(PrdOrdMatReq.class)))
                .thenReturn(List.of(requirement("LSX-001", new BigDecimal("10"))));

        assertThatThrownBy(() -> handler.preProcess(
                RequestContext.of(COMPANY_ID, "tester"),
                new WmsRequestHeaderDTO(),
                List.of(line("LSX-TAMPERED", 5D))))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsTotalMaterialQuantityAboveMrpRequirement() {
        when(prdMatIssueAPI.calculateMatReqs(any(RequestContext.class), any(PrdOrdMatReq.class)))
                .thenReturn(List.of(requirement("LSX-001", new BigDecimal("10"))));

        assertThatThrownBy(() -> handler.preProcess(
                RequestContext.of(COMPANY_ID, "tester"),
                new WmsRequestHeaderDTO(),
                List.of(line("LSX-001", 11D))))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void keepsSameMaterialSeparatedByProductionOrder() {
        when(prdMatIssueAPI.calculateMatReqs(any(RequestContext.class), any(PrdOrdMatReq.class)))
                .thenReturn(List.of(
                        requirement(ORDER_ID, "LSX-001", new BigDecimal("5")),
                        requirement(OTHER_ORDER_ID, "LSX-002", new BigDecimal("7"))
                ));

        assertThatCode(() -> handler.preProcess(
                RequestContext.of(COMPANY_ID, "tester"),
                new WmsRequestHeaderDTO(),
                List.of(
                        line(ORDER_ID, "LSX-001", 5D),
                        line(OTHER_ORDER_ID, "LSX-002", 7D)
                )))
                .doesNotThrowAnyException();
    }

    private WmsRequestLineDTO line(String productionOrderCode, double quantity) {
        return line(ORDER_ID, productionOrderCode, quantity);
    }

    private WmsRequestLineDTO line(Long productionOrderId, String productionOrderCode, double quantity) {
        return WmsRequestLineDTO.builder()
                .prdOrdId(productionOrderId)
                .prdOrdCode(productionOrderCode)
                .itemId(MATERIAL_ID)
                .reqQuantity(quantity)
                .executedQuantity(0D)
                .build();
    }

    private PrdOrdMatReqDTO requirement(String productionOrderCode, BigDecimal quantity) {
        return requirement(ORDER_ID, productionOrderCode, quantity);
    }

    private PrdOrdMatReqDTO requirement(Long productionOrderId, String productionOrderCode, BigDecimal quantity) {
        return PrdOrdMatReqDTO.builder()
                .productionOrderId(productionOrderId)
                .productionOrderCode(productionOrderCode)
                .materials(List.of(PrdOrdMatReqLineDTO.builder()
                        .materialId(MATERIAL_ID)
                        .requiredQuantity(quantity)
                        .build()))
                .build();
    }
}
