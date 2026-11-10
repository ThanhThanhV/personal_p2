package com.xdp.inv.wms.request.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.wms.operation.service.outbound.WmsPickingStockService;
import com.xdp.inv.wms.request.dto.*;
import com.xdp.inv.wms.request.handler.process_save.WmsRequestProcessSaveHandler;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.inv.wms.request.service.allocation.WmsRequestAllocationService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.service.WmsEnrichmentService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Mock;
import org.mockito.Spy;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WmsRequestServiceStockValidationTest {
    private static final RequestContext CONTEXT = RequestContext.of(137L, "tester");
    private static final String TYPE = ApplicationConstants.WmsRequestType.REQ_GI.getCode();
    private final ItemWarehouseRepo stockRepo = mock(ItemWarehouseRepo.class);
    private final LotMasterRepo lotRepo = mock(LotMasterRepo.class);
    @Mock
    WmsRequestHeaderRepo requestHeaderRepo;
    @Mock
    WmsRequestLineRepo requestLineRepo;
    @Mock
    WmsConfigService wmsConfigService;
    @Mock
    WmsEnrichmentService wmsEnrichmentService;
    @Mock
    WmsGiExecutionPolicyService giExecutionPolicyService;
    @Mock
    WmsRequestProcessSaveHandler handler;
    @Mock
    private MdInventoryCatalog mdCatalog;
    @Mock
    RedisLockService redisLockService;
    @Mock
    TransactionTemplate transactionTemplate;
    @Mock
    SupportService supportService;
    @Spy
    WmsRequestAllocationService allocationService = new WmsRequestAllocationService(
            null, stockRepo, null, null, new WmsPickingStockService(null, lotRepo, null, null, null));
    @InjectMocks
    WmsRequestService service;
    private WmsRequestHeader header;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "processSaveHandlers", List.of(handler));
        lenient().when(handler.supports(TYPE)).thenReturn(true);
        header = WmsRequestHeader.builder().id(100L).companyId(137L).code("REQ-GI-TEST")
                .type(TYPE).status(ApplicationConstants.STATUS_NEW).description("original")
                .wmsConfigData(Map.of("original", true)).wmsConfigVersion("original").build();
        lenient().when(wmsConfigService.getWmsConfig(CONTEXT)).thenReturn(TenantWmsConfig.builder()
                .enableRequestPlanning(true).build());
        lenient().when(wmsConfigService.snapshot(eq(CONTEXT), any(), any()))
                .thenReturn(Map.of(WmsConfigService.SNAPSHOT_VERSION_KEY, "updated"));
        lenient().when(requestHeaderRepo.save(any())).thenAnswer(call -> {
            WmsRequestHeader saved = call.getArgument(0);
            saved.setId(100L);
            return saved;
        });
        lenient().when(requestLineRepo.saveAll(any())).thenAnswer(call -> call.getArgument(0));
        lenient().when(lotRepo.streamPickingLots(eq(137L), anySet(), anySet(), anySet()))
                .thenAnswer(call -> Stream.of(lot(null, "100")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "1"})
    void createRejectsMissingOrInsufficientStockBeforeAnyWrite(String available) {
        stocks(available.equals("0") ? List.of() : List.of(stock(null, available)));

        BusinessException error = assertThrows(BusinessException.class,
                () -> create(request(true, dto(null, 2))));

        assertEquals(ApplicationConstants.ValidationCode.wms_request_validate_not_enough_stock.getCode(), error.getCode());
        assertNoWrites();
    }

    @Test
    void createAggregatesRowsSharingTheSameOfficialBucket() {
        stocks(List.of(stock(null, "3")));
        assertThrows(BusinessException.class, () -> create(request(true, dto(null, 2), dto(null, 2))));
        assertNoWrites();
    }

    @Test
    void createRejectsMissingEligibleLotsEvenWhenOfficialStockIsEnough() {
        stocks(List.of(stock(null, "10")));
        when(lotRepo.streamPickingLots(eq(137L), anySet(), anySet(), anySet())).thenReturn(Stream.empty());

        BusinessException error = assertThrows(BusinessException.class, () -> create(request(true, dto(null, 2))));

        assertEquals(ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity.getCode(), error.getCode());
        assertNoWrites();
    }

    @Test
    void collectedStockErrorDoesNotSaveAnything() {
        stocks(List.of());
        WmsRequestResponse response = create(request(false, dto(null, 2)));
        assertTrue(response.getItem().isError());
        assertEquals("reqQuantity", response.getItem().getInfoMessages().get(1L).getFirst().getField());
        assertNoWrites();
    }

    @Test
    void collectedLotErrorDoesNotSaveAnything() {
        stocks(List.of(stock(null, "10")));
        when(lotRepo.streamPickingLots(eq(137L), anySet(), anySet(), anySet())).thenReturn(Stream.empty());
        assertTrue(create(request(false, dto(null, 2))).getItem().isError());
        assertNoWrites();
    }

    @Test
    void validDraftDoesNotReserveOrChangeOfficialStockOrForceALot() {
        ItemWarehouse stock = stock(null, "4");
        stocks(List.of(stock));
        WmsRequest request = request(true, dto(null, 2), dto(null, 2));

        assertFalse(create(request).getItem().isError());

        assertEquals(new BigDecimal("4"), stock.getAvailable());
        assertEquals(BigDecimal.ZERO, stock.getAllocatedGi());
        assertNull(request.getLines().getFirst().getLotId());
        verify(stockRepo, never()).saveAll(any());
        verify(requestHeaderRepo).save(any());
        verify(requestLineRepo).saveAll(argThat(lines -> {
            List<WmsRequestLine> saved = new ArrayList<>();
            lines.forEach(saved::add);
            return saved.size() == 2 && saved.stream().allMatch(line -> line.getHeaderId().equals(100L) && line.getLotId() == null);
        }));
    }

    @Test
    void manualRequestCodeIsNormalizedBeforeDuplicateCheckLockingAndSavingLines() {
        mockPublicCreate();
        stocks(List.of(stock(null, "4")));
        WmsRequest request = request(true, dto(null, 2));
        request.getHeader().setCode(" req-gi_test.01 ");

        service.createRequest(CONTEXT, request);

        assertEquals("REQ-GI_TEST.01", request.getHeader().getCode());
        verify(redisLockService).execute(eq(RedisLockService.LockKeyBuilder.wmsRequestCode(137L, "REQ-GI_TEST.01")), any());
        verify(requestHeaderRepo).existsByCompanyIdAndCodeIgnoreCase(137L, "REQ-GI_TEST.01");
        verify(requestHeaderRepo).save(argThat(value -> value.getCode().equals("REQ-GI_TEST.01")));
        verify(requestLineRepo).saveAll(argThat(values -> {
            List<WmsRequestLine> saved = new ArrayList<>();
            values.forEach(saved::add);
            return saved.size() == 1 && saved.getFirst().getHeaderCode().equals("REQ-GI_TEST.01");
        }));
    }

    @ParameterizedTest
    @ValueSource(strings = {"req-gi_test.01", "REQ-GI_TEST.01"})
    void duplicateRequestCodeFailsBeforeWriting(String code) {
        mockPublicCreate();
        WmsRequest request = request(true, dto(null, 2));
        request.getHeader().setCode(code);
        when(requestHeaderRepo.existsByCompanyIdAndCodeIgnoreCase(137L, "REQ-GI_TEST.01")).thenReturn(true);

        BusinessException error = assertThrows(BusinessException.class, () -> service.createRequest(CONTEXT, request));

        assertEquals(ApplicationConstants.ValidationCode.wms_request_validate_exists_code.getCode(), error.getCode());
        assertNoWrites();
    }

    @Test
    void automaticRequestCodeIsValidatedBeforeLocking() {
        WmsRequest request = request(true, dto(null, 2));
        request.getHeader().setCode(null);
        when(supportService.generateCode(eq(CONTEXT), any(), any(), anyMap())).thenReturn("REQ INVALID");

        assertThrows(BusinessException.class, () -> service.createRequest(CONTEXT, request));

        verifyNoInteractions(redisLockService);
        assertNoWrites();
    }

    @Test
    void requestCodeCannotBeChangedByUpdate() {
        WmsRequest request = request(true, dto(null, 2));
        request.getHeader().setCode("REQ-GI-CHANGED");
        when(requestHeaderRepo.findByCompanyIdAndId(137L, 100L)).thenReturn(Optional.of(header));

        BusinessException error = assertThrows(BusinessException.class, () -> update(request));

        assertEquals(ApplicationConstants.ValidationCode.not_change_document_code.getCode(), error.getCode());
        assertEquals("REQ-GI-TEST", header.getCode());
        assertNoWrites();
    }

    private void mockPublicCreate() {
        when(redisLockService.execute(anyString(), any())).thenAnswer(invocation ->
                invocation.<Supplier<?>>getArgument(1).get());
        when(transactionTemplate.execute(any())).thenAnswer(invocation ->
                invocation.<TransactionCallback<?>>getArgument(0).doInTransaction(null));
    }

    @Test
    void updateIncludesRetainedRowsAndDoesNotMutateEntitiesWhenCollectingAnError() {
        WmsRequestLine changed = line(1L, 1);
        WmsRequestLine retained = line(2L, 3);
        existing(changed, retained);
        stocks(List.of(stock(null, "4")));

        assertTrue(update(request(false, dto(1L, 2))).getItem().isError());

        assertEquals(BigDecimal.ONE, changed.getReqQuantity());
        assertEquals("original", header.getDescription());
        assertEquals("original", header.getWmsConfigVersion());
        assertNoWrites();
    }

    @Test
    void updateExcludesDeletedRowsAndCountsReplacementOnlyOnce() {
        existing(line(1L, 3), line(2L, 3));
        stocks(List.of(stock(null, "2")));
        WmsRequest request = request(true, dto(1L, 2));
        request.setDeleteIds(Set.of(2L));

        assertFalse(update(request).getItem().isError());

        verify(requestLineRepo).deleteAll(argThat(lines -> lines.iterator().next().getId().equals(2L)));
        verify(requestLineRepo).saveAll(any());
    }

    @Test
    void linesOnlyUpdateIncludesRetainedRowsBeforeWritingOrMutating() {
        WmsRequestLine changed = line(1L, 1);
        existing(changed, line(2L, 3));
        stocks(List.of(stock(null, "4")));

        assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(service,
                "updateRequestLinesOnlyLocked", CONTEXT, 100L, List.of(dto(1L, 2))));

        assertEquals(BigDecimal.ONE, changed.getReqQuantity());
        assertNoWrites();
    }

    @Test
    void doesNotUseWarehouseStockForARequestAtAnotherOfficialLocation() {
        stocks(List.of(stock(null, "10")));
        WmsRequestLineDTO dto = dto(null, 2);
        dto.setLocationId(40L);
        assertThrows(BusinessException.class, () -> create(request(true, dto)));
        assertNoWrites();
    }

    @Test
    void expiredLotCannotMakeADraftPassStockValidation() {
        stocks(List.of(stock(null, "10")));
        LotMaster expired = lot(null, "10");
        expired.setExpiredDate(Instant.parse("2000-01-01T00:00:00Z"));
        when(lotRepo.streamPickingLots(eq(137L), anySet(), anySet(), anySet())).thenReturn(Stream.of(expired));

        assertThrows(BusinessException.class, () -> create(request(true, dto(null, 2))));
        assertNoWrites();
    }

    @Test
    void quantitiesSharingALotAreValidatedTogether() {
        stocks(List.of(stock(null, "10")));
        when(lotRepo.streamPickingLots(eq(137L), anySet(), anySet(), anySet()))
                .thenAnswer(call -> Stream.of(lot(null, "3")));
        assertThrows(BusinessException.class, () -> create(request(true, dto(null, 2), dto(null, 2))));
        assertNoWrites();
    }

    @Test
    void clientCountersCannotHideLotShortageOnAnExistingDraft() {
        existing(line(1L, 1));
        stocks(List.of(stock(null, "10")));
        when(lotRepo.streamPickingLots(eq(137L), anySet(), anySet(), anySet()))
                .thenAnswer(call -> Stream.of(lot(null, "1")));
        WmsRequestLineDTO changed = dto(1L, 3);
        changed.setExecutedQuantity(1.0);
        changed.setCancelledQuantity(1.0);

        assertThrows(BusinessException.class, () -> update(request(true, changed)));
        assertNoWrites();
    }

    @Test
    void draftAtAnExactOfficialLocationCanBeSavedWithoutSelectingALot() {
        stocks(List.of(stock(40L, "2")));
        when(lotRepo.streamPickingLots(eq(137L), anySet(), anySet(), anySet()))
                .thenAnswer(call -> Stream.of(lot(40L, "2")));
        WmsRequestLineDTO row = dto(null, 2);
        row.setLocationId(40L);

        assertFalse(create(request(true, row)).getItem().isError());
        verify(stockRepo, times(1)).findByCompanyIdAndItemIdInAndWarehouseIdInAndSiteIdIn(
                137L, Set.of(10L), Set.of(30L), Set.of(20L));
        verify(lotRepo, times(1)).streamPickingLots(137L, Set.of(20L), Set.of(30L), Set.of(10L));
    }

    @Test
    void inactiveStockDoesNotCountTowardAvailableQuantity() {
        ItemWarehouse inactive = stock(null, "10");
        inactive.setStatus(ApplicationConstants.ENTITY_INACTIVE);
        stocks(List.of(inactive));
        assertThrows(BusinessException.class, () -> create(request(true, dto(null, 2))));
        assertNoWrites();
    }

    @Test
    void linesOnlyUpdateValidatesTheResolvedItemBeforeSaving() {
        existing(line(1L, 1));
        stocks(List.of(stock(null, "2")));
        WmsRequestLineDTO changed = dto(1L, 2);
        changed.setItemId(null);
        changed.setItemCode("ITEM-TEST");
        when(handler.validate(eq(CONTEXT), any(), anyList(), eq(true))).thenAnswer(call -> {
            List<WmsRequestLineDTO> rows = call.getArgument(2);
            rows.getFirst().setItemId(10L);
            return Map.of();
        });

        Map<?, ?> errors = ReflectionTestUtils.invokeMethod(service, "updateRequestLinesOnlyLocked",
                CONTEXT, 100L, List.of(changed));

        assertTrue(errors.isEmpty());
        verify(requestLineRepo).saveAll(argThat(lines -> {
            WmsRequestLine saved = lines.iterator().next();
            return saved.getItemId().equals(10L) && saved.getReqQuantity().compareTo(new BigDecimal("2")) == 0;
        }));
    }

    @Test
    void syncedRequestChecksExistingCodeWithoutCaseBeforeCreatingAnything() {
        InvHeaderDTO source = InvHeaderDTO.builder()
                .code("GR-SYNC-TEST")
                .transaction("GR")
                .transType("GR")
                .refCode("po-test")
                .build();
        when(requestHeaderRepo.existsByCompanyIdAndCodeIgnoreCase(137L, "REQ-PO-PO-TEST"))
                .thenReturn(true);

        service.processWmsSync(CONTEXT, source,
                List.of(InvTransactionDTO.builder().quantity(BigDecimal.ONE).unit("EA").build()));

        verify(requestHeaderRepo).existsByCompanyIdAndCodeIgnoreCase(137L, "REQ-PO-PO-TEST");
        verifyNoInteractions(wmsEnrichmentService);
        assertNoWrites();
    }

    @Test
    void syncedLocalOutboundRequestAlsoChecksStockBeforeCreatingItsHeader() {
        stocks(List.of());
        InvHeaderDTO source = InvHeaderDTO.builder().code("GI-SYNC-TEST").transaction("GI").syncAuto(false)
                .transType(ApplicationConstants.TransactionType.SI.getValue()).refCode("SO-TEST").build();
        when(giExecutionPolicyService.resolve(source)).thenReturn(WmsGiExecutionPolicyService.ExecutionMode.LOCAL_WMS);
        doAnswer(call -> {
            List<WmsRequestLine> lines = call.getArgument(1);
            lines.getFirst().setItemId(10L);
            lines.getFirst().setSiteId(20L);
            lines.getFirst().setWarehouseId(30L);
            return null;
        }).when(wmsEnrichmentService).enrichRequestLinesFromDTOs(eq(CONTEXT), anyList(), anyList());

        service.processWmsSync(CONTEXT, source,
                List.of(InvTransactionDTO.builder().quantity(new BigDecimal("2")).unit("EA").build()));

        verify(stockRepo).findByCompanyIdAndItemIdInAndWarehouseIdInAndSiteIdIn(
                137L, Set.of(10L), Set.of(30L), Set.of(20L));
        assertNoWrites();
    }

    private WmsRequest request(boolean showError, WmsRequestLineDTO... lines) {
        return WmsRequest.builder().showError(showError)
                .header(WmsRequestHeaderDTO.builder().code("REQ-GI-TEST").type(TYPE).description("updated").build())
                .lines(List.of(lines)).build();
    }

    private WmsRequestLineDTO dto(Long id, double quantity) {
        return WmsRequestLineDTO.builder().id(id).itemId(10L).siteId(20L).warehouseId(30L)
                .reqQuantity(quantity).unit("EA").build();
    }

    private WmsRequestLine line(Long id, int quantity) {
        return WmsRequestLine.builder().id(id).headerId(100L).companyId(137L).itemId(10L).siteId(20L)
                .warehouseId(30L).reqQuantity(BigDecimal.valueOf(quantity)).unit("EA").build();
    }

    private ItemWarehouse stock(Long location, String available) {
        return ItemWarehouse.builder().id(50L).companyId(137L).itemId(10L).siteId(20L).warehouseId(30L)
                .locationId(location).status(ApplicationConstants.STATUS_ACTIVE).onHand(new BigDecimal("100"))
                .available(new BigDecimal(available)).allocatedGi(BigDecimal.ZERO).build();
    }

    private LotMaster lot(Long location, String available) {
        return LotMaster.builder().id(60L).companyId(137L).code("LOT-TEST").itemId(10L).siteId(20L)
                .warehouseId(30L).locationId(location).status(ApplicationConstants.STATUS_ACTIVE)
                .available(new BigDecimal(available)).build();
    }

    private void stocks(List<ItemWarehouse> stocks) {
        when(stockRepo.findByCompanyIdAndItemIdInAndWarehouseIdInAndSiteIdIn(137L, Set.of(10L), Set.of(30L), Set.of(20L)))
                .thenAnswer(call -> stocks.stream());
    }

    private void existing(WmsRequestLine... lines) {
        when(requestHeaderRepo.findByCompanyIdAndId(137L, 100L)).thenReturn(Optional.of(header));
        when(requestLineRepo.findByCompanyIdAndRequestCode(137L, header.getCode()))
                .thenReturn(new ArrayList<>(List.of(lines)));
    }

    private WmsRequestResponse create(WmsRequest request) {
        return ReflectionTestUtils.invokeMethod(service, "createRequestLocked", CONTEXT, request);
    }

    private WmsRequestResponse update(WmsRequest request) {
        return ReflectionTestUtils.invokeMethod(service, "updateRequestLocked", CONTEXT, 100L, request);
    }

    private void assertNoWrites() {
        verify(requestHeaderRepo, never()).save(any());
        verify(requestLineRepo, never()).saveAll(any());
        verify(requestLineRepo, never()).deleteAll(any());
        verify(stockRepo, never()).saveAll(any());
    }
}
