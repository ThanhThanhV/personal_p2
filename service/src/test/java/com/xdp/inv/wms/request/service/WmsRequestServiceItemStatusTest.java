package com.xdp.inv.wms.request.service;

import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.wms.request.dto.WmsRequest;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.inv.wms.request.dto.WmsRequestResponse;
import com.xdp.inv.wms.request.handler.process_save.WmsRequestProcessSaveHandler;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.inv.wms.request.service.allocation.WmsRequestAllocationService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.service.WmsEnrichmentService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Mock;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WmsRequestServiceItemStatusTest {
    private static final RequestContext CONTEXT = RequestContext.of(137L, "tester");
    private static final String TYPE = ApplicationConstants.WmsRequestType.REQ_GI.getCode();
    @Mock
    WmsRequestHeaderRepo requestHeaderRepo;
    @Mock
    WmsRequestLineRepo requestLineRepo;
    @Mock
    WmsConfigService wmsConfigService;
    @Mock
    WmsEnrichmentService wmsEnrichmentService;
    @Mock
    WmsRequestProcessSaveHandler handler;
    @Mock
    ItemService itemService;
    @Mock
    ItemRepo itemRepo;
    @Mock
    WmsRequestAllocationService requestAllocationService;
    @InjectMocks
    WmsRequestService service;

    private WmsRequestHeader header;
    private List<WmsRequestLine> existingLines;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "processSaveHandlers", List.of(handler));
        ReflectionTestUtils.setField(itemService, "itemRepo", itemRepo);
        when(handler.supports(TYPE)).thenReturn(true);
        header = WmsRequestHeader.builder().id(10L).companyId(137L).code("REQ-GI-001")
                .type(TYPE).status(ApplicationConstants.STATUS_NEW).description("original")
                .wmsConfigData(Map.of("original", true)).wmsConfigVersion("original").build();
        existingLines = new ArrayList<>(List.of(
                WmsRequestLine.builder().id(30L).itemId(8L).reqQuantity(BigDecimal.ONE).build(),
                WmsRequestLine.builder().id(31L).itemId(6L).reqQuantity(BigDecimal.ONE).build()));
        when(requestHeaderRepo.findByCompanyIdAndId(137L, 10L)).thenReturn(Optional.of(header));
        when(requestLineRepo.findByCompanyIdAndRequestCode(137L, "REQ-GI-001")).thenReturn(existingLines);
        doCallRealMethod().when(itemService).validateActiveItems(eq(CONTEXT), anySet());
    }

    @ParameterizedTest
    @CsvSource({"true,0,item,6403", "false,0,item,6403",
            "true,1,service,6413", "false,1,service,6413", "true,1,asset,6413", "false,1,asset,6413"})
    void partialUpdateBlocksRetainedInvalidItemBeforeMutatingOrSaving(boolean showError, int status, String type, String code) {
        stubConfig();
        when(itemRepo.findItemDTOByIds(137L, Set.of(6L))).thenAnswer(call -> Stream.of(
                ItemDTO.builder().id(6L).code("INACTIVE").status(status).itemType(type).build()));
        WmsRequest request = request(showError, Set.of());

        if (showError) {
            BusinessException error = assertThrows(BusinessException.class, () -> update(request));
            assertEquals(code, error.getCode());
            assertArrayEquals(new Object[]{"INACTIVE"}, error.getArgs());
        } else {
            WmsRequestResponse response = update(request);
            assertTrue(response.getItem().isError());
            assertEquals("itemCode", response.getItem().getInfoMessages().get(0L).getFirst().getField());
        }
        assertEquals("original", header.getDescription());
        assertEquals("original", header.getWmsConfigVersion());
        assertEquals(8L, existingLines.getFirst().getItemId());
        verify(itemRepo).findItemDTOByIds(137L, Set.of(6L));
        verify(requestHeaderRepo, never()).save(any());
        verify(requestLineRepo, never()).saveAll(any());
        verify(requestLineRepo, never()).deleteAll(any());
        verifyNoInteractions(wmsEnrichmentService);
    }

    @Test
    void collectingInactiveItemErrorThroughSpringProxyDoesNotMarkOuterTransactionForRollback() {
        stubConfig();
        stubInactiveItem();
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        SimpleTransactionStatus participating = new SimpleTransactionStatus(false);
        when(manager.getTransaction(any())).thenReturn(participating);
        ProxyFactory proxy = new ProxyFactory(itemService);
        proxy.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        ReflectionTestUtils.setField(service, "itemService", proxy.getProxy());

        assertTrue(update(request(false, Set.of())).getItem().isError());

        verify(manager).commit(participating);
        verify(manager, never()).rollback(any());
        verify(requestLineRepo, never()).saveAll(any());
    }

    @Test
    void partialUpdateAllowsReplacingAndDeletingInactiveItems() {
        stubConfig();
        when(requestHeaderRepo.save(any())).thenAnswer(call -> call.getArgument(0));
        when(requestLineRepo.saveAll(any())).thenAnswer(call -> call.getArgument(0));

        WmsRequestResponse response = update(request(true, Set.of(31L)));

        assertFalse(response.getItem().isError());
        assertEquals(7L, existingLines.getFirst().getItemId());
        verify(itemService).validateActiveItems(CONTEXT, Set.of());
        verifyNoInteractions(itemRepo);
        verify(requestLineRepo).deleteAll(any());
        verify(requestLineRepo).saveAll(any());
    }

    @Test
    void linesOnlyUpdateAlsoBlocksRetainedInactiveItem() {
        stubInactiveItem();
        BusinessException error = assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                service, "updateRequestLinesOnlyLocked", CONTEXT, 10L, request(true, Set.of()).getLines()));
        assertEquals("6403", error.getCode());
        verify(itemRepo).findItemDTOByIds(137L, Set.of(6L));
        verify(requestLineRepo, never()).saveAll(any());
    }

    private WmsRequestResponse update(WmsRequest request) {
        return ReflectionTestUtils.invokeMethod(service, "updateRequestLocked", CONTEXT, 10L, request);
    }

    private WmsRequest request(boolean showError, Set<Long> deleteIds) {
        return WmsRequest.builder().showError(showError).deleteIds(deleteIds)
                .header(WmsRequestHeaderDTO.builder().type(TYPE).description("updated").build())
                .lines(List.of(WmsRequestLineDTO.builder().id(30L).itemId(7L).itemCode("ACTIVE")
                        .reqQuantity(2.0).unit("EA").build())).build();
    }

    private void stubConfig() {
        when(wmsConfigService.getWmsConfig(CONTEXT)).thenReturn(TenantWmsConfig.builder()
                .enableRequestPlanning(true).build());
        when(wmsConfigService.snapshot(eq(CONTEXT), anyMap(), any()))
                .thenReturn(Map.of(WmsConfigService.SNAPSHOT_VERSION_KEY, "updated"));
    }

    private void stubInactiveItem() {
        when(itemRepo.findItemDTOByIds(137L, Set.of(6L))).thenReturn(Stream.of(
                ItemDTO.builder().id(6L).code("INACTIVE").status(0).build()));
    }
}
