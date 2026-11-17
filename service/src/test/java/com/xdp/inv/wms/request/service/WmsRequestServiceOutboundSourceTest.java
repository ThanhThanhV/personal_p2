package com.xdp.inv.wms.request.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.wms.service.WmsEnrichmentService;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.wms.operation.model.PickingStockSource;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsPickingIssueLink;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingIssueLinkRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.request.dto.WmsRequestLineRefDTO;
import com.xdp.inv.wms.request.dto.projection.WmsRequestLineRefProjection;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Instant;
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
@MockitoSettings(strictness = Strictness.LENIENT)
class WmsRequestServiceOutboundSourceTest {

    @Mock
    WmsTaskRepo taskRepo;
    @Mock
    WmsTaskLineRepo taskLineRepo;
    @Mock
    WmsPickingExecutionRepo pickingExecutionRepo;
    @Mock
    WmsPickingIssueLinkRepo pickingIssueLinkRepo;
    @Mock
    WmsRequestHeaderRepo requestHeaderRepo;
    @Mock
    WmsRequestLineRepo requestLineRepo;
    @Mock
    LotMasterRepo lotMasterRepo;
    @Mock
    ItemWarehouseAllocationRepo allocationRepo;
    @Mock
    private MdInventoryCatalog mdCatalog;
    @Mock
    private WmsEnrichmentService wmsEnrichmentService;
    @InjectMocks
    WmsRequestService service;

    private final RequestContext context = RequestContext.of(137L, "tester");
    private final List<WmsTask> tasks = new ArrayList<>();
    private final List<WmsPickingExecution> executions = new ArrayList<>();
    private final List<WmsRequestLineRefProjection> projections = new ArrayList<>();
    private final List<WmsPickingIssueLink> links = new ArrayList<>();
    private WmsRequestHeader request;
    private LotMaster lot;
    private ItemWarehouseAllocation allocation;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(wmsEnrichmentService.enrichReferenceProjections(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyList()))
                .thenAnswer(call -> call.getArgument(1));
        request = WmsRequestHeader.builder().id(100L).companyId(137L).code("REQ-GI-100")
                .type("REQ-GI").status(ApplicationConstants.STATUS_APPROVED).state("IN_PROGRESS").build();
        lot = LotMaster.builder().id(40L).companyId(137L).code("LOT-ACTUAL")
                .itemId(10L).siteId(20L).warehouseId(30L).available(BigDecimal.TEN)
                .status(ApplicationConstants.STATUS_ACTIVE).build();
        allocation = ItemWarehouseAllocation.builder().id(400L).companyId(137L)
                .headerId(100L).transactionId(101L).itemWarehouseId(500L)
                .itemId(10L).siteId(20L).warehouseId(30L).remainingQuantity(BigDecimal.TEN)
                .type(ApplicationConstants.AllocationType.REQ_GI.getValue()).state("CONFIRMED")
                .status(ApplicationConstants.STATUS_ACTIVE).build();
        tasks.add(task(200L));
        executions.add(execution(300L, 200L));
        projections.add(projection());

