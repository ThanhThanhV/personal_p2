package com.xdp.inv.wms.operation.service.outbound;

import java.util.function.Function;
import java.util.stream.Collectors;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.request.dto.WmsPickingLocationOptionDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineRefDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsPickingAvailabilityServiceTest {

    @Mock
    private ItemLocationRepo itemLocationRepo;

    @Mock
    private MdInventoryCatalog mdCatalog;

    @Mock
    private LotMasterRepo lotMasterRepo;

    @Mock
    private WmsTaskLineRepo taskLineRepo;

    @Mock
    private WmsPickingExecutionRepo pickingExecutionRepo;


    private WmsPickingAvailabilityService service;

    @BeforeEach
    void setUp() {
        service = new WmsPickingAvailabilityService(new WmsPickingStockService(
                itemLocationRepo, lotMasterRepo, mdCatalog, taskLineRepo, pickingExecutionRepo)
        );
    }

    @Test
    void suggestsPhysicalLocationsAndReturnsNamesWithoutChangingInventoryLocation() {
        RequestContext context = RequestContext.of(1L, "tester");
        WmsRequestLineRefDTO line = WmsRequestLineRefDTO.builder()
                .id(501L)
                .siteId(10L)
                .warehouseId(20L)
                .locationId(999L)
                .itemId(30L)
                .lotId(40L)
                .remainingToPlan(70D)
                .build();
        WmsRequestLineRefDTO secondLine = WmsRequestLineRefDTO.builder()
                .id(502L)
                .siteId(10L)
                .warehouseId(20L)
                .locationId(999L)
                .itemId(30L)
                .lotId(40L)
                .remainingToPlan(20D)
                .build();

        ItemLocation stockA = stock(101L, "40");
        ItemLocation stockB = stock(102L, "40");
        when(itemLocationRepo.streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
                1L,
                Set.of(10L),
                Set.of(20L),
                Set.of(30L)
        )).thenReturn(Stream.of(stockA, stockB));

        WmsTaskLine openPlan = WmsTaskLine.builder()
                .siteId(10L)
                .warehouseId(20L)
                .fromLocationId(101L)
                .itemId(30L)
                .lotId(40L)
                .quantity(new BigDecimal("10"))
                .executedQuantity(BigDecimal.ZERO)
                .build();
        when(taskLineRepo.streamActivePhysicalPlans(
                eq(1L),
                eq(ApplicationConstants.WmsTaskType.PICKING.getCode()),
                any(),
                eq(ApplicationConstants.WmsTaskState.CANCELLED.getCode()),
                eq(Set.of(10L)),
                eq(Set.of(20L)),
                eq(Set.of(30L))
        )).thenReturn(Stream.of(openPlan));

        WmsPickingExecution picked = WmsPickingExecution.builder()
                .siteId(10L)
                .warehouseId(20L)
                .sourceLocationId(102L)
                .itemId(30L)
                .lotId(40L)
                .locationMode(ApplicationConstants.PickingLocationMode.CONFIRM_ONLY.getCode())
                .quantity(new BigDecimal("5"))
                .issuedQuantity(new BigDecimal("2"))
                .state(ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name())
                .build();
        when(pickingExecutionRepo.streamAllByCompanyIdAndItemIdInAndStateIn(
                1L,
                Set.of(30L),
                Set.of(
                        ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                        ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name()
                )
        )).thenReturn(Stream.of(picked));

        when(mdCatalog.locationsByIds(eq(context), any())).thenReturn(Stream.of(
                location(101L, "A", "Kệ A"),
                location(102L, "B", "Kệ B")
        ).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));
        when(lotMasterRepo.streamPickingLots(eq(1L), any(), any(), any()))
                .thenReturn(Stream.of(LotMaster.builder()
                        .id(40L)
                        .code("LOT-001").itemId(30L).siteId(10L).warehouseId(20L).locationId(999L)
                        .status(ApplicationConstants.STATUS_ACTIVE).available(new BigDecimal("80"))
                        .build()));

        service.applyLocationOptions(context, List.of(line, secondLine));

        List<WmsPickingLocationOptionDTO> options = line.getLocationOptions();
        assertEquals(2, options.size());
        assertEquals("A", options.get(0).getFromLocationCode());
        assertEquals("Kệ A", options.get(0).getFromLocationName());
        assertEquals(new BigDecimal("30"), options.get(0).getPhysicalAvailable());
        assertEquals(new BigDecimal("30"), options.get(0).getSuggestedQuantity());
        assertEquals("B", options.get(1).getFromLocationCode());
        assertEquals("Kệ B", options.get(1).getFromLocationName());
        assertEquals(new BigDecimal("37"), options.get(1).getPhysicalAvailable());
        assertEquals(new BigDecimal("37"), options.get(1).getSuggestedQuantity());
        assertEquals(999L, line.getLocationId());

        // Dòng sau vẫn nhìn thấy toàn bộ nguồn vật lý thực. Gợi ý của dòng trước
        // không được làm physicalAvailable của API tham chiếu bị giảm giả.
        assertEquals(2, secondLine.getLocationOptions().size());
        assertEquals(
                new BigDecimal("30"),
                secondLine.getLocationOptions().get(0).getPhysicalAvailable()
        );
        assertEquals(
                new BigDecimal("37"),
                secondLine.getLocationOptions().get(1).getPhysicalAvailable()
        );
        assertEquals(
                BigDecimal.ZERO,
                secondLine.getLocationOptions().get(0).getSuggestedQuantity()
        );
    }

    @Test
    void aggregatesDuplicatePhysicalRowsIntoOneLocationOption() {
        RequestContext context = RequestContext.of(1L, "tester");
        WmsRequestLineRefDTO line = WmsRequestLineRefDTO.builder()
                .id(501L)
                .siteId(10L)
                .warehouseId(20L)
                .itemId(30L)
                .lotId(40L)
                .remainingToPlan(50D)
                .build();

        when(itemLocationRepo.streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
                1L,
                Set.of(10L),
                Set.of(20L),
                Set.of(30L)
        )).thenReturn(Stream.of(
                stock(101L, "20"),
                stock(101L, "30")
        ));
        when(taskLineRepo.streamActivePhysicalPlans(
                eq(1L),
                eq(ApplicationConstants.WmsTaskType.PICKING.getCode()),
                any(),
                eq(ApplicationConstants.WmsTaskState.CANCELLED.getCode()),
                eq(Set.of(10L)),
                eq(Set.of(20L)),
                eq(Set.of(30L))
        )).thenReturn(Stream.empty());
        when(pickingExecutionRepo.streamAllByCompanyIdAndItemIdInAndStateIn(
                1L,
                Set.of(30L),
                Set.of(
                        ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                        ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name()
                )
        )).thenReturn(Stream.empty());
        when(mdCatalog.locationsByIds(context, Set.of(101L)))
                .thenReturn(Stream.of(location(101L, "A", "Ká»‡ A")).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));
        when(lotMasterRepo.streamPickingLots(eq(1L), any(), any(), any()))
                .thenReturn(Stream.of(LotMaster.builder()
                        .id(40L)
                        .code("LOT-001").itemId(30L).siteId(10L).warehouseId(20L)
                        .status(ApplicationConstants.STATUS_ACTIVE).available(new BigDecimal("50"))
                        .build()));

        service.applyLocationOptions(context, List.of(line));

        assertEquals(1, line.getLocationOptions().size());
        assertEquals(
                new BigDecimal("50"),
                line.getLocationOptions().get(0).getOnHand()
        );
        assertEquals(
                new BigDecimal("50"),
                line.getLocationOptions().get(0).getPhysicalAvailable()
        );
    }

    private ItemLocation stock(Long locationId, String available) {
        BigDecimal quantity = new BigDecimal(available);
        return ItemLocation.builder()
                .siteId(10L)
                .warehouseId(20L)
                .locationId(locationId)
                .itemId(30L)
                .lotId(40L)
                .locationType("STORAGE")
                .onHand(quantity)
                .available(quantity)
                .build();
    }

    private WarehouseLocationDTO location(Long id, String code, String name) {
        return WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE)
                .id(id)
                .warehouseId(20L).isLeaf(true).code(code)
                .name(name)
                .build();
    }
}
