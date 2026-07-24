package com.xdp.inv.wms.operation.handler.process_save;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionCodeRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.service.PickingLocationMovementService;
import com.xdp.inv.wms.operation.service.PickingLotTransactionService;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class PickingTaskProcessSaveHandlerTest {

    @Mock private InvHeaderRepo invHeaderRepo;
    @Mock private InvTransactionRepo invTransactionRepo;
    @Mock private WmsRequestFulfillmentRepo fulfillmentRepo;
    @Mock private LotMasterRepo lotMasterRepo;
    @Mock private ItemLocationRepo itemLocationRepo;
    @Mock private WmsPickingExecutionRepo pickingExecutionRepo;
    @Mock private WmsPickingExecutionCodeRepo executionCodeRepo;
    @Mock private WmsConfigService configService;
    @Mock private PickingLocationMovementService movementService;
    @Mock private PickingLotTransactionService lotTransactionService;
    @Mock private WarehouseLocationRepo warehouseLocationRepo;
    @Mock private WarehouseRepo warehouseRepo;
    @Mock private SiteRepo siteRepo;

    private PickingTaskProcessSaveHandler handler;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        handler = new PickingTaskProcessSaveHandler(
                invHeaderRepo,
                invTransactionRepo,
                fulfillmentRepo,
                lotMasterRepo,
                itemLocationRepo,
                pickingExecutionRepo,
                executionCodeRepo,
                configService,
                movementService,
                lotTransactionService
        );
        ReflectionTestUtils.setField(handler, "warehouseLocationRepo", warehouseLocationRepo);
        ReflectionTestUtils.setField(handler, "warehouseRepo", warehouseRepo);
        ReflectionTestUtils.setField(handler, "siteRepo", siteRepo);
        context = RequestContext.of(1L, "tester");
    }

    @Test
    void validatesPartialPickingForPendingDirectGiWithoutFulfillment() {
        WmsTask task = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .build();
        WmsTaskLine line = WmsTaskLine.builder()
                .id(30L)
                .companyId(1L)
                .taskId(20L)
                .itemId(1L)
                .siteId(2L)
                .warehouseId(3L)
                .refId(101L)
                .refType(ApplicationConstants.WmsRefType.GI.getCode())
                .refHeaderCode("GI-001")
                .quantity(new BigDecimal("5"))
                .executedQuantity(BigDecimal.ZERO)
                .unit("EA")
                .build();
        WmsTaskExecutionDTO execution = WmsTaskExecutionDTO.builder()
                .taskLineId(30L)
                .actualLocationCode("LOC-01")
                .actualLotCode("LOT-01")
                .actualQuantity(new BigDecimal("2"))
                .idempotencyKey("PDA-001")
                .build();
        Warehouse warehouse = Warehouse.builder().id(3L).siteId(2L).build();
        Site site = Site.builder().id(2L).isLocation(true).build();
        WarehouseLocation location = WarehouseLocation.builder()
                .id(4L).warehouseId(3L).code("LOC-01").isLeaf(true).build();
        LotMaster lot = LotMaster.builder()
                .id(5L).code("LOT-01").itemId(1L).siteId(2L).warehouseId(3L)
                .locationId(4L).available(new BigDecimal("5")).build();
        ItemLocation stock = ItemLocation.builder()
                .id(6L).companyId(1L).itemId(1L).siteId(2L).warehouseId(3L)
                .locationId(4L).lotId(5L).onHand(new BigDecimal("5")).build();
        InvTransaction transaction = InvTransaction.builder()
                .id(101L).companyId(1L).invHeaderId(10L).itemId(1L)
                .siteId(2L).warehouseId(3L).quantity(new BigDecimal("5")).build();
        InvHeader header = InvHeader.builder()
                .id(10L).companyId(1L).transaction(ApplicationConstants.TransactionType.GI.getValue())
                .requestSourceType(ApplicationConstants.InventoryRequestSource.DIRECT.getCode())
                .status(ApplicationConstants.STATUS_PENDING).build();

        when(configService.getWmsConfig(context)).thenReturn(TenantWmsConfig.builder()
                .pickingLocationMode(ApplicationConstants.PickingLocationMode.CONFIRM_ONLY.getCode())
                .build());
        when(warehouseRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(3L)))
                .thenReturn(Stream.of(warehouse));
        when(siteRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(2L)))
                .thenReturn(Stream.of(site));
        when(warehouseLocationRepo.findByCompanyIdAndCodeIn(anyLong(), anySet()))
                .thenAnswer(ignored -> Stream.of(location));
        when(invTransactionRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(101L)))
                .thenReturn(Stream.of(transaction));
        when(invHeaderRepo.findByCompanyIdAndIdIn(1L, Set.of(10L)))
                .thenReturn(Stream.of(header));
        when(pickingExecutionRepo.existsByCompanyIdAndIdempotencyKeyIn(
                anyLong(), anyCollection())).thenReturn(false);
        when(lotMasterRepo.findByCompanyIdAndCodeIn(1L, Set.of("LOT-01")))
                .thenReturn(Stream.of(lot));
        when(itemLocationRepo.streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
                anyLong(), anySet(), anySet(), anySet(), anySet()))
                .thenReturn(Stream.of(stock));
        when(pickingExecutionRepo.streamAllByCompanyIdAndLotIdInAndStateIn(
                anyLong(), anyCollection(), anySet())).thenReturn(Stream.empty());
        when(pickingExecutionRepo.streamAllByCompanyIdAndInvTransactionIdInAndStateIn(
                anyLong(), anyCollection(), anySet())).thenReturn(Stream.empty());
        when(fulfillmentRepo.streamAllByCompanyIdAndInvTransactionIdIn(
                anyLong(), anyCollection())).thenReturn(Stream.empty());

        assertDoesNotThrow(() -> handler.validate(
                context,
                task,
                List.of(line),
                List.of(execution)
        ));
    }

    @Test
    void updatesFulfillmentPickedQuantityForRequestBasedGi() {
        WmsRequestFulfillment fulfillment = WmsRequestFulfillment.builder()
                .id(70L)
                .companyId(1L)
                .invTransactionId(101L)
                .claimedQuantity(new BigDecimal("5"))
                .pickedQuantity(BigDecimal.ZERO)
                .issuedQuantity(BigDecimal.ZERO)
                .state(ApplicationConstants.WmsFulfillmentState.CLAIMED.name())
                .build();
        WmsTaskLine delta = WmsTaskLine.builder()
                .id(30L)
                .companyId(1L)
                .refId(101L)
                .executedQuantity(new BigDecimal("2"))
                .build();

        when(fulfillmentRepo.streamAllByCompanyIdAndInvTransactionIdIn(
                1L, Set.of(101L)))
                .thenReturn(Stream.of(fulfillment));

        handler.postProcess(
                context,
                WmsTask.builder().id(20L).companyId(1L).build(),
                List.of(delta)
        );

        assertEquals(new BigDecimal("2"), fulfillment.getPickedQuantity());
        assertEquals(
                ApplicationConstants.WmsFulfillmentState.PICKING.name(),
                fulfillment.getState()
        );
        verify(fulfillmentRepo).saveAll(List.of(fulfillment));
        verify(lotTransactionService).synchronize(context, Set.of(101L));
    }
}
