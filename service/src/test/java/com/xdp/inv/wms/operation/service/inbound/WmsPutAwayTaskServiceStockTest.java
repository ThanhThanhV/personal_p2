package com.xdp.inv.wms.operation.service.inbound;

import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.wms.operation.model.PickingStockSource;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsPutAwayTaskServiceStockTest {

    @Mock
    private InvTransactionRepo transactionRepo;
    @Mock
    private LotMasterRepo lotRepo;
    @Mock
    private WarehouseLocationRepo locationRepo;
    @Mock
    private WmsTaskLineRepo taskLineRepo;
    @Mock
    private ItemLocationRepo itemLocationRepo;
    @Mock
    private WmsPickingExecutionRepo executionRepo;

    private WmsPutAwayTaskService service;
    private final RequestContext context = RequestContext.of(137L, "tester");

    @BeforeEach
    void setUp() {
        service = new WmsPutAwayTaskService(
                transactionRepo, lotRepo, locationRepo, taskLineRepo, itemLocationRepo, executionRepo
        );
    }

    @ParameterizedTest
    @CsvSource({
            "20, 0, CONFIRM_ONLY, 5, 0",
            "15, 0, CONFIRM_ONLY, 0, 0",
            "20, 5, MOVE_TO_STAGING, 5, 0",
            "20, 0, CONFIRM_ONLY, 0, 5"
    })
    void cannotPutAwayOriginalReceiptAfterStockWasPickedOrIssued(
            String lotQuantity, String physical, String mode, String picked, String planned
    ) {
        stubStock(lotQuantity, physical, mode, picked, planned);

        assertThrows(BusinessException.class,
                () -> service.validateRemainingStock(context, List.of(delta("20"))));
    }

    @ParameterizedTest
    @CsvSource({
            "20, 0, CONFIRM_ONLY, 5, 0",
            "15, 0, CONFIRM_ONLY, 0, 0",
            "20, 5, MOVE_TO_STAGING, 5, 0",
            "20, 0, CONFIRM_ONLY, 0, 5"
    })
    void canPutAwayOnlyRemainingStockWithoutCountingStagingTwice(
            String lotQuantity, String physical, String mode, String picked, String planned
    ) {
        stubStock(lotQuantity, physical, mode, picked, planned);

        assertDoesNotThrow(() -> service.validateRemainingStock(context, List.of(delta("15"))));
    }

    @Test
    void cannotOverbookSameLotAcrossMultiplePutAwayDeltas() {
        stubStock("20", "0", "CONFIRM_ONLY", "5", "0");

        assertThrows(BusinessException.class,
                () -> service.validateRemainingStock(context, List.of(delta("10"), delta("10"))));
    }

    @Test
    void canSplitRemainingLotAcrossMultiplePutAwayDeltas() {
        stubStock("20", "0", "CONFIRM_ONLY", "5", "0");

        assertDoesNotThrow(() -> service.validateRemainingStock(
                context, List.of(delta("10"), delta("5"))
        ));
    }

    @Test
    void alreadyIssuedQuantityIsNotSubtractedAgainFromCurrentLotStock() {
        WmsPickingExecution execution = stubStock("17", "0", "CONFIRM_ONLY", "5", "0");
        execution.setIssuedQuantity(new BigDecimal("2"));

        assertDoesNotThrow(() -> service.validateRemainingStock(context, List.of(delta("14"))));
    }

    @Test
    void physicalPickingRemainsRepresentedByLocationStock() {
        WmsPickingExecution execution = stubStock("20", "5", "CONFIRM_ONLY", "5", "0");
        execution.setStockSource(PickingStockSource.ITEM_LOCATION);

        assertDoesNotThrow(() -> service.validateRemainingStock(context, List.of(delta("15"))));
    }

    @Test
    void missingLotCannotCreatePhysicalStock() {
        WmsTaskLine line = delta("1");
        line.setLotId(null);

        assertThrows(BusinessException.class,
                () -> service.validateRemainingStock(context, List.of(line)));
    }

    private WmsPickingExecution stubStock(
            String lotQuantity, String physical, String mode, String picked, String planned
    ) {
        LotMaster lot = LotMaster.builder()
                .id(40L).itemId(30L).siteId(10L).warehouseId(20L)
                .available(new BigDecimal(lotQuantity))
                .build();
        ItemLocation stock = ItemLocation.builder()
                .lotId(40L).itemId(30L).siteId(10L).warehouseId(20L).locationId(50L)
                .onHand(new BigDecimal(physical))
                .build();
        WmsPickingExecution execution = WmsPickingExecution.builder()
                .lotId(40L).stockSource(PickingStockSource.OFFICIAL_STOCK)
                .locationMode(mode).quantity(new BigDecimal(picked)).issuedQuantity(BigDecimal.ZERO)
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
        WmsTaskLine plan = WmsTaskLine.builder()
                .lotId(40L).stockSource(PickingStockSource.OFFICIAL_STOCK)
                .quantity(new BigDecimal(planned)).executedQuantity(BigDecimal.ZERO)
                .build();

        when(lotRepo.streamAllByCompanyIdAndIdIn(137L, Set.of(40L)))
                .thenAnswer(invocation -> Stream.of(lot));
        when(itemLocationRepo.streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
                137L, Set.of(10L), Set.of(20L), Set.of(30L)))
                .thenAnswer(invocation -> Stream.of(stock));
        when(executionRepo.streamAllByCompanyIdAndLotIdInAndStateIn(
                eq(137L), eq(Set.of(40L)), anySet()))
                .thenAnswer(invocation -> Stream.of(execution));
        when(taskLineRepo.streamActivePhysicalPlans(
                eq(137L), eq(ApplicationConstants.WmsTaskType.PICKING.getCode()), anySet(),
                eq(ApplicationConstants.WmsTaskState.CANCELLED.getCode()),
                eq(Set.of(10L)), eq(Set.of(20L)), eq(Set.of(30L))))
                .thenAnswer(invocation -> Stream.of(plan));

        return execution;
    }

    private WmsTaskLine delta(String quantity) {
        return WmsTaskLine.builder()
                .lotId(40L).itemId(30L).siteId(10L).warehouseId(20L)
                .executedQuantity(new BigDecimal(quantity))
                .build();
    }
}
