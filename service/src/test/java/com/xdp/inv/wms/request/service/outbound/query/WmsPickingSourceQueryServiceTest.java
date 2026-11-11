package com.xdp.inv.wms.request.service.outbound.query;

import java.util.function.Function;
import java.util.stream.Collectors;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.wms.service.WmsEnrichmentService;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.wms.operation.model.PickingStockSource;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.service.outbound.WmsPickingAvailabilityService;
import com.xdp.inv.wms.operation.service.outbound.WmsPickingStockService;
import com.xdp.inv.wms.request.dto.projection.WmsRequestLineRefProjection;
import com.xdp.inv.wms.request.dto.WmsPickingReferenceLineDTO;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderRefDTO;
import com.xdp.inv.wms.request.dto.WmsRequestSearch;
import com.xdp.inv.wms.request.mapper.WmsPickingReferenceMapper;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.Mock;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class WmsPickingSourceQueryServiceTest {

    @Mock
    private WmsRequestHeaderRepo requestHeaderRepo;
    @Mock
    private WmsRequestLineRepo requestLineRepo;
    @Mock
    private ItemWarehouseAllocationRepo allocationRepo;
    @Mock
    private WmsRequestFulfillmentRepo fulfillmentRepo;
    @Mock
    private ItemLocationRepo itemLocationRepo;
    @Mock
    private MdInventoryCatalog mdCatalog;
    @Mock
    private WmsEnrichmentService wmsEnrichmentService;
    @Mock
    private LotMasterRepo lotMasterRepo;
    @Mock
    private WmsTaskLineRepo taskLineRepo;
    @Mock
    private WmsPickingExecutionRepo pickingExecutionRepo;

    private WmsPickingAvailabilityService availabilityService;
    private WmsPickingSourceQueryService queryService;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        availabilityService = new WmsPickingAvailabilityService(new WmsPickingStockService(
                itemLocationRepo, lotMasterRepo, mdCatalog, taskLineRepo, pickingExecutionRepo));
        queryService = new WmsPickingSourceQueryService(
                requestHeaderRepo, wmsEnrichmentService, requestLineRepo, allocationRepo, fulfillmentRepo,
                availabilityService, new WmsPickingReferenceMapper());
        when(wmsEnrichmentService.enrichReferenceProjections(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyList()))
                .thenAnswer(call -> call.getArgument(1));
        context = RequestContext.of(1L, "test-user");
    }

    @Test
    void getLocationLinesRejectsPhysicalStockWithoutLotRegardlessOfItemFlag() {
        Long headerId = 100L;
        Long lineId = 101L;
        Long itemId = 500L;
        Long siteId = 10L;
        Long warehouseId = 20L;
        Long locAId = 301L;
        Long locBId = 302L;

        WmsRequestHeader header = WmsRequestHeader.builder()
                .id(headerId)
                .companyId(1L)
                .code("REQ-GI-100")
                .type(ApplicationConstants.WmsRequestType.REQ_GI.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode())
                .build();

        WmsRequestLine line = WmsRequestLine.builder()
                .id(lineId)
                .companyId(1L)
                .headerId(headerId)
                .headerCode("REQ-GI-100")
                .siteId(siteId)
                .warehouseId(warehouseId)
                .itemId(itemId)
                .reqQuantity(new BigDecimal("100"))
                .executedQuantity(BigDecimal.ZERO)
                .build();

        ItemWarehouseAllocation allocation = ItemWarehouseAllocation.builder()
                .id(999L)
                .companyId(1L)
                .headerId(headerId)
                .transactionId(lineId)
                .remainingQuantity(new BigDecimal("100"))
                .status(ApplicationConstants.STATUS_ACTIVE)
                .state(ApplicationConstants.AllocationState.HOLD.name())
                .type(ApplicationConstants.AllocationType.REQ_GI.getValue())
                .build();

        WmsRequestLineRefProjection projection = mock(WmsRequestLineRefProjection.class);
        when(projection.getId()).thenReturn(lineId);
        when(projection.getHeaderId()).thenReturn(headerId);
        when(projection.getHeaderCode()).thenReturn("REQ-GI-100");
        when(projection.getItemId()).thenReturn(itemId);
        when(projection.getItemCode()).thenReturn("NHO");
        when(projection.getItemName()).thenReturn("Nho Tươi");
        when(projection.getReqQuantity()).thenReturn(new BigDecimal("100"));
        when(projection.getExecutedQuantity()).thenReturn(BigDecimal.ZERO);
        when(projection.getSiteId()).thenReturn(siteId);
        when(projection.getWarehouseId()).thenReturn(warehouseId);

        when(requestHeaderRepo.findByCompanyIdAndId(any(), any())).thenReturn(Optional.of(header));
        when(requestLineRepo.findByCompanyIdAndHeaderId(any(), any())).thenReturn(List.of(line));
        when(requestLineRepo.findReferenceLines(any(), any())).thenReturn(List.of(projection));
        when(allocationRepo.findData(any(), any(), any(), any(), any()))
                .thenAnswer(inv -> Stream.of(allocation));
        when(fulfillmentRepo.streamAllByCompanyIdAndRequestLineIdIn(any(), any()))
                .thenAnswer(inv -> Stream.empty());

        // ItemLocation without lot management (lotId is null)
        ItemLocation locA = ItemLocation.builder()
                .id(1L)
                .companyId(1L)
                .siteId(siteId)
                .warehouseId(warehouseId)
                .locationId(locAId)
                .itemId(itemId)
                .lotId(null) // NON-LOT ITEM
                .available(new BigDecimal("40"))
                .onHand(new BigDecimal("40"))
                .build();

        ItemLocation locB = ItemLocation.builder()
                .id(2L)
                .companyId(1L)
                .siteId(siteId)
                .warehouseId(warehouseId)
                .locationId(locBId)
                .itemId(itemId)
                .lotId(null) // NON-LOT ITEM
                .available(new BigDecimal("60"))
                .onHand(new BigDecimal("60"))
                .build();

        when(itemLocationRepo.streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
                any(), any(), any(), any()))
                .thenAnswer(inv -> Stream.of(locA, locB));

        WarehouseLocationDTO locationA = WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE)
                .id(locAId)
                .code("LOC-A")
                .name("Vị trí A")
                .build();
        WarehouseLocationDTO locationB = WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE)
                .id(locBId)
                .code("LOC-B")
                .name("Vị trí B")
                .build();

        when(mdCatalog.locationsByIds(any(), any()))
                .thenAnswer(inv -> Stream.of(locationA, locationB).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));
        when(taskLineRepo.streamActivePhysicalPlans(any(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(inv -> Stream.empty());
        when(pickingExecutionRepo.streamAllByCompanyIdAndItemIdInAndStateIn(any(), any(), any()))
                .thenAnswer(inv -> Stream.empty());

        List<WmsPickingReferenceLineDTO> result = queryService.getLocationLines(context, headerId);

        assertNotNull(result);
        assertEquals(0, result.size());
    }

    @Test
    void getLocationLinesDoesNotInventStockWhenNoEligibleLotExists() {
        Long headerId = 200L;
        Long lineId = 201L;
        Long itemId = 600L;
        Long siteId = 10L;
        Long warehouseId = 20L;

        WmsRequestHeader header = WmsRequestHeader.builder()
                .id(headerId)
                .companyId(1L)
                .code("REQ-GI-200")
                .type(ApplicationConstants.WmsRequestType.REQ_GI.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode())
                .build();

        WmsRequestLine line = WmsRequestLine.builder()
                .id(lineId)
                .companyId(1L)
                .headerId(headerId)
                .headerCode("REQ-GI-200")
                .siteId(siteId)
                .warehouseId(warehouseId)
                .itemId(itemId)
                .reqQuantity(new BigDecimal("50"))
                .executedQuantity(BigDecimal.ZERO)
                .build();

        ItemWarehouseAllocation allocation = ItemWarehouseAllocation.builder()
                .id(888L)
                .companyId(1L)
                .headerId(headerId)
                .transactionId(lineId)
                .remainingQuantity(new BigDecimal("50"))
                .status(ApplicationConstants.STATUS_ACTIVE)
                .state(ApplicationConstants.AllocationState.HOLD.name())
                .type(ApplicationConstants.AllocationType.REQ_GI.getValue())
                .build();

        WmsRequestLineRefProjection projection = mock(WmsRequestLineRefProjection.class);
        when(projection.getId()).thenReturn(lineId);
        when(projection.getHeaderId()).thenReturn(headerId);
        when(projection.getHeaderCode()).thenReturn("REQ-GI-200");
        when(projection.getItemId()).thenReturn(itemId);
        when(projection.getItemCode()).thenReturn("CAM");
        when(projection.getItemName()).thenReturn("Cam Tươi");
        when(projection.getReqQuantity()).thenReturn(new BigDecimal("50"));
        when(projection.getExecutedQuantity()).thenReturn(BigDecimal.ZERO);
        when(projection.getSiteId()).thenReturn(siteId);
        when(projection.getWarehouseId()).thenReturn(warehouseId);

        when(requestHeaderRepo.findByCompanyIdAndId(any(), any())).thenReturn(Optional.of(header));
        when(requestLineRepo.findByCompanyIdAndHeaderId(any(), any())).thenReturn(List.of(line));
        when(requestLineRepo.findReferenceLines(any(), any())).thenReturn(List.of(projection));
        when(allocationRepo.findData(any(), any(), any(), any(), any()))
                .thenAnswer(inv -> Stream.of(allocation));
        when(fulfillmentRepo.streamAllByCompanyIdAndRequestLineIdIn(any(), any()))
                .thenAnswer(inv -> Stream.empty());

        // ItemLocation stream is empty (no physical location stock)
        when(itemLocationRepo.streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
                any(), any(), any(), any()))
                .thenAnswer(inv -> Stream.empty());

        List<WmsPickingReferenceLineDTO> result = queryService.getLocationLines(context, headerId);

        assertNotNull(result);
        assertEquals(0, result.size());
    }

    @Test
    void searchExcludesRequestsWithoutSelectableLotAndLocationLikeExpandedLines() {
        List<WmsRequestHeader> headers = List.of(header(100L), header(200L), header(300L), header(400L));
        List<WmsRequestLine> lines = List.of(
                line(100L, 101L, 500L, null, null, "1"),
                line(200L, 201L, 600L, 301L, null, "500"),
                line(300L, 301L, 700L, 301L, null, "2"),
                line(400L, 401L, 800L, 301L, null, "1")
        );
        LotMaster expired = lot(740L, 800L, 301L, "10");
        expired.setExpiredDate(Instant.EPOCH);
        WmsPickingExecution picked = WmsPickingExecution.builder()
                .lotId(640L).itemId(600L).sourceLocationId(302L)
                .stockSource(PickingStockSource.ITEM_LOCATION)
                .locationMode(ApplicationConstants.PickingLocationMode.CONFIRM_ONLY.getCode())
                .quantity(new BigDecimal("500")).issuedQuantity(BigDecimal.ZERO)
                .build();
        stubSources(headers, lines, List.of(
                lot(540L, 500L, null, "20"),
                lot(640L, 600L, 301L, "500"),
                lot(700L, 700L, 301L, "25"), expired
        ), List.of(physical(640L, 600L, 302L, "1000")), List.of(picked));

        Page<WmsRequestHeaderRefDTO> result = queryService.search(context, keyword(), PageRequest.of(0, 20));

        assertEquals(List.of(300L), result.getContent().stream().map(WmsRequestHeaderRefDTO::getId).toList());
        assertEquals(1, result.getTotalElements());
        for (WmsRequestHeader request : headers) {
            assertEquals(Objects.equals(request.getId(), 300L),
                    !queryService.getLocationLines(context, request.getId()).isEmpty());
        }
    }

    @Test
    void searchPaginatesAfterEligibilityAndKeepsSuggestionsIndependentBetweenRequests() {
        stubSources(List.of(header(100L), header(200L), header(300L)), List.of(
                line(100L, 101L, 600L, null, null, "1"),
                line(200L, 201L, 500L, 301L, null, "1"),
                line(300L, 301L, 500L, 301L, null, "1")
        ), List.of(lot(540L, 500L, 301L, "1")), List.of(), List.of());

        Page<WmsRequestHeaderRefDTO> first = queryService.search(context, keyword(), PageRequest.of(0, 1));
        Page<WmsRequestHeaderRefDTO> second = queryService.search(context, keyword(), PageRequest.of(1, 1));
        Page<WmsRequestHeaderRefDTO> beyond = queryService.search(context, keyword(), PageRequest.of(2, 1));

        assertEquals(List.of(200L), first.getContent().stream().map(WmsRequestHeaderRefDTO::getId).toList());
        assertEquals(List.of(300L), second.getContent().stream().map(WmsRequestHeaderRefDTO::getId).toList());
        assertEquals(1D, first.getContent().getFirst().getAvailableQuantity());
        assertEquals(1D, second.getContent().getFirst().getAvailableQuantity());
        assertEquals(2, first.getTotalElements());
        assertEquals(2, second.getTotalElements());
        assertEquals(2, beyond.getTotalElements());
        assertTrue(beyond.isEmpty());
        verify(lotMasterRepo, times(3)).streamPickingLots(eq(1L), any(), any(), any());
        verify(requestLineRepo, never()).findReferenceLines(any(), any());
    }

    @Test
    void searchFillsPageAcrossCandidateBatchesAndCountsOnlyEligibleHeaders() {
        List<WmsRequestHeader> headers = LongStream.rangeClosed(1, 102).mapToObj(this::header).toList();
        List<WmsRequestLine> lines = headers.stream()
                .map(request -> line(request.getId(), 1000L + request.getId(), 500L,
                        request.getId() <= 100 ? null : 301L, null, "1"))
                .toList();
        stubSources(headers, lines, List.of(lot(540L, 500L, 301L, "1")), List.of(), List.of());

        Page<WmsRequestHeaderRefDTO> result = queryService.search(context, keyword(), PageRequest.of(0, 20));

        assertEquals(List.of(101L, 102L), result.getContent().stream().map(WmsRequestHeaderRefDTO::getId).toList());
        assertEquals(2, result.getTotalElements());
        verify(requestLineRepo, times(2)).findReferenceLinesByHeaderIds(eq(1L), any());
        verify(lotMasterRepo, times(2)).streamPickingLots(eq(1L), any(), any(), any());
    }

    @Test
    void searchSummarizesSelectableQuantityAndCountsRequestLinesRatherThanLocationRows() {
        stubSources(List.of(header(100L)), List.of(
                line(100L, 101L, 500L, 301L, null, "10"),
                line(100L, 102L, 600L, 301L, null, "3")
        ), List.of(lot(540L, 500L, 301L, "5")), List.of(
                physical(540L, 500L, 302L, "1"),
                physical(540L, 500L, 303L, "1")
        ), List.of());

        WmsRequestHeaderRefDTO result = queryService.search(context, keyword(), PageRequest.of(0, 20))
                .getContent().getFirst();
        List<WmsPickingReferenceLineDTO> detail = queryService.getLocationLines(context, 100L);

        assertEquals(3, detail.size());
        assertEquals(1, result.getAvailableLineCount());
        assertEquals(5D, result.getAvailableQuantity());
        assertEquals(detail.stream().map(WmsPickingReferenceLineDTO::getSuggestedQuantity)
                .reduce(BigDecimal.ZERO, BigDecimal::add).doubleValue(), result.getAvailableQuantity());
        assertEquals(13D, result.getRequestedQuantity());
        assertEquals(13D, result.getRemainingToPlan());
    }

    @Test
    void searchDoesNotUseAnotherLotForNamedLotRequest() {
        stubSources(List.of(header(100L)), List.of(line(100L, 101L, 500L, 301L, 999L, "1")),
                List.of(lot(540L, 500L, 301L, "25")), List.of(), List.of());

        Page<WmsRequestHeaderRefDTO> result = queryService.search(context, keyword(), PageRequest.of(0, 20));

        assertTrue(result.isEmpty());
        assertEquals(0, result.getTotalElements());
    }

    @Test
    void searchReturnsEmptyWithoutLoadingLinesOrStockWhenNoCandidateExists() {
        stubSources(List.of(), List.of(), List.of(), List.of(), List.of());

        Page<WmsRequestHeaderRefDTO> result = queryService.search(context, null, PageRequest.of(0, 20));

        assertTrue(result.isEmpty());
        assertEquals(0, result.getTotalElements());
        verify(requestLineRepo, never()).findReferenceLinesByHeaderIds(any(), any());
        verify(lotMasterRepo, never()).streamPickingLots(any(), any(), any(), any());
    }

    private void stubSources(
            List<WmsRequestHeader> headers,
            List<WmsRequestLine> lines,
            List<LotMaster> lots,
            List<ItemLocation> physical,
            List<WmsPickingExecution> executions
    ) {
        List<WmsRequestLineRefProjection> projections = new ArrayList<>();
        for (WmsRequestLine line : lines) {
            WmsRequestLineRefProjection projection = mock(WmsRequestLineRefProjection.class);
            when(projection.getId()).thenReturn(line.getId());
            when(projection.getHeaderId()).thenReturn(line.getHeaderId());
            when(projection.getItemId()).thenReturn(line.getItemId());
            when(projection.getSiteId()).thenReturn(line.getSiteId());
            when(projection.getWarehouseId()).thenReturn(line.getWarehouseId());
            when(projection.getLocationId()).thenReturn(line.getLocationId());
            when(projection.getLotId()).thenReturn(line.getLotId());
            when(projection.getReqQuantity()).thenReturn(line.getReqQuantity());
            projections.add(projection);
        }
        when(requestHeaderRepo.searchAvailableForPicking(eq(1L), eq("#"), any(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    Pageable pageable = inv.getArgument(8);
                    int start = (int) Math.min(pageable.getOffset(), headers.size());
                    int end = Math.min(start + pageable.getPageSize(), headers.size());
                    return new PageImpl<>(headers.subList(start, end), pageable, headers.size());
                });
        when(requestHeaderRepo.findByCompanyIdAndId(eq(1L), any()))
                .thenAnswer(inv -> headers.stream().filter(h -> h.getId().equals(inv.getArgument(1))).findFirst());
        when(requestLineRepo.findAllByCompanyIdAndHeaderIdIn(eq(1L), any()))
                .thenAnswer(inv -> {
                    Collection<Long> ids = inv.getArgument(1);
                    return lines.stream().filter(l -> ids.contains(l.getHeaderId())).toList();
                });
        when(requestLineRepo.findReferenceLinesByHeaderIds(eq(1L), any()))
                .thenAnswer(inv -> {
                    Collection<Long> ids = inv.getArgument(1);
                    return projections.stream().filter(l -> ids.contains(l.getHeaderId())).toList();
                });
        when(requestLineRepo.findByCompanyIdAndHeaderId(eq(1L), any()))
                .thenAnswer(inv -> lines.stream().filter(l -> l.getHeaderId().equals(inv.getArgument(1))).toList());
        when(requestLineRepo.findReferenceLines(eq(1L), any()))
                .thenAnswer(inv -> projections.stream().filter(l -> l.getHeaderId().equals(inv.getArgument(1))).toList());
        when(allocationRepo.findData(eq(1L), any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    Set<Long> ids = inv.getArgument(2);
                    return lines.stream().filter(l -> ids.contains(l.getId())).map(l -> ItemWarehouseAllocation.builder()
                            .id(l.getId() + 1000000L).transactionId(l.getId()).remainingQuantity(l.getReqQuantity())
                            .status(ApplicationConstants.STATUS_ACTIVE).state(ApplicationConstants.AllocationState.HOLD.name())
                            .build());
                });
        when(fulfillmentRepo.streamAllByCompanyIdAndRequestLineIdIn(eq(1L), any())).thenAnswer(inv -> Stream.empty());
        when(itemLocationRepo.streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(eq(1L), any(), any(), any()))
                .thenAnswer(inv -> physical.stream());
        when(lotMasterRepo.streamPickingLots(eq(1L), any(), any(), any())).thenAnswer(inv -> lots.stream());
        when(mdCatalog.locationsByIds(eq(context), any())).thenAnswer(inv -> Stream.of(
                WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE).id(301L).warehouseId(20L).isLeaf(true).code("A").build(),
                WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE).id(302L).warehouseId(20L).isLeaf(true).code("B").build(),
                WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE).id(303L).warehouseId(20L).isLeaf(true).code("C").build()
        ).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));
        when(taskLineRepo.streamActivePhysicalPlans(eq(1L), any(), any(), any(), any(), any(), any()))
                .thenAnswer(inv -> Stream.empty());
        when(pickingExecutionRepo.streamAllByCompanyIdAndItemIdInAndStateIn(eq(1L), any(), any()))
                .thenAnswer(inv -> executions.stream());
    }

    private WmsRequestSearch keyword() {
        WmsRequestSearch search = new WmsRequestSearch();
        search.setKeyword("#");
        return search;
    }

    private WmsRequestHeader header(long id) {
        return WmsRequestHeader.builder().id(id).companyId(1L).code("REQ-GI-" + id)
                .type(ApplicationConstants.WmsRequestType.REQ_GI.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()).build();
    }

    private WmsRequestLine line(Long headerId, Long id, Long itemId, Long locationId, Long lotId, String quantity) {
        return WmsRequestLine.builder().id(id).companyId(1L).headerId(headerId).itemId(itemId)
                .siteId(10L).warehouseId(20L).locationId(locationId).lotId(lotId)
                .reqQuantity(new BigDecimal(quantity)).executedQuantity(BigDecimal.ZERO).build();
    }

    private LotMaster lot(Long id, Long itemId, Long locationId, String available) {
        return LotMaster.builder().id(id).code("LOT-" + id).itemId(itemId).siteId(10L).warehouseId(20L)
                .locationId(locationId).available(new BigDecimal(available))
                .status(ApplicationConstants.STATUS_ACTIVE).build();
    }

    private ItemLocation physical(Long lotId, Long itemId, Long locationId, String available) {
        return ItemLocation.builder().itemId(itemId).siteId(10L).warehouseId(20L).locationId(locationId)
                .lotId(lotId).onHand(new BigDecimal(available)).available(new BigDecimal(available)).build();
    }
}
