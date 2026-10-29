package com.xdp.inv.wms.operation.handler.process_save;

import com.xdp.inv.handler.sync_calculation.common.ItemLocationCalculationProcessor;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.service.LotLocationBindingService;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.operation.service.inbound.WmsPutAwayTaskService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PutAwayTaskProcessSaveHandlerTest {

    @Mock
    private InvHeaderRepo invHeaderRepo;

    @Mock
    private InvTransactionRepo invTransactionRepo;

    @Mock
    private WmsTaskLineRepo taskLineRepo;

    @Mock
    private WmsTaskRepo taskRepo;

    @Mock
    private ItemLocationCalculationProcessor itemLocationCalculationProcessor;

    @Mock
    private LotLocationBindingService lotLocationBindingService;

    @Mock
    private WarehouseLocationRepo warehouseLocationRepo;

    @Mock
    private WarehouseRepo warehouseRepo;

    @Mock
    private SiteRepo siteRepo;

    @Mock
    private WmsPutAwayTaskService putAwayTaskService;

    private PutAwayTaskProcessSaveHandler handler;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        handler = new PutAwayTaskProcessSaveHandler(putAwayTaskService);
        ReflectionTestUtils.setField(handler, "invHeaderRepo", invHeaderRepo);
        ReflectionTestUtils.setField(handler, "invTransactionRepo", invTransactionRepo);
        ReflectionTestUtils.setField(handler, "taskLineRepo", taskLineRepo);
        ReflectionTestUtils.setField(handler, "taskRepo", taskRepo);
        ReflectionTestUtils.setField(
                handler,
                "itemLocationCalculationProcessor",
                itemLocationCalculationProcessor
        );
        ReflectionTestUtils.setField(handler, "lotLocationBindingService", lotLocationBindingService);
        ReflectionTestUtils.setField(handler, "warehouseLocationRepo", warehouseLocationRepo);
        ReflectionTestUtils.setField(handler, "warehouseRepo", warehouseRepo);
        ReflectionTestUtils.setField(handler, "siteRepo", siteRepo);
        context = RequestContext.of(1L, "tester");
    }

    @Test
    void acceptsPlannedTargetWhenAutoExecutionDoesNotRepeatLocationCode() {
        WmsTask task = putAwayTask();
        WmsTaskLine line = taskLine(11L, 101L, 1L);
        line.setToLocationId(50L);
        WmsTaskExecutionDTO execution = execution(line, line.getQuantity());
        stubTaskLocationContext();

        assertDoesNotThrow(() -> handler.validate(
                context,
                task,
                List.of(line),
                List.of(execution)
        ));
    }

    @Test
    void acceptsToLocationCodeAsPutAwayTargetForMobileExecution() {
        WmsTask task = putAwayTask();
        WmsTaskLine line = taskLine(11L, 101L, 1L);
        WmsTaskExecutionDTO execution = WmsTaskExecutionDTO.builder()
                .taskLineId(line.getId())
                .toLocationCode("TARGET")
                .actualQuantity(line.getQuantity())
                .build();
        WarehouseLocation target = WarehouseLocation.builder()
                .id(50L)
                .companyId(1L)
                .warehouseId(30L)
                .code("TARGET")
                .isLeaf(true)
                .build();
        when(warehouseLocationRepo.findByCompanyIdAndCodeIn(1L, Set.of("TARGET")))
                .thenReturn(Stream.of(target));
        stubTaskLocationContext();

        assertDoesNotThrow(() -> handler.validate(
                context,
                task,
                List.of(line),
                List.of(execution)
        ));
    }

    @Test
    void allowsSplittingOneGrLineAcrossRepeatedAndDifferentLocationsWithinSourceQuantity() {
        WmsTask task = putAwayTask();
        WmsTaskLine first = taskLine(11L, 101L, 1L);
        WmsTaskLine second = taskLine(12L, 101L, 1L);
        WmsTaskLine third = taskLine(13L, 101L, 1L);
        first.setQuantity(new BigDecimal("20"));
        second.setQuantity(new BigDecimal("30"));
        third.setQuantity(new BigDecimal("40"));
        first.setToLocationId(50L);
        second.setToLocationId(50L);
        third.setToLocationId(60L);
        List<WmsTaskLine> lines = List.of(first, second, third);

        stubGrSource(new BigDecimal("100"), lines);

        assertDoesNotThrow(() -> handler.preProcess(
                context,
                task,
                lines,
                lines.stream().map(line -> execution(line, line.getQuantity())).toList()
        ));
    }

    @Test
    void rejectsSplitPutAwayWhenTotalExceedsSourceQuantity() {
        WmsTask task = putAwayTask();
        WmsTaskLine first = taskLine(11L, 101L, 1L);
        WmsTaskLine second = taskLine(12L, 101L, 1L);
        WmsTaskLine third = taskLine(13L, 101L, 1L);
        first.setQuantity(new BigDecimal("20"));
        second.setQuantity(new BigDecimal("30"));
        third.setQuantity(new BigDecimal("60"));
        List<WmsTaskLine> lines = List.of(first, second, third);

        stubGrSource(new BigDecimal("100"), lines);

        assertThrows(BusinessException.class, () -> handler.preProcess(
                context,
                task,
                lines,
                lines.stream().map(line -> execution(line, line.getQuantity())).toList()
        ));
    }

    @Test
    void allowsPutAwayAtTheCurrentLocation() {
        WmsTask task = WmsTask.builder()
                .id(10L)
                .companyId(1L)
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .build();
        WmsTaskLine line = taskLine(11L, 101L, 1L);
        line.setToLocationId(line.getFromLocationId());
        WmsTaskExecutionDTO execution = WmsTaskExecutionDTO.builder()
                .taskLineId(line.getId())
                .actualQuantity(line.getQuantity())
                .build();

        assertDoesNotThrow(() -> handler.validateLineCustom(
                context,
                task,
                line,
                execution,
                java.util.Map.of()
        ));
    }

    @Test
    void allowsInboundPutAwayWithoutSourceLocation() {
        WmsTask task = putAwayTask();
        WmsTaskLine line = taskLine(11L, 101L, 1L);
        line.setFromLocationId(null);
        line.setToLocationId(50L);
        WmsTaskExecutionDTO execution = WmsTaskExecutionDTO.builder()
                .taskLineId(line.getId())
                .actualQuantity(line.getQuantity())
                .build();

        assertDoesNotThrow(() -> handler.validateLineCustom(
                context,
                task,
                line,
                execution,
                java.util.Map.of()
        ));
    }

    @Test
    void preProcessValidatesOnlyLinesParticipatingInPartialExecution() {
        WmsTask task = WmsTask.builder()
                .id(10L)
                .companyId(1L)
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .build();
        WmsTaskLine executedLine = taskLine(11L, 101L, 1L);
        executedLine.setRefType(null);
        WmsTaskLine untouchedLine = taskLine(12L, 102L, 2L);
        WmsTaskExecutionDTO execution = WmsTaskExecutionDTO.builder()
                .taskLineId(11L)
                .actualQuantity(new BigDecimal("2"))
                .build();

        InvTransaction source = InvTransaction.builder()
                .id(101L)
                .companyId(1L)
                .invHeaderId(1000L)
                .itemId(1L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .quantity(new BigDecimal("5"))
                .build();
        InvHeader sourceHeader = InvHeader.builder()
                .id(1000L)
                .companyId(1L)
                .code("GR-001")
                .transaction(ApplicationConstants.TransactionType.GR.getValue())
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();

        when(invTransactionRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(101L)))
                .thenReturn(Stream.of(source));
        when(invHeaderRepo.findByCompanyIdAndIdIn(1L, Set.of(1000L)))
                .thenReturn(Stream.of(sourceHeader));
        when(taskLineRepo.findByCompanyIdAndRefIdIn(1L, Set.of(101L)))
                .thenReturn(List.of(executedLine));

        assertDoesNotThrow(() -> handler.preProcess(
                context,
                task,
                List.of(executedLine, untouchedLine),
                List.of(execution)
        ));
        assertEquals(ApplicationConstants.WmsRefType.GR.getCode(), executedLine.getRefType());
    }

    @Test
    void postProcessMovesOnlyPhysicalLocationStock() {
        WmsTask task = WmsTask.builder()
                .id(10L)
                .companyId(1L)
                .code("TSK-PUT-GR-001")
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .build();
        WmsTaskLine completedLine = taskLine(11L, 101L, 1L);

        handler.postProcess(context, task, List.of(completedLine));

        verify(putAwayTaskService).validateRemainingStock(context, List.of(completedLine));
        verify(itemLocationCalculationProcessor)
                .processTaskLocationStock(context, task, List.of(completedLine));
        verify(lotLocationBindingService)
                .recordPutAwayBindings(context, List.of(completedLine));
    }

    @Test
    void cannotWritePhysicalStockWhenRemainingLotStockIsInsufficient() {
        WmsTask task = putAwayTask();
        List<WmsTaskLine> deltas = List.of(taskLine(11L, 101L, 1L));
        doThrow(new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity))
                .when(putAwayTaskService).validateRemainingStock(context, deltas);

        assertThrows(BusinessException.class, () -> handler.postProcess(context, task, deltas));

        verifyNoInteractions(itemLocationCalculationProcessor, lotLocationBindingService);
    }

    private WmsTaskLine taskLine(Long id, Long refId, Long itemId) {
        return WmsTaskLine.builder()
                .id(id)
                .companyId(1L)
                .taskId(10L)
                .itemId(itemId)
                .siteId(20L)
                .warehouseId(30L)
                .fromLocationId(40L)
                .quantity(new BigDecimal("5"))
                .executedQuantity(BigDecimal.ZERO)
                .unit("EA")
                .refId(refId)
                .refType(ApplicationConstants.WmsRefType.GR.getCode())
                .refHeaderCode("GR-001")
                .build();
    }

    private WmsTask putAwayTask() {
        return WmsTask.builder()
                .id(10L)
                .companyId(1L)
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .build();
    }

    private WmsTaskExecutionDTO execution(WmsTaskLine line, BigDecimal quantity) {
        return WmsTaskExecutionDTO.builder()
                .taskLineId(line.getId())
                .actualQuantity(quantity)
                .build();
    }

    private void stubTaskLocationContext() {
        Warehouse warehouse = Warehouse.builder()
                .id(30L)
                .companyId(1L)
                .siteId(20L)
                .build();
        Site site = Site.builder()
                .id(20L)
                .companyId(1L)
                .isLocation(true)
                .build();
        when(warehouseRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(30L)))
                .thenReturn(Stream.of(warehouse));
        when(siteRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(20L)))
                .thenReturn(Stream.of(site));
    }

    private void stubGrSource(BigDecimal sourceQuantity, List<WmsTaskLine> referencedLines) {
        InvTransaction source = InvTransaction.builder()
                .id(101L)
                .companyId(1L)
                .invHeaderId(1000L)
                .itemId(1L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .quantity(sourceQuantity)
                .build();
        InvHeader sourceHeader = InvHeader.builder()
                .id(1000L)
                .companyId(1L)
                .code("GR-001")
                .transaction(ApplicationConstants.TransactionType.GR.getValue())
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();

        when(invTransactionRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(101L)))
                .thenReturn(Stream.of(source));
        when(invHeaderRepo.findByCompanyIdAndIdIn(1L, Set.of(1000L)))
                .thenReturn(Stream.of(sourceHeader));
        when(taskLineRepo.findByCompanyIdAndRefIdIn(1L, Set.of(101L)))
                .thenReturn(referencedLines);
    }
}
