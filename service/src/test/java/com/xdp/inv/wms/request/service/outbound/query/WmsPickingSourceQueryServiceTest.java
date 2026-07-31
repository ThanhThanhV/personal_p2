package com.xdp.inv.wms.request.service.outbound.query;

import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.service.outbound.WmsPickingAvailabilityService;
import com.xdp.inv.wms.request.dto.WmsPickingReferenceLineDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineRefDTO;
import com.xdp.inv.wms.request.dto.projection.WmsRequestLineRefProjection;
import com.xdp.inv.wms.request.mapper.WmsPickingReferenceMapper;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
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
    private WarehouseLocationRepo warehouseLocationRepo;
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
        availabilityService = new WmsPickingAvailabilityService(
                itemLocationRepo, warehouseLocationRepo, lotMasterRepo, taskLineRepo, pickingExecutionRepo);
        queryService = new WmsPickingSourceQueryService(
                requestHeaderRepo, requestLineRepo, allocationRepo, fulfillmentRepo,
                availabilityService, new WmsPickingReferenceMapper());
        context = RequestContext.of(1L, "test-user");
    }

    @Test
    void getLocationLinesExpandsNonLotItemPhysicalLocations() {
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

        WarehouseLocation locationA = WarehouseLocation.builder()
                .id(locAId)
                .code("LOC-A")
                .name("Vị trí A")
                .build();
        WarehouseLocation locationB = WarehouseLocation.builder()
                .id(locBId)
                .code("LOC-B")
                .name("Vị trí B")
                .build();

        when(warehouseLocationRepo.findByCompanyIdAndIdIn(any(), any()))
                .thenAnswer(inv -> Stream.of(locationA, locationB));
        when(taskLineRepo.streamActivePhysicalPlans(any(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(inv -> Stream.empty());
        when(pickingExecutionRepo.streamAllByCompanyIdAndItemIdInAndStateIn(any(), any(), any()))
                .thenAnswer(inv -> Stream.empty());

        List<WmsPickingReferenceLineDTO> result = queryService.getLocationLines(context, headerId);

        assertNotNull(result);
        assertEquals(2, result.size());

        WmsPickingReferenceLineDTO first = result.get(0);
        assertEquals(locAId, first.getFromLocationId());
        assertEquals("LOC-A", first.getFromLocationCode());
        assertEquals(0, new BigDecimal("40").compareTo(first.getSuggestedQuantity()));

        WmsPickingReferenceLineDTO second = result.get(1);
        assertEquals(locBId, second.getFromLocationId());
        assertEquals("LOC-B", second.getFromLocationCode());
        assertEquals(0, new BigDecimal("60").compareTo(second.getSuggestedQuantity()));
    }

    @Test
    void getLocationLinesFallsBackToRequestLineWhenNoPhysicalLocationAvailable() {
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
        assertEquals(1, result.size());
        WmsPickingReferenceLineDTO dto = result.get(0);
        assertEquals(lineId, dto.getRequestLineId());
        assertEquals(0, new BigDecimal("50").compareTo(dto.getSuggestedQuantity()));
        assertEquals(0, BigDecimal.ZERO.compareTo(dto.getPhysicalAvailable()));
    }
}
