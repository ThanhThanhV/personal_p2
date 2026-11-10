package com.xdp.inv.wms.operation.service.outbound;

import java.util.function.Function;
import java.util.stream.Collectors;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.wms.operation.model.*;
import com.xdp.inv.wms.operation.repository.*;
import com.xdp.inv.wms.request.dto.*;
import com.xdp.inv.wms.request.mapper.WmsPickingReferenceMapper;
import com.xdp.inv.wms.request.model.*;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Mock;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WmsPickingStockServiceTest {
    @Mock
    ItemLocationRepo itemLocationRepo;
    @Mock
    LotMasterRepo lotMasterRepo;
    @Mock
    private MdInventoryCatalog mdCatalog;
    @Mock
    WmsTaskLineRepo taskLineRepo;
    @Mock
    WmsPickingExecutionRepo executionRepo;
    WmsPickingStockService service;
    RequestContext context;
    List<LotMaster> lots;
    List<ItemLocation> physical;
    List<WmsTaskLine> plans;
    List<WmsPickingExecution> executions;

    @BeforeEach
    void setUp() {
        context = RequestContext.of(137L, "tester");
        service = new WmsPickingStockService(itemLocationRepo, lotMasterRepo, mdCatalog, taskLineRepo, executionRepo);
        lots = new ArrayList<>(List.of(lot(40L, 60L, "20")));
        physical = new ArrayList<>();
        plans = new ArrayList<>();
        executions = new ArrayList<>();
        lenient().when(lotMasterRepo.streamPickingLots(137L, Set.of(10L), Set.of(20L), Set.of(30L))).thenAnswer(i -> lots.stream());
        lenient().when(itemLocationRepo.streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
                137L, Set.of(10L), Set.of(20L), Set.of(30L)))
                .thenAnswer(i -> physical.stream());
        lenient().when(taskLineRepo.streamActivePhysicalPlans(
                eq(137L), any(), any(), any(), eq(Set.of(10L)), eq(Set.of(20L)), eq(Set.of(30L))))
                .thenAnswer(i -> plans.stream());
        lenient().when(executionRepo.streamAllByCompanyIdAndItemIdInAndStateIn(eq(137L), eq(Set.of(30L)), any()))
                .thenAnswer(i -> executions.stream());
        lenient().when(mdCatalog.locationsByIds(eq(context), any())).thenAnswer(i -> {
            Set<Long> ids = i.getArgument(1);
            return ids.stream().map(id -> WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE).id(id).companyId(137L).warehouseId(20L)
                    .code("LOC-" + id).isLeaf(true).build()).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (existing, duplicate) -> existing));
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void officialLocatedLotIsReturnedWithoutUserSelectingLotRegardlessOfItemFlag(boolean lotManaged) {
        when(mdCatalog.itemsByIds(context, Set.of(30L))).thenReturn(Stream.of(
                ItemDTO.builder().id(30L).lotManaged(lotManaged).pricingMethod("FIFO").build()).collect(Collectors.toMap(ItemDTO::getId, Function.identity(), (existing, duplicate) -> existing)));
        WmsRequestLineRefDTO line = reference(60L);
        new WmsPickingAvailabilityService(service).applyLocationOptions(context, List.of(line));
        List<WmsPickingReferenceLineDTO> rows = new WmsPickingReferenceMapper().expand(
                WmsRequestHeader.builder().id(100L).code("REQ-GI-100").build(), List.of(line));
        assertEquals(1, rows.size());
        var row = rows.getFirst();
        assertEquals(40L, row.getLotId());
        assertEquals("LOT-40", row.getLotCode());
        assertEquals(PickingStockSource.OFFICIAL_STOCK, row.getStockSource());
        assertEquals(60L, row.getFromLocationId());
        assertEquals(new BigDecimal("20"), row.getPhysicalAvailable());
        assertEquals(0, BigDecimal.ONE.compareTo(row.getSuggestedQuantity()));
        verify(itemLocationRepo).streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(137L, Set.of(10L), Set.of(20L), Set.of(30L));
        verify(lotMasterRepo).streamPickingLots(137L, Set.of(10L), Set.of(20L), Set.of(30L));
    }

    @Test
    void doesNotProduceSelectableRowFromRequestWithoutStock() {
        WmsRequestLineRefDTO line = reference(null);
        line.setLocationOptions(List.of());
        assertTrue(new WmsPickingReferenceMapper().expand(WmsRequestHeader.builder().id(100L).build(), List.of(line)).isEmpty());
    }

    @Test
    void warehouseStockWithoutSourceLocationCannotBeSelectedForPicking() {
        lots.getFirst().setLocationId(null);
        assertTrue(load().candidates().isEmpty());
        assertDoesNotThrow(() -> service.validateRequestLots(context, List.of(request(null, "1"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ITEM_LOCATION", "OFFICIAL_STOCK"})
    void inactiveSourceIsNotSelectableOrUsableForPlanning(String source) {
        physical.add(stock(40L, 60L, "5"));
        when(mdCatalog.locationsByIds(eq(context), any())).thenAnswer(invocation -> Stream.of(
                WarehouseLocationDTO.builder().id(60L).code("DISABLED").warehouseId(20L).isLeaf(true)
                        .status(ApplicationConstants.STATUS_INACTIVE).build()).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (existing, duplicate) -> existing)));

        assertTrue(load().candidates().isEmpty());
        assertThrows(BusinessException.class,
                () -> service.validatePlan(context, List.of(planLine(111L, source, 60L, "1"))));
    }

    @Test
    void rejectsMissingOrDanglingPhysicalLotInsteadOfReturningNullLot() {
        lots.clear();
        physical.add(stock(null, 50L, "10"));
        physical.add(stock(999L, 50L, "10"));
        assertTrue(load().candidates().isEmpty());
    }

    @Test
    void fallbackOnlyUsesOfficialQuantityNotAlreadyRepresentedAtPhysicalLocations() {
        physical.add(stock(40L, 50L, "5"));
        var snapshot = load();
        var official = candidate(snapshot, PickingStockSource.OFFICIAL_STOCK);
        assertEquals(new BigDecimal("15"), snapshot.available(official));
        snapshot.take(candidate(snapshot, PickingStockSource.ITEM_LOCATION), new BigDecimal("5"));
        snapshot.take(official, new BigDecimal("15"));
        assertEquals(BigDecimal.ZERO, snapshot.available(official));
        assertThrows(BusinessException.class, () -> snapshot.take(official, BigDecimal.ONE));
    }

    @Test
    void subtractsOfficialPlansAndPartiallyIssuedExecutionWithoutSubtractingOwnPlanTwice() {
        plans.add(WmsTaskLine.builder().id(111L).lotId(40L).stockSource(PickingStockSource.OFFICIAL_STOCK)
                .fromLocationId(60L)
                .quantity(new BigDecimal("6")).executedQuantity(BigDecimal.ZERO).build());
        executions.add(WmsPickingExecution.builder().lotId(40L).stockSource(PickingStockSource.OFFICIAL_STOCK)
                .sourceLocationId(60L)
                .quantity(new BigDecimal("5")).issuedQuantity(new BigDecimal("2")).locationMode("CONFIRM_ONLY").build());
        var available = load();
        assertEquals(new BigDecimal("11"), available.available(candidate(available, PickingStockSource.OFFICIAL_STOCK)));
        var executingOwn = service.load(context, Set.of(10L), Set.of(20L), Set.of(30L), Set.of(111L));
        assertEquals(new BigDecimal("17"), executingOwn.available(candidate(executingOwn, PickingStockSource.OFFICIAL_STOCK)));
    }

    @Test
    void stagingDoesNotRestoreOfficialFallbackOrBecomePickableAgain() {
        physical.add(stock(40L, 50L, "5"));
        executions.add(WmsPickingExecution.builder()
                .lotId(40L)
                .stockSource(PickingStockSource.OFFICIAL_STOCK)
                .targetLocationId(50L)
                .quantity(new BigDecimal("5"))
                .issuedQuantity(BigDecimal.ZERO)
                .locationMode("MOVE_TO_STAGING")
                .build());
        var snapshot = load();
        assertEquals(new BigDecimal("15"), snapshot.available(candidate(snapshot, PickingStockSource.OFFICIAL_STOCK)));
        assertEquals(BigDecimal.ZERO, snapshot.available(candidate(snapshot, PickingStockSource.ITEM_LOCATION)));
    }

    @Test
    void officialLocationMustMatchExactRequestBucket() {
        lots.getFirst().setLocationId(60L);
        var snapshot = load();
        var candidate = snapshot.candidates().getFirst();
        assertFalse(candidate.matches(10L, 20L, 30L, null, null));
        assertFalse(candidate.matches(10L, 20L, 30L, 61L, null));
        assertTrue(candidate.matches(10L, 20L, 30L, 60L, null));
        assertFalse(candidate.matches(10L, 21L, 30L, 60L, null));
        assertThrows(BusinessException.class, () -> service.validateRequestLots(context, List.of(request(null, "1"))));
    }

    @Test
    void rejectsNoLotInsufficientExpiredAndInactiveBeforeReservation() {
        lots.clear();
        assertThrows(BusinessException.class, () -> service.validateRequestLots(context, List.of(request(null, "1"))));
        lots.add(lot(40L, null, "0.5"));
        assertThrows(BusinessException.class, () -> service.validateRequestLots(context, List.of(request(null, "1"))));
        lots.getFirst().setAvailable(new BigDecimal("20"));
        lots.getFirst().setExpiredDate(Instant.EPOCH);
        assertThrows(BusinessException.class, () -> service.validateRequestLots(context, List.of(request(null, "1"))));
        lots.getFirst().setExpiredDate(null);
        lots.getFirst().setStatus(ApplicationConstants.STATUS_INACTIVE);
        assertThrows(BusinessException.class, () -> service.validateRequestLots(context, List.of(request(null, "1"))));
        assertTrue(load().candidates().isEmpty());
    }

    @Test
    void requestValidationIncludesOwnReservationAndAggregatesSameBucketLines() {
        lots.getFirst().setLocationId(null);
        assertDoesNotThrow(() -> service.validateRequestLots(context, List.of(request(null, "20"))));
        assertThrows(BusinessException.class, () -> service.validateRequestLots(
                context, List.of(request(null, "11"), request(null, "10"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"FIFO", "LIFO", "FEFO", "STANDARD_COST"})
    void selectsLotsByOutboundMethod(String method) {
        lots.getFirst().setReceiverDate(Instant.parse("2026-01-01T00:00:00Z"));
        LotMaster newer = lot(41L, 60L, "20");
        newer.setReceiverDate(Instant.parse("2026-02-01T00:00:00Z"));
        newer.setExpiredDate(Instant.parse("2099-01-01T00:00:00Z"));
        lots.add(newer);
        when(mdCatalog.itemsByIds(context, Set.of(30L)))
                .thenReturn(Stream.of(ItemDTO.builder().id(30L).pricingMethod(method).build()).collect(Collectors.toMap(ItemDTO::getId, Function.identity(), (existing, duplicate) -> existing)));
        assertEquals(method.equals("LIFO") || method.equals("FEFO") ? 41L : 40L, load().candidates().getFirst().lot().getId());
    }

    @Test
    void suggestionsPreserveNamedLotWhenAutomaticLineComesFirst() {
        prepareMixedLots();
        WmsRequestLineRefDTO automatic = reference(60L);
        WmsRequestLineRefDTO named = reference(60L);
        named.setId(102L);
        named.setLotId(40L);

        new WmsPickingAvailabilityService(service).applyLocationOptions(context, List.of(automatic, named));

        assertEquals(0, BigDecimal.ONE.compareTo(named.getLocationOptions().getFirst().getSuggestedQuantity()));
        assertEquals(41L, automatic.getLocationOptions().stream()
                .filter(option -> option.getSuggestedQuantity().signum() > 0)
                .findFirst().orElseThrow().getLotId());
    }

    @Test
    void automaticPlanPreservesNamedLotWhenAutomaticAllocationComesFirst() {
        prepareMixedLots();
        WmsRequestLine automatic = request(60L, "1");
        automatic.setId(101L);
        WmsRequestLine named = request(60L, "1");
        named.setId(102L);
        named.setLotId(40L);
        List<ItemWarehouseAllocation> allocations = List.of(
                allocation(501L, 101L), allocation(502L, 102L));
        WmsPickingTaskService pickingService = new WmsPickingTaskService(
                null, null, null, null, null, null, null, null, null, null, null, null, service);

        List<WmsTaskLine> plan = ReflectionTestUtils.invokeMethod(
                pickingService, "buildRequestPickingPlan", context, 100L,
                List.of(automatic, named), allocations, Map.of());

        assertNotNull(plan);
        assertEquals(2, plan.size());
        assertEquals(40L, plan.stream().filter(line -> line.getRefId().equals(102L))
                .findFirst().orElseThrow().getLotId());
        assertEquals(41L, plan.stream().filter(line -> line.getRefId().equals(101L))
                .findFirst().orElseThrow().getLotId());
    }

    @Test
    void sourceCodesUseStringValuesAndRejectUnknownCodes() {
        assertEquals(PickingStockSource.ITEM_LOCATION, PickingStockSource.normalize(null));
        assertTrue(PickingStockSource.isOfficial(new String("OFFICIAL_STOCK")));
        assertFalse(PickingStockSource.isOfficial(new String("ITEM_LOCATION")));
        assertThrows(BusinessException.class, () -> PickingStockSource.normalize("INVALID"));
        assertThrows(BusinessException.class, () -> PickingStockSource.isOfficial(""));
    }

    @Test
    void validatesOwnPlanWithoutDoubleCountingAndRejectsAdditionalLine() {
        WmsTaskLine line = planLine(111L, PickingStockSource.OFFICIAL_STOCK, 60L, "20");
        plans.add(line);

        assertDoesNotThrow(() -> service.validatePlan(context, List.of(line)));
        WmsTaskLine additional = planLine(null, PickingStockSource.OFFICIAL_STOCK, 60L, "1");
        assertThrows(BusinessException.class, () -> service.validatePlan(context, List.of(line, additional)));
    }

    @Test
    void planValidationIncludesCompetingPlansAndPickedNotIssued() {
        plans.add(planLine(110L, PickingStockSource.OFFICIAL_STOCK, 60L, "10"));
        executions.add(WmsPickingExecution.builder().lotId(40L)
                .stockSource(PickingStockSource.OFFICIAL_STOCK).locationMode("CONFIRM_ONLY")
                .sourceLocationId(60L)
                .quantity(new BigDecimal("6")).issuedQuantity(new BigDecimal("2")).build());

        assertDoesNotThrow(() -> service.validatePlan(context,
                List.of(planLine(111L, PickingStockSource.OFFICIAL_STOCK, 60L, "6"))));
        assertThrows(BusinessException.class, () -> service.validatePlan(context,
                List.of(planLine(111L, PickingStockSource.OFFICIAL_STOCK, 60L, "7"))));
    }

    @Test
    void planCannotUsePhysicalSourceWhenOnlyOfficialStockExists() {
        BusinessException error = assertThrows(BusinessException.class, () -> service.validatePlan(context,
                List.of(planLine(111L, null, 50L, "1"))));

        assertEquals(ApplicationConstants.ValidationCode.item_location_validate_not_enough_on_hand.getCode(),
                error.getCode());
        assertDoesNotThrow(() -> service.validatePlan(context,
                List.of(planLine(111L, PickingStockSource.OFFICIAL_STOCK, 60L, "1"))));
    }

    @Test
    void planAggregatesPhysicalAndOfficialQuantityOfSameLot() {
        physical.add(stock(40L, 50L, "5"));
        assertDoesNotThrow(() -> service.validatePlan(context, List.of(
                planLine(111L, PickingStockSource.ITEM_LOCATION, 50L, "5"),
                planLine(112L, PickingStockSource.OFFICIAL_STOCK, 60L, "15"))));
        assertThrows(BusinessException.class, () -> service.validatePlan(context, List.of(
                planLine(111L, PickingStockSource.ITEM_LOCATION, 50L, "5"),
                planLine(112L, PickingStockSource.OFFICIAL_STOCK, 60L, "16"))));
    }

    @Test
    void planValidatesRemainingQuantityAfterPartialExecution() {
        WmsTaskLine line = planLine(111L, PickingStockSource.OFFICIAL_STOCK, 60L, "20");
        line.setExecutedQuantity(new BigDecimal("5"));
        plans.add(line);
        executions.add(WmsPickingExecution.builder().lotId(40L)
                .stockSource(PickingStockSource.OFFICIAL_STOCK).locationMode("CONFIRM_ONLY")
                .sourceLocationId(60L)
                .quantity(new BigDecimal("5")).issuedQuantity(BigDecimal.ZERO).build());

        assertDoesNotThrow(() -> service.validatePlan(context, List.of(line)));
    }

    @Test
    void planCannotUseLotFromDifferentOfficialBucket() {
        lots.getFirst().setLocationId(61L);
        physical.add(stock(40L, 50L, "20"));
        WmsTaskLine line = planLine(111L, PickingStockSource.ITEM_LOCATION, 50L, "1");

        assertThrows(BusinessException.class, () -> service.validatePlan(context, List.of(line)));
        line.setInventoryLocationId(61L);
        assertDoesNotThrow(() -> service.validatePlan(context, List.of(line)));
    }

    @Test
    void cancelledAndCompletedLinesDoNotRequireNewStock() {
        WmsTaskLine cancelled = planLine(111L, PickingStockSource.OFFICIAL_STOCK, null, "30");
        cancelled.setState(ApplicationConstants.WmsTaskState.CANCELLED.getCode());
        WmsTaskLine completed = planLine(112L, PickingStockSource.OFFICIAL_STOCK, null, "30");
        completed.setExecutedQuantity(new BigDecimal("30"));
        lots.clear();

        assertDoesNotThrow(() -> service.validatePlan(context, List.of(cancelled, completed)));
    }

    @ParameterizedTest
    @CsvSource({"0,1,OFFICIAL_STOCK", "5,1,ITEM_LOCATION", "5,6,OFFICIAL_STOCK"})
    void resolvesNewSourceUsingAvailableQuantity(String physicalQuantity, String quantity, String expectedSource) {
        if (new BigDecimal(physicalQuantity).signum() > 0) {
            ItemLocation stock = stock(40L, 60L, physicalQuantity);
            stock.setLocationLotCode("PHYSICAL-LOT-40");
            physical.add(stock);
        }
        WmsTaskLine line = planLine(null, null, 60L, quantity);

        service.resolveAndValidateNewPlanSources(context, List.of(line));

        assertEquals(expectedSource, line.getStockSource());
        assertEquals(40L, line.getLotId());
        assertEquals(60L, line.getFromLocationId());
        assertEquals(60L, line.getInventoryLocationId());
        assertEquals(PickingStockSource.ITEM_LOCATION.equals(expectedSource) ? "PHYSICAL-LOT-40" : null,
                line.getLocationLotCode());
        verify(lotMasterRepo).streamPickingLots(137L, Set.of(10L), Set.of(20L), Set.of(30L));
    }

    @Test
    void resolvesPhysicalSourceWithoutChangingDifferentOfficialBucket() {
        physical.add(stock(40L, 50L, "5"));
        WmsTaskLine line = planLine(null, null, 50L, "5");

        service.resolveAndValidateNewPlanSources(context, List.of(line));

        assertEquals(PickingStockSource.ITEM_LOCATION, line.getStockSource());
        assertEquals(50L, line.getFromLocationId());
        assertEquals(60L, line.getInventoryLocationId());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void reservesExplicitSourceBeforeResolvingAutomaticLines(boolean automaticFirst) {
        physical.add(stock(40L, 60L, "5"));
        WmsTaskLine automatic = planLine(null, null, 60L, "4");
        WmsTaskLine explicit = planLine(null, PickingStockSource.ITEM_LOCATION, 60L, "5");

        service.resolveAndValidateNewPlanSources(context,
                automaticFirst ? List.of(automatic, explicit) : List.of(explicit, automatic));

        assertEquals(PickingStockSource.OFFICIAL_STOCK, automatic.getStockSource());
        assertEquals(PickingStockSource.ITEM_LOCATION, explicit.getStockSource());
    }

    @Test
    void automaticSourceAccountsForCompetingPlansAndPickedNotIssued() {
        plans.add(planLine(110L, PickingStockSource.OFFICIAL_STOCK, 60L, "10"));
        executions.add(WmsPickingExecution.builder().lotId(40L)
                .stockSource(PickingStockSource.OFFICIAL_STOCK).locationMode("CONFIRM_ONLY")
                .sourceLocationId(60L).quantity(new BigDecimal("6")).issuedQuantity(new BigDecimal("2"))
                .build());
        WmsTaskLine available = planLine(null, null, 60L, "6");

        assertDoesNotThrow(() -> service.resolveAndValidateNewPlanSources(context, List.of(available)));
        assertEquals(PickingStockSource.OFFICIAL_STOCK, available.getStockSource());
        assertThrows(BusinessException.class, () -> service.resolveAndValidateNewPlanSources(context,
                List.of(planLine(null, null, 60L, "7"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"item", "site", "warehouse", "bucket", "location", "lot", "expired", "inactive"})
    void automaticSourceDoesNotBypassScopeAndLotValidation(String defect) {
        WmsTaskLine line = planLine(null, null, 60L, "1");
        switch (defect) {
            case "item" -> line.setItemId(31L);
            case "site" -> line.setSiteId(11L);
            case "warehouse" -> line.setWarehouseId(21L);
            case "bucket" -> line.setInventoryLocationId(61L);
            case "location" -> line.setFromLocationId(61L);
            case "lot" -> line.setLotId(41L);
            case "expired" -> lots.getFirst().setExpiredDate(Instant.EPOCH);
            case "inactive" -> lots.getFirst().setStatus(ApplicationConstants.STATUS_INACTIVE);
            default -> fail("Unknown defect: " + defect);
        }

        assertThrows(BusinessException.class,
                () -> service.resolveAndValidateNewPlanSources(context, List.of(line)));
        assertNull(line.getStockSource());
    }

    @ParameterizedTest
    @ValueSource(strings = {"persisted", "explicit", "direct-gi", "read-only-validation"})
    void automaticResolutionPreservesExistingAndExplicitSourceSemantics(String scenario) {
        WmsTaskLine line = planLine("persisted".equals(scenario) ? 111L : null,
                "explicit".equals(scenario) ? PickingStockSource.ITEM_LOCATION : null, 60L, "1");
        if ("direct-gi".equals(scenario)) {
            line.setRefType("GI");
        }

        BusinessException error = assertThrows(BusinessException.class, () -> {
            if ("read-only-validation".equals(scenario)) {
                service.validatePlan(context, List.of(line));
            } else {
                service.resolveAndValidateNewPlanSources(context, List.of(line));
            }
        });

        assertEquals(ApplicationConstants.ValidationCode.item_location_validate_not_enough_on_hand.getCode(),
                error.getCode());
        assertEquals("explicit".equals(scenario) ? PickingStockSource.ITEM_LOCATION : null, line.getStockSource());
    }

    @Test
    void automaticSourceRequiresOneSourceToCoverTheWholeLine() {
        physical.add(stock(40L, 60L, "10"));
        WmsTaskLine line = planLine(null, null, 60L, "15");

        assertThrows(BusinessException.class,
                () -> service.resolveAndValidateNewPlanSources(context, List.of(line)));
        assertNull(line.getStockSource());
        assertEquals(new BigDecimal("15"), line.getQuantity());
    }

    @Test
    void automaticSourceAggregatesAllNewLinesAgainstOneSnapshot() {
        WmsTaskLine first = planLine(null, null, 60L, "11");
        WmsTaskLine second = planLine(null, null, 60L, "10");

        assertThrows(BusinessException.class,
                () -> service.resolveAndValidateNewPlanSources(context, List.of(first, second)));
        verify(lotMasterRepo).streamPickingLots(137L, Set.of(10L), Set.of(20L), Set.of(30L));
    }

    private WmsTaskLine planLine(Long id, String source, Long fromLocationId, String quantity) {
        return WmsTaskLine.builder().id(id).companyId(137L).itemId(30L).siteId(10L).warehouseId(20L)
                .lotId(40L).stockSource(source).fromLocationId(fromLocationId).inventoryLocationId(60L).refType("REQ-GI")
                .quantity(new BigDecimal(quantity)).executedQuantity(BigDecimal.ZERO).state("NEW").build();
    }

    private void prepareMixedLots() {
        lots.getFirst().setAvailable(BigDecimal.ONE);
        lots.getFirst().setReceiverDate(Instant.parse("2026-01-01T00:00:00Z"));
        LotMaster second = lot(41L, 60L, "1");
        second.setReceiverDate(Instant.parse("2026-02-01T00:00:00Z"));
        lots.add(second);
        when(mdCatalog.itemsByIds(context, Set.of(30L)))
                .thenAnswer(ignored -> Stream.of(ItemDTO.builder().id(30L).pricingMethod("FIFO").build()).collect(Collectors.toMap(ItemDTO::getId, Function.identity(), (existing, duplicate) -> existing)));
    }

    private ItemWarehouseAllocation allocation(Long id, Long requestLineId) {
        return ItemWarehouseAllocation.builder()
                .id(id).transactionId(requestLineId).itemId(30L).siteId(10L).warehouseId(20L)
                .locationId(60L)
                .remainingQuantity(BigDecimal.ONE).itemWarehouseId(600L).build();
    }

    private WmsPickingStockService.Snapshot load() {
        return service.load(context, Set.of(10L), Set.of(20L), Set.of(30L), Set.of());
    }

    private WmsPickingStockService.Candidate candidate(WmsPickingStockService.Snapshot snapshot, String source) {
        return snapshot.candidates().stream()
                .filter(c -> Objects.equals(c.key().source(), source))
                .findFirst()
                .orElseThrow();
    }

    private LotMaster lot(Long id, Long location, String available) {
        return LotMaster.builder()
                .id(id)
                .companyId(137L)
                .itemId(30L)
                .siteId(10L)
                .warehouseId(20L)
                .locationId(location)
                .code("LOT-" + id)
                .available(new BigDecimal(available))
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
    }

    private ItemLocation stock(Long lot, Long location, String quantity) {
        return ItemLocation.builder()
                .companyId(137L)
                .siteId(10L)
                .warehouseId(20L)
                .itemId(30L)
                .lotId(lot)
                .locationId(location)
                .onHand(new BigDecimal(quantity))
                .available(new BigDecimal(quantity))
                .build();
    }

    private WmsRequestLine request(Long location, String quantity) {
        return WmsRequestLine.builder()
                .siteId(10L)
                .warehouseId(20L)
                .itemId(30L)
                .locationId(location)
                .reqQuantity(new BigDecimal(quantity))
                .build();
    }

    private WmsRequestLineRefDTO reference(Long location) {
        return WmsRequestLineRefDTO.builder()
                .id(101L)
                .siteId(10L)
                .warehouseId(20L)
                .itemId(30L)
                .locationId(location)
                .remainingToPlan(1D)
                .build();
    }
}
