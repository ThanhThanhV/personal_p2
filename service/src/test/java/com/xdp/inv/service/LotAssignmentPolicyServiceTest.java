package com.xdp.inv.service;

import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo.ReceiptCatalog;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Kiểm tra batch thật của policy: đổi scope/ngày không được phát sinh query trong vòng dòng. */
class LotAssignmentPolicyServiceTest {

    private final ManualLotReceiptCustomRepo repo = mock(ManualLotReceiptCustomRepo.class);
    private final LotAssignmentPolicyService service = new LotAssignmentPolicyService(repo);
    private final RequestContext context = RequestContext.of(1L, "tester");
    private final Instant time = Instant.parse("2026-10-10T00:00:00Z");

    @Test
    void headerOnlyValidationRechecksCatalogEligibilityAtNewTransactionTime() {
        LotCatalog catalog = catalog();
        catalog.setValidTo(time);
        stub(catalog, null);
        assertThatThrownBy(() -> service.prepareReceiptCatalogs(context, List.of(line()), time))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void draftCannotFillDatesForPreviouslyUsedInactiveCatalog() {
        LotBinding binding = binding();
        binding.setStatus(0);
        stub(catalog(), binding);
        InvTransactionDTO line = line();
        line.setExpiredAt(time.plusSeconds(86400));
        assertThatThrownBy(() -> service.prepareReceiptCatalogs(context, List.of(line), time))
                .isInstanceOf(BusinessException.class);
        verify(repo).findReceiptCatalogs(context, Set.of(50L));
        verifyNoMoreInteractions(repo);
    }

    @ParameterizedTest
    @ValueSource(strings = {"INACTIVE", "CLOSED", "NULL_STATE"})
    void unusableBindingIsRejectedEvenWhenReceiptDatesMatch(String reason) {
        LotBinding binding = binding();
        if ("INACTIVE".equals(reason)) {
            binding.setStatus(0);
        } else {
            binding.setState("NULL_STATE".equals(reason) ? null : "CLOSED");
        }
        LotCatalog catalog = catalog();
        catalog.setExpiredAt(time.plusSeconds(86400));
        stub(catalog, binding);
        InvTransactionDTO line = line();
        line.setExpiredAt(catalog.getExpiredAt());

        assertThatThrownBy(() -> service.prepareReceiptCatalogs(context, List.of(line), time))
                .isInstanceOf(BusinessException.class);
        LotAssignmentPolicyService.ReceiptCatalogs form = service.prepareDraftCatalogs(
                context, List.of(line), List.of(item(true)), false);
        clearInvocations(repo);
        assertThat(service.applyDraftPolicy(item(true), time, line, form))
                .extracting(BusinessException::getCode)
                .isEqualTo(ValidationCode.lot_policy_catalog_not_eligible.getCode());
        verifyNoInteractions(repo);

        line.setSelectedLotCatalogCode("LOT-A");
        when(repo.findReceiptCatalogsByCodes(context, Set.of("LOT-A")))
                .thenReturn(List.of(new ReceiptCatalog(catalog, binding, null)));
        LotAssignmentPolicyService.ReceiptCatalogs imported = service.prepareDraftCatalogs(
                context, List.of(line), List.of(item(true)), true);
        clearInvocations(repo);
        assertThat(service.applyImportDraftPolicy(item(true), time, line, imported))
                .extracting(BusinessException::getCode)
                .isEqualTo(ValidationCode.lot_policy_catalog_not_eligible.getCode());
        verifyNoInteractions(repo);
    }

    @Test
    void activeBindingWithMatchingScopeAndDatesRemainsEligible() {
        LotCatalog catalog = catalog();
        catalog.setExpiredAt(time.plusSeconds(86400));
        stub(catalog, binding());
        InvTransactionDTO line = line();
        line.setExpiredAt(catalog.getExpiredAt());
        LotAssignmentPolicyService.ReceiptCatalogs batch = service.prepareReceiptCatalogs(context, List.of(line), time);
        batch.validateDates(line);
        verify(repo).findReceiptCatalogs(context, Set.of(50L));
        verifyNoMoreInteractions(repo);
    }

    @Test
    void oneThousandDifferentScopesUseOneReadAndNoIoWhileApplyingAndValidating() {
        List<ReceiptCatalog> catalogs = unusedCatalogs(1000);
        Set<Long> ids = catalogs.stream().map(row -> row.catalog().getId()).collect(Collectors.toSet());
        when(repo.findReceiptCatalogs(context, ids)).thenReturn(catalogs);
        List<InvTransactionDTO> lines = IntStream.range(0, 1000)
                .<InvTransactionDTO>mapToObj(index -> InvTransactionDTO.builder().itemId(10L).siteId(30L)
                        .warehouseId((long) index + 40).locationId((long) index + 100)
                        .useManualLot(true).selectedLotCatalogId(50L + index).build()).toList();
        LotAssignmentPolicyService.ReceiptCatalogs batch = service.prepareDraftCatalogs(
                context, lines, List.of(item(true)), false);
        verify(repo).findReceiptCatalogs(context, ids);
        verifyNoMoreInteractions(repo);
        clearInvocations(repo);
        for (InvTransactionDTO line : lines) {
            assertThat(service.applyDraftPolicy(item(true), time, line, batch)).isNull();
            batch.validateDates(line, time);
            assertThat(line.getExpiredAt()).isEqualTo(time.plusSeconds(86400));
        }
        verifyNoInteractions(repo);
    }

    @Test
    void receiptValidationAcrossDifferentScopesDoesNotReadPerScope() {
        List<ReceiptCatalog> catalogs = unusedCatalogs(1000);
        Set<Long> ids = catalogs.stream().map(row -> row.catalog().getId()).collect(Collectors.toSet());
        when(repo.findReceiptCatalogs(context, ids)).thenReturn(catalogs);
        List<InvTransactionDTO> lines = IntStream.range(0, 1000)
                .<InvTransactionDTO>mapToObj(index -> InvTransactionDTO.builder().itemId(10L).siteId(30L)
                        .warehouseId((long) index + 40).useManualLot(true)
                        .selectedLotCatalogId(50L + index).expiredAt(time.plusSeconds(86400)).build()).toList();
        LotAssignmentPolicyService.ReceiptCatalogs batch = service.prepareReceiptCatalogs(context, lines, time);
        lines.forEach(batch::validateDates);
        verify(repo).findReceiptCatalogs(context, ids);
        verifyNoMoreInteractions(repo);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ITEM", "SITE", "WAREHOUSE", "LOCATION", "LEVEL"})
    void batchDoesNotReuseBindingForDifferentScope(String dimension) {
        stub(catalog(), binding());
        InvTransactionDTO line = line();
        switch (dimension) {
            case "ITEM" -> line.setItemId(11L);
            case "SITE" -> line.setSiteId(31L);
            case "WAREHOUSE" -> line.setWarehouseId(41L);
            case "LOCATION" -> line.setLocationId(70L);
            case "LEVEL" -> {
                LotBinding binding = binding();
                binding.setBindingLevel("LOCATION");
                stub(catalog(), binding);
            }
            default -> throw new IllegalArgumentException(dimension);
        }
        assertThatThrownBy(() -> service.prepareReceiptCatalogs(context, List.of(line), time))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void autoItemClearsClientSelectionAndDoesNotReadCatalog() {
        InvTransactionDTO line = line();
        line.setSelectedLotCatalogCode("IGNORE");
        line.setLotId(77L);
        line.setLotCode("IGNORE");
        LotAssignmentPolicyService.ReceiptCatalogs batch = service.prepareDraftCatalogs(
                context, List.of(line), List.of(item(false)), true);
        assertThat(service.applyImportDraftPolicy(item(false), time, line, batch)).isNull();
        assertThat(line.getUseManualLot()).isFalse();
        assertThat(line.getSelectedLotCatalogId()).isNull();
        assertThat(line.getSelectedLotCatalogCode()).isNull();
        assertThat(line.getLotId()).isNull();
        assertThat(line.getLotCode()).isNull();
        verifyNoInteractions(repo);
    }

    @Test
    void manualItemRequiresSelection() {
        InvTransactionDTO line = line();
        line.setSelectedLotCatalogId(null);
        assertThat(service.applyDraftPolicy(item(true), time, line,
                LotAssignmentPolicyService.ReceiptCatalogs.empty()))
                .extracting(BusinessException::getCode)
                .isEqualTo(ValidationCode.lot_policy_manual_catalog_required.getCode());
        verifyNoInteractions(repo);
    }

    @Test
    void importResolvesNormalizedCodesOnceAndChecksEveryHeadersOwnDate() {
        when(repo.findReceiptCatalogsByCodes(context, Set.of("LOT-A"))).thenReturn(
                List.of(new ReceiptCatalog(catalog(), null, null)));
        InvTransactionDTO first = line();
        first.setSelectedLotCatalogCode(" lot-a ");
        InvTransactionDTO second = line();
        second.setSelectedLotCatalogCode("LOT-A");
        LotAssignmentPolicyService.ReceiptCatalogs batch = service.prepareDraftCatalogs(
                context, List.of(first, second), List.of(item(true)), true);
        assertThat(service.applyImportDraftPolicy(item(true), time, first, batch)).isNull();
        assertThat(first.getSelectedLotCatalogId()).isEqualTo(50L);
        assertThat(first.getSelectedLotCatalogCode()).isEqualTo("LOT-A");
        assertThat(service.applyImportDraftPolicy(item(true), catalog().getValidTo(), second, batch))
                .extracting(BusinessException::getCode)
                .isEqualTo(ValidationCode.lot_policy_catalog_not_eligible.getCode());
        verify(repo).findReceiptCatalogsByCodes(context, Set.of("LOT-A"));
        verifyNoMoreInteractions(repo);
    }

    @Test
    void importCannotAcceptIdWithoutCode() {
        InvTransactionDTO line = line();
        LotAssignmentPolicyService.ReceiptCatalogs batch = service.prepareDraftCatalogs(
                context, List.of(line), List.of(item(true)), true);
        assertThat(service.applyImportDraftPolicy(item(true), time, line, batch))
                .extracting(BusinessException::getCode)
                .isEqualTo(ValidationCode.lot_policy_manual_catalog_required.getCode());
        assertThat(line.getSelectedLotCatalogId()).isNull();
        verifyNoInteractions(repo);
    }

    @Test
    void companyMismatchDoesNotEnterSnapshot() {
        LotCatalog catalog = catalog();
        catalog.setCompanyId(2L);
        stub(catalog, null);
        assertThatThrownBy(() -> service.prepareReceiptCatalogs(context, List.of(line()), time))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void existingCatalogDatesCannotBeOverriddenOnUnusedDraft() {
        LotCatalog catalog = catalog();
        catalog.setExpiredAt(time.plusSeconds(86400));
        stub(catalog, null);
        InvTransactionDTO line = line();
        line.setExpiredAt(time.plusSeconds(172800));
        LotAssignmentPolicyService.ReceiptCatalogs batch = service.prepareReceiptCatalogs(context, List.of(line), time);
        assertThatThrownBy(() -> batch.validateDates(line)).isInstanceOf(BusinessException.class);
    }

    private void stub(LotCatalog catalog, LotBinding binding) {
        when(repo.findReceiptCatalogs(context, Set.of(50L)))
                .thenReturn(List.of(new ReceiptCatalog(catalog, binding, null)));
    }

    @ParameterizedTest
    @CsvSource({"ITEM,false", "SITE,false", "WAREHOUSE,false", "LOCATION,false",
            "ITEM,true", "SITE,true", "WAREHOUSE,true", "LOCATION,true"})
    void unusedCatalogCannotServeDifferentScopesWithinTheSameDraftOrSubmission(String dimension, boolean byCode) {
        LotCatalog catalog = catalog();
        InvTransactionDTO first = line();
        first.setItemCode("ITEM-A");
        first.setSelectedLotCatalogCode("LOT-A");
        InvTransactionDTO second = line();
        second.setItemCode("ITEM-A");
        second.setSelectedLotCatalogCode("LOT-A");
        ItemDTO secondItem = item(true);
        switch (dimension) {
            case "ITEM" -> {
                second.setItemId(11L);
                second.setItemCode("ITEM-B");
                secondItem = ItemDTO.builder().id(11L).code("ITEM-B").useManualLot(true).status(1).build();
            }
            case "SITE" -> second.setSiteId(31L);
            case "WAREHOUSE" -> second.setWarehouseId(41L);
            case "LOCATION" -> second.setLocationId(70L);
            default -> throw new IllegalArgumentException(dimension);
        }
        if (byCode) {
            when(repo.findReceiptCatalogsByCodes(context, Set.of("LOT-A")))
                    .thenReturn(List.of(new ReceiptCatalog(catalog, null, null)));
        } else {
            stub(catalog, null);
        }
        List<InvTransactionDTO> lines = List.of(first, second);
        LotAssignmentPolicyService.ReceiptCatalogs batch = service.prepareDraftCatalogs(
                context, lines, List.of(item(true), secondItem), byCode);
        if (byCode) {
            assertThat(service.applyImportDraftPolicy(item(true), time, first, batch)).isNull();
            assertThat(service.applyImportDraftPolicy(secondItem, time, second, batch))
                    .extracting(BusinessException::getCode)
                    .isEqualTo(ValidationCode.lot_policy_catalog_not_eligible.getCode());
            verify(repo).findReceiptCatalogsByCodes(context, Set.of("LOT-A"));
        } else {
            assertThat(service.applyDraftPolicy(item(true), time, first, batch)).isNull();
            assertThat(service.applyDraftPolicy(secondItem, time, second, batch))
                    .extracting(BusinessException::getCode)
                    .isEqualTo(ValidationCode.lot_policy_catalog_not_eligible.getCode());
            verify(repo).findReceiptCatalogs(context, Set.of(50L));
        }
        verifyNoMoreInteractions(repo);
    }

    @Test
    void submissionRejectsSharedUnusedCatalogAcrossItemsBeforeFreezingOrPosting() {
        stub(catalog(), null);
        InvTransactionDTO second = line();
        second.setItemId(11L);

        assertThatThrownBy(() -> service.prepareReceiptCatalogs(context, List.of(line(), second), time))
                .isInstanceOfSatisfying(BusinessException.class, failure ->
                        assertThat(failure.getCode()).isEqualTo("14502"));
        verify(repo).findReceiptCatalogs(context, Set.of(50L));
        verifyNoMoreInteractions(repo);
    }

    @Test
    void unusedCatalogAcceptsRepeatedLinesWithinTheSameScope() {
        stub(catalog(), null);
        List<InvTransactionDTO> lines = List.of(line(), line());
        LotAssignmentPolicyService.ReceiptCatalogs batch = service.prepareReceiptCatalogs(context, lines, time);
        lines.forEach(batch::validateDates);
        verify(repo).findReceiptCatalogs(context, Set.of(50L));
        verifyNoMoreInteractions(repo);
    }

    private LotCatalog catalog() {
        return LotCatalog.builder().id(50L).companyId(1L).code("LOT-A").status(1)
                .validFrom(time).validTo(time.plusSeconds(86400 * 30)).build();
    }

    private List<ReceiptCatalog> unusedCatalogs(int count) {
        return IntStream.range(0, count).mapToObj(index -> {
            LotCatalog catalog = catalog();
            catalog.setId(50L + index);
            catalog.setCode("LOT-" + index);
            catalog.setExpiredAt(time.plusSeconds(86400));
            return new ReceiptCatalog(catalog, null, null);
        }).toList();
    }

    private LotBinding binding() {
        return LotBinding.builder().id(60L).companyId(1L).lotCatalogId(50L)
                .itemId(10L).siteId(30L).warehouseId(40L).bindingLevel("WAREHOUSE")
                .status(1).state("ACTIVE").build();
    }

    private ItemDTO item(boolean manual) {
        return ItemDTO.builder().id(10L).code("ITEM-A").useManualLot(manual).status(1).build();
    }

    private InvTransactionDTO line() {
        return InvTransactionDTO.builder().itemId(10L).siteId(30L).warehouseId(40L)
                .useManualLot(true).selectedLotCatalogId(50L).build();
    }
}
