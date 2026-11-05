package com.xdp.inv.service;

import java.util.function.Function;
import java.util.stream.Collectors;
import com.xdp.md.sdk.dto.ItemDTO;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo.ReceiptCatalog;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.mockito.InOrder;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReceiptExpiryServiceTest {
    final InvTransactionRepo transactions = mock(InvTransactionRepo.class);
    final MdInventoryCatalog items = mock(MdInventoryCatalog.class);
    final RedisLockService locks = mock(RedisLockService.class);
    final InvTransactionCustomRepo writer = mock(InvTransactionCustomRepo.class);
    final LotAssignmentPolicyService lotPolicy = mock(LotAssignmentPolicyService.class);
    final ReceiptExpiryService service = new ReceiptExpiryService(transactions, items, locks, lotPolicy, writer);
    final Instant now = Instant.parse("2026-10-10T05:00:00Z");
    final RequestContext context = mock(RequestContext.class);

    void stub(InvTransactionDTO line, ItemDTO item) {
        when(lotPolicy.prepareReceiptCatalogs(ArgumentMatchers.eq(context),
                ArgumentMatchers.anyList(), ArgumentMatchers.any()))
                .thenReturn(LotAssignmentPolicyService.ReceiptCatalogs.empty());
        when(context.getCompanyId()).thenReturn(137L);
        when(context.getRequestTime()).thenReturn(now);
        when(transactions.findWithUnwrittenHeaders(137L, Set.of(100L), null)).thenAnswer(call -> Stream.of(line));
        when(items.validationItemsByIds(context, Set.of(10L))).thenAnswer(call -> (Stream.of(item)).collect(Collectors.toMap(ItemDTO::getId, Function.identity())));
    }

    ItemDTO item() {
        return ItemDTO.builder().id(10L).code("VT").expiryPolicyVersion(1L).expiryManaged(true)
                .expiryCalculationMethod(ExpiryCalculationMethod.TRANSACTION_DATE).expiryDays(30).build();
    }

    InvHeader header() {
        return InvHeader.builder().id(100L).transaction("GR").transDate(now.plusSeconds(86400)).build();
    }

    @Test
    void headerOnlySaveRecalculatesPersistedLinesAndSubmitFreezesSnapshot() {
        InvTransactionDTO line = InvTransactionDTO.builder().id(11L).itemId(10L).build();
        ReceiptExpiryPolicy.capture(line, null, item(), now);
        stub(line, item());
        service.validateDraft(context, header(), false, true);
        assertThat(line.getExpiredAt()).isEqualTo(ExpiryDates.boundary(LocalDate.of(2026, 11, 10)));
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("frozen")).isEqualTo(true);
        InOrder order = inOrder(locks, items, writer);
        order.verify(locks)
                .acquireItemLocksUntilTransactionCompletion(List.of(RedisLockService.LockKeyBuilder.itemId(137L, 10L)));
        order.verify(items).validationItemsByIds(context, Set.of(10L));
        order.verify(writer).updateExpirySnapshots(context, List.of(line));
    }

    @Test
    void inventorySaveAndSubmitUseTransDateEvenWhenDocumentDateDiffers() {
        InvHeader header = header();
        header.setDocumentDate(now.minusSeconds(19 * 86400));
        InvTransactionDTO line = InvTransactionDTO.builder().id(11L).itemId(10L).build();
        ReceiptExpiryPolicy.capture(line, null, item(), header.getTransDate());
        stub(line, item());

        service.validateDraft(context, header, false, false);
        header.setDocumentDate(now.minusSeconds(10 * 86400));
        service.validateDraft(context, header, false, false);
        assertThat(line.getExpiredAt()).isEqualTo(ExpiryDates.boundary(LocalDate.of(2026, 11, 10)));
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("schemaVersion")).isEqualTo(3);
        assertThat(ReceiptExpiryPolicy.snapshot(line).containsKey("documentDate")).isFalse();
        verifyNoInteractions(writer);

        header.setTransDate(header.getTransDate().plusSeconds(86400));
        service.validateDraft(context, header, false, true);
        assertThat(line.getExpiredAt()).isEqualTo(ExpiryDates.boundary(LocalDate.of(2026, 11, 11)));
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("frozen")).isEqualTo(true);
        verify(writer).updateExpirySnapshots(context, List.of(line));
    }

    @Test
    void stalePersistedRowBlocksEvenWithoutDetailPayloadAndRefreshIsExplicit() {
        InvTransactionDTO line = InvTransactionDTO.builder().id(11L).itemId(10L).build();
        ReceiptExpiryPolicy.capture(line, null, item(), now);
        ItemDTO latest = item();
        latest.setExpiryDays(60);
        latest.setExpiryPolicyVersion(2L);
        stub(line, latest);
        assertThatThrownBy(() -> service.validateDraft(context, header(), false, false))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(writer);
        service.validateDraft(context, header(), true, false);
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("expiryPolicyVersion")).isEqualTo(2L);
    }

    @Test
    void unchangedSnapshotDoesNotWriteOrIncrementVersionAgain() {
        InvTransactionDTO line = InvTransactionDTO.builder().id(11L).itemId(10L).build();
        ReceiptExpiryPolicy.capture(line, null, item(), header().getTransDate());
        stub(line, item());
        service.validateDraft(context, header(), false, false);
        verifyNoInteractions(writer);
    }

    @Test
    void unchangedSnapshotReadFromJsonDoesNotWriteAgain() throws Exception {
        InvTransactionDTO line = InvTransactionDTO.builder().id(11L).itemId(10L).build();
        ReceiptExpiryPolicy.capture(line, null, item(), header().getTransDate());
        line.getData().put("serialPolicy", Map.of("managed", true, "version", 1));
        ObjectMapper mapper = new ObjectMapper();
        line.setData(mapper.readValue(mapper.writeValueAsString(line.getData()), new TypeReference<>() {
        }));
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("expiryPolicyVersion")).isInstanceOf(Integer.class);
        stub(line, item());

        service.validateDraft(context, header(), false, false);

        verifyNoInteractions(writer);
        assertThat(line.getData().get("serialPolicy")).isEqualTo(Map.of("managed", true, "version", 1));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void incompleteLegacyItemBlocksSaveAndSubmitUntilMigration(boolean freeze) {
        InvTransactionDTO line = InvTransactionDTO.builder().id(11L).itemId(10L).build();
        ItemDTO legacy = ItemDTO.builder().id(10L).code("VT").shelfLife(7).build();
        stub(line, legacy);
        assertThatThrownBy(() -> service.validateDraft(context, header(), false, freeze))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(writer);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void withdrawnLegacyReceiptUsesCurrentPolicyWhenSavedOrSubmitted(boolean freeze) {
        InvTransactionDTO line = InvTransactionDTO.builder().id(11L).itemId(10L)
                .data(Map.of(ReceiptExpiryPolicy.KEY, Map.of(
                        "schemaVersion", 2, "kind", ReceiptExpiryPolicy.LEGACY_PRESERVED,
                        "itemId", 10L, "frozen", true, "timezone", "Asia/Ho_Chi_Minh",
                        "migrationId", ReceiptExpiryPolicy.CUTOVER_MIGRATION_ID))).build();
        stub(line, item());
        service.validateDraft(context, header(), false, freeze);
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("kind")).isEqualTo(ReceiptExpiryPolicy.ITEM_POLICY);
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("expiryPolicyVersion")).isEqualTo(1L);
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("frozen")).isEqualTo(freeze);
        assertThat(line.getExpiredAt()).isNotNull();
        verify(writer).updateExpirySnapshots(context, List.of(line));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void incompleteManagedConfigurationBlocksSaveAndSubmitBeforeWritingAnySnapshots(boolean freeze) {
        InvTransactionDTO validLine = InvTransactionDTO.builder().id(11L).itemId(10L).build();
        InvTransactionDTO invalidLine = InvTransactionDTO.builder().id(12L).itemId(20L).build();
        stub(validLine, item());
        ItemDTO invalidItem = ItemDTO.builder().id(20L).code("VT-OLD").expiryManaged(true).build();
        when(transactions.findWithUnwrittenHeaders(137L, Set.of(100L), null))
                .thenAnswer(call -> Stream.of(validLine, invalidLine));
        when(items.validationItemsByIds(context, Set.of(10L, 20L)))
                .thenAnswer(call -> (Stream.of(item(), invalidItem)).collect(Collectors.toMap(ItemDTO::getId, Function.identity())));

        assertThatThrownBy(() -> service.validateDraft(context, header(), false, freeze))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.lot_master_expiry_policy_invalid.getCode()));

        verifyNoInteractions(writer);
        verify(items).validationItemsByIds(context, Set.of(10L, 20L));
    }

    @Test
    void issueAndCancelNeverReapplyReceiptPolicy() {
        InvHeader header = header();
        header.setTransaction("GI");
        service.validateDraft(context, header, false, true);
        header.setTransaction("GR");
        header.setRefType("DOCUMENT-CANCEL");
        service.validateDraft(context, header, false, true);
        verifyNoInteractions(transactions, items, writer, locks);
    }

    static Stream<Arguments> warehouseDraftCases() {
        return Stream.of(false, true).flatMap(manualLot -> Stream.of(false, true).flatMap(freeze -> Stream.of(
                ExpiryCalculationMethod.MANUFACTURE_DATE, ExpiryCalculationMethod.TRANSACTION_DATE,
                ExpiryCalculationMethod.MANUAL).map(method -> Arguments.of(manualLot, freeze, method))));
    }

    static Stream<Arguments> incompleteWarehouseDraftCases() {
        return warehouseDraftCases()
                .filter(arguments -> !ExpiryCalculationMethod.TRANSACTION_DATE.equals(arguments.get()[2]));
    }

    @ParameterizedTest
    @MethodSource("incompleteWarehouseDraftCases")
    void warehouseSaveAndSubmitRejectMissingDatesInBothLotModes(
            boolean manualLot, boolean freeze, String method
    ) {
        InvTransactionDTO line = warehouseLine(manualLot);
        ItemDTO item = warehouseItem(manualLot, method);
        InvHeader header = manualSyncHeader();
        // Mô phỏng nháp được sync về thiếu ngày; quyền nhận thiếu không đi theo lần lưu/gửi duyệt tại kho.
        ReceiptExpiryPolicy.capture(line, null, item, header.getTransDate(), true);
        stub(line, item);
        ManualLotReceiptCustomRepo catalogRepo = mock(ManualLotReceiptCustomRepo.class);
        ReceiptExpiryService warehouseService = warehouseService(catalogRepo, manualLot);
        ValidationCode expected = ExpiryCalculationMethod.MANUFACTURE_DATE.equals(method)
                ? ValidationCode.lot_master_expiry_manufacture_required : ValidationCode.lot_master_expiry_required;

        assertThatThrownBy(() -> warehouseService.validateDraft(context, header, false, freeze))
                .isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo(expected.getCode()));

        verifyNoInteractions(writer);
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("frozen")).isEqualTo(false);
        assertThat(line.getLotId()).isNull();
    }

    @ParameterizedTest
    @MethodSource("warehouseDraftCases")
    void warehouseSaveAndSubmitAcceptCompleteDatesWithoutGeneratingLots(
            boolean manualLot, boolean freeze, String method
    ) {
        InvTransactionDTO line = warehouseLine(manualLot);
        line.setData(Map.of("custom", "keep"));
        ItemDTO item = warehouseItem(manualLot, method);
        InvHeader header = manualSyncHeader();
        ReceiptExpiryPolicy.capture(line, null, item, header.getTransDate(), true);
        line.setManufacturedAt(now.minusSeconds(86400));
        if (ExpiryCalculationMethod.MANUAL.equals(method)) {
            line.setExpiredAt(ExpiryDates.boundary(LocalDate.of(2026, 11, 10)));
        }
        stub(line, item);
        ManualLotReceiptCustomRepo catalogRepo = mock(ManualLotReceiptCustomRepo.class);
        ReceiptExpiryService warehouseService = warehouseService(catalogRepo, manualLot);

        warehouseService.validateDraft(context, header, false, freeze);

        LocalDate expected = ExpiryCalculationMethod.MANUFACTURE_DATE.equals(method)
                ? LocalDate.of(2026, 11, 8) : LocalDate.of(2026, 11, 10);
        assertThat(line.getExpiredAt()).isEqualTo(ExpiryDates.boundary(expected));
        assertThat(line.getData()).containsEntry("custom", "keep");
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("frozen")).isEqualTo(freeze);
        assertThat(line.getSelectedLotCatalogId()).isEqualTo(manualLot ? 50L : null);
        assertThat(line.getLotId()).isNull();
        assertThat(line.getLotCode()).isNull();
        // MANUAL đã lưu đúng expiredAt; lưu đầu phiếu không ghi lại khi ngày/snapshot không đổi.
        if (freeze || ExpiryCalculationMethod.MANUFACTURE_DATE.equals(method)) {
            verify(writer).updateExpirySnapshots(context, List.of(line));
        } else {
            verifyNoInteractions(writer);
        }
        if (manualLot) {
            verify(catalogRepo).findReceiptCatalogs(context, Set.of(50L));
            verifyNoMoreInteractions(catalogRepo);
        } else {
            verifyNoInteractions(catalogRepo);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void warehouseSaveAndSubmitRequireManualCatalogEvenWhenExpiryIsComplete(boolean freeze) {
        InvTransactionDTO line = warehouseLine(true);
        line.setSelectedLotCatalogId(null);
        ItemDTO item = warehouseItem(true, ExpiryCalculationMethod.TRANSACTION_DATE);
        InvHeader header = manualSyncHeader();
        ReceiptExpiryPolicy.capture(line, null, item, header.getTransDate(), true);
        stub(line, item);
        ManualLotReceiptCustomRepo catalogRepo = mock(ManualLotReceiptCustomRepo.class);
        ReceiptExpiryService warehouseService = warehouseService(catalogRepo, false);

        assertThatThrownBy(() -> warehouseService.validateDraft(context, header, false, freeze))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.lot_policy_manual_catalog_required.getCode()));

        verifyNoInteractions(catalogRepo, writer);
    }

    @ParameterizedTest
    @CsvSource({"ITEM,false", "SITE,false", "WAREHOUSE,false", "LOCATION,false",
            "ITEM,true", "SITE,true", "WAREHOUSE,true", "LOCATION,true"})
    void saveAndSubmitRejectSharedUnusedManualCatalogBeforeWritingSnapshots(String dimension, boolean freeze) {
        InvHeader header = header();
        InvTransactionDTO first = warehouseLine(true);
        InvTransactionDTO second = warehouseLine(true);
        second.setId(12L);
        ItemDTO firstItem = warehouseItem(true, ExpiryCalculationMethod.TRANSACTION_DATE);
        ItemDTO secondItem = firstItem;
        switch (dimension) {
            case "ITEM" -> {
                second.setItemId(20L);
                secondItem = warehouseItem(true, ExpiryCalculationMethod.TRANSACTION_DATE);
                secondItem.setId(20L);
                secondItem.setCode("VT-B");
            }
            case "SITE" -> second.setSiteId(31L);
            case "WAREHOUSE" -> second.setWarehouseId(41L);
            case "LOCATION" -> second.setLocationId(70L);
            default -> throw new IllegalArgumentException(dimension);
        }
        ReceiptExpiryPolicy.capture(first, null, firstItem, header.getTransDate());
        ReceiptExpiryPolicy.capture(second, null, secondItem, header.getTransDate());
        when(context.getCompanyId()).thenReturn(137L);
        when(context.getRequestTime()).thenReturn(now);
        when(transactions.findWithUnwrittenHeaders(137L, Set.of(100L), null))
                .thenAnswer(call -> Stream.of(first, second));
        Set<Long> itemIds = first.getItemId().equals(second.getItemId())
                ? Set.of(first.getItemId()) : Set.of(first.getItemId(), second.getItemId());
        ItemDTO policyForSecond = secondItem;
        when(items.validationItemsByIds(context, itemIds)).thenAnswer(call -> (itemIds.size() == 1
                ? Stream.of(firstItem) : Stream.of(firstItem, policyForSecond)).collect(Collectors.toMap(ItemDTO::getId, Function.identity())));
        ManualLotReceiptCustomRepo catalogRepo = mock(ManualLotReceiptCustomRepo.class);
        ReceiptExpiryService warehouseService = warehouseService(catalogRepo, true);

        assertThatThrownBy(() -> warehouseService.validateDraft(context, header, false, freeze))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.lot_policy_catalog_not_eligible.getCode()));

        verifyNoInteractions(writer);
        verify(catalogRepo).findReceiptCatalogs(context, Set.of(50L));
        verifyNoMoreInteractions(catalogRepo);
        assertThat(first.getLotId()).isNull();
        assertThat(second.getLotId()).isNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void saveAndSubmitAcceptRepeatedManualCatalogWithinTheSameScope(boolean freeze) {
        InvHeader header = header();
        InvTransactionDTO first = warehouseLine(true);
        InvTransactionDTO second = warehouseLine(true);
        second.setId(12L);
        ItemDTO policy = warehouseItem(true, ExpiryCalculationMethod.TRANSACTION_DATE);
        ReceiptExpiryPolicy.capture(first, null, policy, header.getTransDate());
        ReceiptExpiryPolicy.capture(second, null, policy, header.getTransDate());
        stub(first, policy);
        when(transactions.findWithUnwrittenHeaders(137L, Set.of(100L), null))
                .thenAnswer(call -> Stream.of(first, second));
        ManualLotReceiptCustomRepo catalogRepo = mock(ManualLotReceiptCustomRepo.class);
        ReceiptExpiryService warehouseService = warehouseService(catalogRepo, true);

        warehouseService.validateDraft(context, header, false, freeze);

        assertThat(ReceiptExpiryPolicy.snapshot(first).get("frozen")).isEqualTo(freeze);
        assertThat(ReceiptExpiryPolicy.snapshot(second).get("frozen")).isEqualTo(freeze);
        if (freeze) {
            verify(writer).updateExpirySnapshots(context, List.of(first, second));
        } else {
            verifyNoInteractions(writer);
        }
        verify(catalogRepo).findReceiptCatalogs(context, Set.of(50L));
        verifyNoMoreInteractions(catalogRepo);
    }

    @ParameterizedTest
    @CsvSource({"MANUFACTURE,false", "EXPIRY,false", "NULL_THEN_DATE,false",
            "MANUFACTURE,true", "EXPIRY,true", "NULL_THEN_DATE,true"})
    void saveAndSubmitRejectDifferentDatesOfOneUnusedCatalogBeforeWriting(String difference, boolean freeze) {
        InvHeader header = header();
        InvTransactionDTO first = warehouseLine(true);
        InvTransactionDTO second = warehouseLine(true);
        second.setId(12L);
        first.setManufacturedAt(now.minusSeconds(86400));
        second.setManufacturedAt(first.getManufacturedAt());
        first.setExpiredAt(now.plusSeconds(86400 * 30));
        second.setExpiredAt(first.getExpiredAt());
        if ("MANUFACTURE".equals(difference)) {
            second.setManufacturedAt(now.minusSeconds(86400 * 2));
        } else {
            second.setExpiredAt(now.plusSeconds(86400 * 31));
            if ("NULL_THEN_DATE".equals(difference)) {
                first.setExpiredAt(null);
            }
        }
        ItemDTO policy = warehouseItem(true, ExpiryCalculationMethod.MANUAL);
        policy.setExpiryManaged(false);
        policy.setExpiryCalculationMethod(null);
        ReceiptExpiryPolicy.capture(first, null, policy, header.getTransDate());
        ReceiptExpiryPolicy.capture(second, null, policy, header.getTransDate());
        stub(first, policy);
        when(transactions.findWithUnwrittenHeaders(137L, Set.of(100L), null))
                .thenAnswer(call -> Stream.of(first, second));
        ManualLotReceiptCustomRepo catalogRepo = mock(ManualLotReceiptCustomRepo.class);
        ReceiptExpiryService warehouseService = warehouseService(catalogRepo, true);

        assertThatThrownBy(() -> warehouseService.validateDraft(context, header, false, freeze))
                .isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getMessage()).endsWith(".detail.shared_dates"));
        verifyNoInteractions(writer);
        verify(catalogRepo).findReceiptCatalogs(context, Set.of(50L));
        verifyNoMoreInteractions(catalogRepo);
    }

    private ReceiptExpiryService warehouseService(ManualLotReceiptCustomRepo catalogRepo, boolean selectedCatalog) {
        if (selectedCatalog) {
            LotCatalog catalog = LotCatalog.builder().id(50L).companyId(137L).code("LOT-A").status(1)
                    .validFrom(now.minusSeconds(86400)).validTo(now.plusSeconds(86400 * 60)).build();
            when(catalogRepo.findReceiptCatalogs(context, Set.of(50L)))
                    .thenReturn(List.of(new ReceiptCatalog(catalog, null, null)));
        }
        return new ReceiptExpiryService(transactions, items, locks,
                new LotAssignmentPolicyService(catalogRepo), writer);
    }

    private InvHeader manualSyncHeader() {
        InvHeader header = header();
        header.setStatus(5);
        header.setTransType("GR-PO");
        header.setApplication("scm-po-service");
        header.setData(Map.of(ApplicationConstants.GR_PO_SYNC_AUTO, false,
                ApplicationConstants.GR_PO_SOURCE_CODE, "GR-PO-EXPIRY"));
        return header;
    }

    private ItemDTO warehouseItem(boolean manualLot, String method) {
        return ItemDTO.builder().id(10L).code("VT").status(1).useManualLot(manualLot)
                .expiryManaged(true).expiryPolicyVersion(1L).expiryCalculationMethod(method)
                .expiryDays(ExpiryCalculationMethod.isFormula(method) ? 30 : null).build();
    }

    private InvTransactionDTO warehouseLine(boolean manualLot) {
        return InvTransactionDTO.builder().id(11L).itemId(10L).siteId(30L).warehouseId(40L)
                .useManualLot(manualLot).selectedLotCatalogId(manualLot ? 50L : null).build();
    }
}