        when(taskRepo.searchAvailableOutboundPickingTasks(eq(137L), anyString(), anyString(),
                any(), anyString(), any(), any())).thenAnswer(invocation -> {
            Pageable page = invocation.getArgument(6);
            int start = (int) Math.min(page.getOffset(), tasks.size());
            int end = Math.min(start + page.getPageSize(), tasks.size());
            return new PageImpl<>(tasks.subList(start, end), page, tasks.size());
        });
        when(taskRepo.findByCompanyIdAndId(eq(137L), anyLong())).thenAnswer(invocation ->
                tasks.stream().filter(task -> task.getId().equals(invocation.getArgument(1))).findFirst());
        when(pickingExecutionRepo.streamAllByCompanyIdAndTaskIdInAndStateIn(eq(137L), any(), any()))
                .thenAnswer(invocation -> {
                    Set<Long> taskIds = invocation.getArgument(1);
                    return executions.stream().filter(execution -> taskIds.contains(execution.getTaskId()));
                });
        when(pickingIssueLinkRepo.streamAllByCompanyIdAndPickingExecutionIdIn(eq(137L), any()))
                .thenAnswer(invocation -> links.stream());
        when(requestHeaderRepo.findAllByCompanyIdAndIdIn(eq(137L), any())).thenReturn(List.of(request));
        when(requestHeaderRepo.findByCompanyIdAndId(137L, 100L)).thenReturn(Optional.of(request));
        when(requestLineRepo.findReferenceLines(137L, 100L)).thenAnswer(invocation -> projections);
        when(requestLineRepo.findReferenceLinesByHeaderIds(eq(137L), any())).thenAnswer(invocation -> projections);
        when(taskLineRepo.findAllByCompanyIdAndIdIn(eq(137L), any())).thenAnswer(invocation -> {
            Set<Long> lineIds = invocation.getArgument(1);
            return tasks.stream().filter(task -> lineIds.contains(task.getId() + 1))
                    .map(task -> WmsTaskLine.builder().id(task.getId() + 1).taskId(task.getId())
                            .itemId(10L).siteId(20L).warehouseId(30L)
                            .refType("REQ-GI").refId(101L).requestHeaderId(100L)
                            .requestAllocationId(400L).inventoryStockId(500L).locationLotCode("PL-ACTUAL").build())
                    .toList();
        });
        when(lotMasterRepo.streamAllByCompanyIdAndIdIn(eq(137L), any()))
                .thenAnswer(invocation -> Stream.of(lot));
        when(allocationRepo.findByCompanyIdAndIdIn(eq(137L), any()))
                .thenAnswer(invocation -> Stream.of(allocation));
        when(mdCatalog.locationsByIds(eq(context), any())).thenReturn(Map.of(
                60L, WarehouseLocationDTO.builder().id(60L).code("SOURCE").build(),
                61L, WarehouseLocationDTO.builder().id(61L).code("STAGING").build()));
    }

    @ParameterizedTest
    @CsvSource({"search,closed-request", "detail,closed-request", "search,missing-lot", "detail,missing-lot",
            "search,expired-lot", "detail,expired-lot", "search,missing-allocation", "detail,missing-allocation",
            "search,wrong-item", "detail,wrong-item", "search,missing-request-line", "detail,missing-request-line",
            "search,cancelled-allocation", "detail,cancelled-allocation", "search,fully-claimed", "detail,fully-claimed",
            "search,inactive-lot", "detail,inactive-lot", "search,wrong-allocation-bucket", "detail,wrong-allocation-bucket",
            "search,wrong-unit", "detail,wrong-unit", "search,mixed-requests", "detail,mixed-requests",
            "search,named-lot-mismatch", "detail,named-lot-mismatch"})
    void referencesOnlyReturnUsableSourceRows(String endpoint, String defect) {
        switch (defect) {
            case "closed-request" -> request.setState("CLOSED");
            case "missing-lot" -> executions.getFirst().setLotId(null);
            case "expired-lot" -> lot.setExpiredDate(Instant.EPOCH);
            case "missing-allocation" -> executions.getFirst().setRequestAllocationId(null);
            case "wrong-item" -> lot.setItemId(999L);
            case "missing-request-line" -> projections.clear();
            case "cancelled-allocation" -> allocation.setState("CANCELLED");
            case "fully-claimed" -> links.add(link(BigDecimal.TEN, ApplicationConstants.STATUS_ACTIVE));
            case "inactive-lot" -> lot.setStatus(ApplicationConstants.STATUS_INACTIVE);
            case "wrong-allocation-bucket" -> allocation.setItemWarehouseId(999L);
            case "wrong-unit" -> executions.getFirst().setUnit("EA");
            case "named-lot-mismatch" -> when(projections.getFirst().getLotId()).thenReturn(999L);
            case "mixed-requests" -> {
                WmsPickingExecution second = execution(301L, 200L);
                second.setRequestHeaderId(999L);
                executions.add(second);
            }
            default -> throw new IllegalArgumentException(defect);
        }

        if ("search".equals(endpoint)) {
            var result = service.searchAvailableOutboundRequests(context, null, PageRequest.of(0, 20));
            assertTrue(result.isEmpty());
            assertEquals(0, result.getTotalElements());
        } else {
            assertTrue(service.getAvailableOutboundLines(context, 200L).isEmpty());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void searchAndDetailKeepActualLotBucketReferencesAndUnclaimedQuantity(boolean namedLot) {
        when(projections.getFirst().getLotId()).thenReturn(namedLot ? 40L : null);
        links.add(link(new BigDecimal("3"), ApplicationConstants.STATUS_ACTIVE));
        links.add(link(new BigDecimal("2"), ApplicationConstants.STATUS_INACTIVE));
        var page = service.searchAvailableOutboundRequests(context, null, PageRequest.of(0, 20));
        List<WmsRequestLineRefDTO> rows = service.getAvailableOutboundLines(context, page.getContent().getFirst().getId());

        assertEquals(1, page.getTotalElements());
        assertEquals(7D, page.getContent().getFirst().getAvailableQuantity());
        assertEquals(1, rows.size());
        WmsRequestLineRefDTO row = rows.getFirst();
        assertEquals(101L, row.getId());
        assertEquals(200L, row.getPickingTaskId());
        assertEquals(201L, row.getPickingTaskLineId());
        assertEquals(300L, row.getPickingExecutionId());
        assertEquals(400L, row.getRequestAllocationId());
        assertEquals(40L, row.getLotId());
        assertEquals("LOT-ACTUAL", row.getLotCode());
        assertEquals("SOURCE", row.getFromLocationCode());
        assertEquals("STAGING", row.getToLocationCode());
        assertNull(row.getInventoryLocationId());
        assertEquals("WAREHOUSE", row.getInventoryLevel());
        assertEquals(7D, row.getAvailableQuantity());
        assertEquals(3D, row.getClaimedQuantity());
        assertEquals("KG", row.getUnit());
        assertEquals("ITEM-10", row.getItemCode());
        assertEquals("SITE-20", row.getSiteCode());
        assertEquals("WH-30", row.getWarehouseCode());
        verify(mdCatalog, never()).itemsByIds(any(), anySet());
        verify(mdCatalog, never()).sitesByIds(any(), anySet());
        verify(mdCatalog, never()).warehousesByIds(any(), anySet());
    }

    @Test
    void filtersBeforePagingAndKeepsExactTotalAcrossCandidateBatches() {
        for (long id = 201L; id <= 300L; id++) {
            tasks.add(task(id));
            WmsPickingExecution execution = execution(id + 1000, id);
            if (id < 300L) execution.setLotId(null);
            executions.add(execution);
        }
        executions.getFirst().setLotId(null);

        var result = service.searchAvailableOutboundRequests(context, null, PageRequest.of(0, 1));

        assertEquals(List.of(300L), result.getContent().stream().map(row -> row.getId()).toList());
        assertEquals(1, result.getTotalElements());
        verify(pickingExecutionRepo, times(2)).streamAllByCompanyIdAndTaskIdInAndStateIn(eq(137L), any(), any());
        verify(requestLineRepo, atMost(2)).findReferenceLinesByHeaderIds(eq(137L), any());
    }

    @Test
    void doPickingDetailsResolveMdLabelsOnceForMultipleExecutionsAndKeepRemainingQuantity() {
        executions.clear();
        WmsPickingExecution first = execution(300L, 200L);
        first.setRequestHeaderId(null);
        first.setRequestLineId(null);
        first.setRequestAllocationId(null);
        WmsPickingExecution second = execution(301L, 200L);
        second.setRequestHeaderId(null);
        second.setRequestLineId(null);
        second.setRequestAllocationId(null);
        executions.addAll(List.of(first, second));
        links.add(link(new BigDecimal("3.25"), ApplicationConstants.STATUS_ACTIVE));
        when(taskLineRepo.findAllByCompanyIdAndIdIn(137L, Set.of(201L))).thenReturn(List.of(
                WmsTaskLine.builder().id(201L).taskId(200L).refType("DO").refId(900L)
                        .refHeaderCode("DO-900").itemId(10L).siteId(20L).warehouseId(30L)
                        .quantity(BigDecimal.TEN).executedQuantity(BigDecimal.TEN).build()));
        when(mdCatalog.itemsByIds(context, Set.of(10L))).thenReturn(Map.of(10L,
                ItemDTO.builder().id(10L).code("MD-ITEM").name("Hàng MD").build()));
        when(mdCatalog.sitesByIds(context, Set.of(20L))).thenReturn(Map.of(20L,
                SiteDTO.builder().id(20L).code("MD-SITE").build()));
        when(mdCatalog.warehousesByIds(context, Set.of(30L))).thenReturn(Map.of(30L,
                WarehouseDTO.builder().id(30L).code("MD-WH").build()));

        List<WmsRequestLineRefDTO> result = service.getAvailableOutboundLines(context, 200L);

        assertEquals(2, result.size());
        WmsRequestLineRefDTO row = result.getFirst();
        assertEquals("MD-ITEM", row.getItemCode());
        assertEquals("Hàng MD", row.getItemName());
        assertEquals("MD-SITE", row.getSiteCode());
        assertEquals("MD-WH", row.getWarehouseCode());
        assertEquals("SOURCE", row.getLocationCode());
        assertEquals("LOT-ACTUAL", row.getLotCode());
        assertEquals("DO", row.getSourceRefType());
        assertEquals(900L, row.getSourceRefId());
        assertEquals("DO-900", row.getSourceRefHeaderCode());
        assertEquals(6.75, row.getAvailableQuantity());
        assertEquals(3.25, row.getClaimedQuantity());
        assertEquals(10.0, result.get(1).getAvailableQuantity());
        verify(mdCatalog).itemsByIds(context, Set.of(10L));
        verify(mdCatalog).sitesByIds(context, Set.of(20L));
        verify(mdCatalog).warehousesByIds(context, Set.of(30L));
        verify(mdCatalog).locationsByIds(context, Set.of(60L, 61L));
        verifyNoMoreInteractions(mdCatalog);
    }

    private WmsTask task(Long id) {
        return WmsTask.builder().id(id).companyId(137L).code("TSK-PICKING-" + id)
                .taskType("PICKING").status(ApplicationConstants.STATUS_APPROVED).state("COMPLETED").build();
    }

    private WmsPickingExecution execution(Long id, Long taskId) {
        return WmsPickingExecution.builder().id(id).companyId(137L).taskId(taskId).taskLineId(taskId + 1)
                .requestHeaderId(100L).requestLineId(101L).requestAllocationId(400L).inventoryStockId(500L)
                .itemId(10L).siteId(20L).warehouseId(30L).lotId(40L)
                .sourceLocationId(60L).targetLocationId(61L).stockSource(PickingStockSource.OFFICIAL_STOCK)
                .quantity(BigDecimal.TEN).unit("KG").locationMode("CONFIRM_ONLY")
                .status(ApplicationConstants.STATUS_ACTIVE).state("PICKED").build();
    }

    private WmsPickingIssueLink link(BigDecimal quantity, Integer status) {
        return WmsPickingIssueLink.builder().companyId(137L).pickingExecutionId(300L)
                .quantity(quantity).status(status).build();
    }

    private WmsRequestLineRefProjection projection() {
        WmsRequestLineRefProjection row = mock(WmsRequestLineRefProjection.class);
        when(row.getId()).thenReturn(101L);
        when(row.getHeaderId()).thenReturn(100L);
        when(row.getItemId()).thenReturn(10L);
        when(row.getItemCode()).thenReturn("ITEM-10");
        when(row.getSiteId()).thenReturn(20L);
        when(row.getSiteCode()).thenReturn("SITE-20");
        when(row.getWarehouseId()).thenReturn(30L);
        when(row.getWarehouseCode()).thenReturn("WH-30");
        when(row.getLocationId()).thenReturn(null);
        when(row.getLotId()).thenReturn(null);
        when(row.getLotCode()).thenReturn("REQUEST-LOT");
        when(row.getUnit()).thenReturn("KG");
        when(row.getReqQuantity()).thenReturn(BigDecimal.TEN);
        return row;
    }
}
