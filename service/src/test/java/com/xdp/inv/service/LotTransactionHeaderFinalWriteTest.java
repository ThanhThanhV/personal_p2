package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import java.util.Map;

import com.xdp.inv.dto.request.LotTransactionRequest;
import com.xdp.inv.mobile.service.LotTransactionMobileService;
import com.xdp.inv.model.InvAudit;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.response.InfoResponse;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LotTransactionHeaderFinalWriteTest {
    @Mock LotTransactionRepo lotTransactionRepo;
    @Mock InvHeaderService headerService;
    @Mock InvAuditService auditService;
    @Mock MdInventoryCatalog mdCatalog;
    @Mock LotService lotService;
    @InjectMocks LotTransactionService service;
    @InjectMocks LotTransactionMobileService mobileService;

    final RequestContext context = RequestContext.of(137L, "tester");
    final InvHeader header = InvHeader.builder().id(10L).companyId(137L).refCode("99")
            .status(ApplicationConstants.STATUS_NEW).totalAmount(new BigDecimal("999")).build();

    @BeforeEach void setup() {
        when(headerService.findById(context, 10L)).thenReturn(header);
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void xoaVaSuaCungRequestChiGhiHeaderCuoiSauFlush(boolean mobile) {
        LotTransactionRequest request = requestWithUpdate(true);
        process(mobile, request);

        assertThat(header.getTotalAmount()).isEqualByComparingTo("10");
        var order = inOrder(lotTransactionRepo, headerService);
        order.verify(lotTransactionRepo).deleteByCompanyIdAndIdIn(137L, Set.of(9L));
        order.verify(lotTransactionRepo).saveAll(anyList());
        order.verify(lotTransactionRepo).flush();
        order.verify(headerService).writeFinalHeader(context, header);
        verify(headerService, never()).calculateTotalAmountByLotTrans(any(), any(), anySet());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void requestChiXoaVanGhiTongCuoiMotLan(boolean mobile) {
        doAnswer(call -> { header.setTotalAmount(BigDecimal.ZERO); return null; })
                .when(headerService).calculateTotalAmountByLotTrans(context, header, Set.of(9L));
        process(mobile, LotTransactionRequest.builder().deleteIds(Set.of(9L)).build());

        var order = inOrder(headerService, lotTransactionRepo);
        order.verify(headerService).calculateTotalAmountByLotTrans(context, header, Set.of(9L));
        order.verify(lotTransactionRepo).deleteByCompanyIdAndIdIn(137L, Set.of(9L));
        order.verify(lotTransactionRepo).flush();
        order.verify(headerService).writeFinalHeader(context, header);
        assertThat(header.getTotalAmount()).isZero();
        verify(lotTransactionRepo, never()).saveAll(anyList());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void validationLoiKhongXoaChiTietVaKhongGhiHeader(boolean mobile) {
        InfoResponse response = process(mobile, requestWithUpdate(false));

        assertThat(response.getInfoMessages()).isNotEmpty();
        verify(lotTransactionRepo, never()).deleteByCompanyIdAndIdIn(anyLong(), anySet());
        verify(lotTransactionRepo, never()).saveAll(anyList());
        verify(headerService, never()).writeFinalHeader(any(), any());
        verify(headerService, never()).calculateTotalAmountByLotTrans(any(), any(), anySet());
    }

    private LotTransactionRequest requestWithUpdate(boolean valid) {
        LotTransaction existing = LotTransaction.builder().id(20L).companyId(137L).invHeaderId(10L)
                .itemId(3L).siteId(4L).warehouseId(valid ? 5L : null)
                .quantity(new BigDecimal("2")).unitCost(BigDecimal.ONE).build();
        when(auditService.findByIdEntity(context, 99L)).thenReturn(new InvAudit());
        when(lotTransactionRepo.getLotTransactionBy(137L, 10L, Set.of(9L))).thenReturn(Stream.of(existing));
        when(mdCatalog.itemsByCodes(eq(context), anySet())).thenReturn(Map.of());
        when(lotService.findByCodes(eq(context), anySet())).thenReturn(Stream.empty());
        LotTransactionDTO row = new LotTransactionDTO();
        row.setId(20L);
        row.setUnitCost(new BigDecimal("5"));
        return LotTransactionRequest.builder().deleteIds(Set.of(9L)).transactions(List.of(row)).showError(true).build();
    }

    private InfoResponse process(boolean mobile, LotTransactionRequest request) {
        return mobile ? mobileService.processSave(context, 10L, request) : service.processSave(context, 10L, request);
    }
}
