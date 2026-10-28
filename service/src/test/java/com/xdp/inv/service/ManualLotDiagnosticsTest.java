package com.xdp.inv.service;

import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo.ReceiptCatalog;
import com.xdp.inv.service.LotAssignmentPolicyService.ReceiptCatalogs;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ManualLotDiagnosticsTest {

    private static final Instant TIME = Instant.parse("2026-10-27T03:00:00Z");
    private final RequestContext context = RequestContext.of(137L, "tester");
    private final ManualLotReceiptCustomRepo repo = mock(ManualLotReceiptCustomRepo.class);
    private final LotAssignmentPolicyService policy = new LotAssignmentPolicyService(repo);
    private final ManualLotReceiptResolver resolver = new ManualLotReceiptResolver(repo, mock(RedisLockService.class));

    @ParameterizedTest
    @MethodSource("invalidCases")
    void allReceiptStagesKeepTheSameSpecificCauseAndFriendlyMessage(String scenario, String language) {
        LotCatalog catalog = LotCatalog.builder().id(50L).companyId(137L).code("LOT-A").status(1)
                .validFrom(TIME.minusSeconds(60)).validTo(TIME.plusSeconds(60)).build();
        LotBinding binding = LotBinding.builder().id(60L).companyId(137L).lotCatalogId(50L)
                .itemId(10L).siteId(30L).warehouseId(40L).bindingLevel("WAREHOUSE").state("ACTIVE").status(1)
                .build();
        InvTransactionDTO first = line(10L, "ITEM-A");
        InvTransactionDTO second = line(10L, "ITEM-A");
        switch (scenario) {
            case "inactive" -> catalog.setStatus(0);
            case "invalid_period" -> catalog.setValidFrom(null);
            case "not_yet_valid" -> catalog.setValidFrom(TIME.plusSeconds(1));
            case "no_longer_valid" -> catalog.setValidTo(TIME);
            case "expired" -> catalog.setExpiredAt(TIME);
            case "binding_inactive" -> binding.setState("CLOSED");
            case "binding_item" -> binding.setItemId(20L);
            case "binding_site" -> binding.setSiteId(31L);
            case "binding_warehouse" -> binding.setWarehouseId(41L);
            case "binding_location" -> {
                binding.setLocationId(70L);
                binding.setBindingLevel("LOCATION");
            }
            case "shared_item" -> {
                second.setItemId(20L);
                second.setItemCode("ITEM-B");
            }
            case "shared_site" -> second.setSiteId(31L);
            case "shared_warehouse" -> second.setWarehouseId(41L);
            case "shared_location" -> second.setLocationId(70L);
            case "not_found" -> { }
            default -> throw new IllegalArgumentException(scenario);
        }
        boolean shared = scenario.startsWith("shared_");
        List<InvTransactionDTO> lines = shared ? List.of(first, second) : List.of(first);
        List<ReceiptCatalog> rows = "not_found".equals(scenario) ? List.of()
                : List.of(new ReceiptCatalog(catalog, shared ? null : binding, null));
        when(repo.findReceiptCatalogs(context, Set.of(50L))).thenReturn(rows);
        when(repo.findReceiptCatalogsByCodes(context, Set.of("LOT-A"))).thenReturn(rows);
        ItemDTO itemA = item(10L, "ITEM-A");
        ItemDTO itemB = item(20L, "ITEM-B");
        List<ItemDTO> items = List.of(itemA, itemB);
        ReceiptCatalogs draft = policy.prepareDraftCatalogs(context, lines, items, false);
        ReceiptCatalogs imported = policy.prepareDraftCatalogs(context, lines, items, true);
        if (shared) {
            assertThat(policy.applyDraftPolicy(itemA, TIME, first, draft)).isNull();
            assertThat(policy.applyImportDraftPolicy(itemA, TIME, first, imported)).isNull();
        }
        InvTransactionDTO offending = shared ? second : first;
        ItemDTO item = offending.getItemId().equals(10L) ? itemA : itemB;
        BusinessException draftFailure = policy.applyDraftPolicy(item, TIME, offending, draft);
        BusinessException importFailure = policy.applyImportDraftPolicy(item, TIME, offending, imported);
        // Import không tìm thấy mã sẽ xóa ID nguồn; persisted receipt vẫn có ID đã chọn.
        offending.setSelectedLotCatalogId(50L);
        BusinessException submitFailure = catchThrowableOfType(BusinessException.class,
                () -> policy.prepareReceiptCatalogs(context, lines, TIME));
        BusinessException approvalFailure = catchThrowableOfType(BusinessException.class,
                () -> resolver.prepare(context, InvHeaderDTO.builder().transDate(TIME).build(), lines));

        assertThat(draftFailure).isNotNull();
        assertThat(draftFailure.getCode()).isEqualTo("14502");
        assertThat(draftFailure.getMessage()).endsWith(".detail." + scenario);
        Locale locale = Locale.forLanguageTag(language);
        String message = message(draftFailure, locale);
        assertThat(message).contains(offending.getItemCode(), "LOT-A")
                .doesNotContain("{", "}", ".validate.", "null", "companyId", "selectedLotCatalogId");
        if ("vi".equals(language)) {
            assertThat(message).contains("Hàng hóa", "Vui lòng");
        }
        if ("shared_item".equals(scenario)) {
            assertThat(message).contains("ITEM-A", "ITEM-B");
        }
        if (Set.of("not_yet_valid", "no_longer_valid", "expired").contains(scenario)) {
            assertThat(message).contains("27/10/2026", "10:00:00");
        }
        assertThat(message(importFailure, locale)).isEqualTo(message);
        assertThat(message(submitFailure, locale)).isEqualTo(message);
        assertThat(message(approvalFailure, locale)).isEqualTo(message);
        verify(repo, times(3)).findReceiptCatalogs(context, Set.of(50L));
        verify(repo).findReceiptCatalogsByCodes(context, Set.of("LOT-A"));
        verifyNoMoreInteractions(repo);
    }

    @ParameterizedTest
    @ValueSource(strings = {"vi", "en", "lo"})
    void missingSelectionReportsTheItemWithoutInternalIds(String language) {
        InvTransactionDTO line = line(10L, "ITEM-A");
        line.setSelectedLotCatalogId(null);
        BusinessException draft = policy.applyDraftPolicy(item(10L, "ITEM-A"), TIME, line, ReceiptCatalogs.empty());
        BusinessException submit = catchThrowableOfType(BusinessException.class,
                () -> policy.prepareReceiptCatalogs(context, List.of(line), TIME));
        BusinessException approval = catchThrowableOfType(BusinessException.class,
                () -> resolver.prepare(context, InvHeaderDTO.builder().transDate(TIME).build(), List.of(line)));
        Locale locale = Locale.forLanguageTag(language);
        assertThat(draft.getCode()).isEqualTo("14501");
        String message = message(draft, locale);
        assertThat(message).contains("ITEM-A").doesNotContain("{", "}", "null", "selectedLotCatalogId");
        assertThat(message(submit, locale)).isEqualTo(message);
        assertThat(message(approval, locale)).isEqualTo(message);
        verifyNoMoreInteractions(repo);
    }

    @ParameterizedTest
    @ValueSource(strings = {"vi", "en", "lo"})
    void invalidCodeAndIncompleteInputsStillExplainWhichItemNeedsCorrection(String language) {
        InvTransactionDTO line = line(10L, "ITEM-A");
        Locale locale = Locale.forLanguageTag(language);
        line.setSelectedLotCatalogCode("INVALID LOT");
        BusinessException invalidCode = policy.applyImportDraftPolicy(item(10L, "ITEM-A"), TIME,
                line, ReceiptCatalogs.empty());
        assertThat(invalidCode.getMessage()).endsWith(".detail.invalid_code");
        assertThat(message(invalidCode, locale)).contains("ITEM-A", "INVALID LOT").doesNotContain("{", "}");

        line.setSelectedLotCatalogId(50L);
        line.setSelectedLotCatalogCode("LOT-A");
        LotCatalog catalog = LotCatalog.builder().id(50L).companyId(137L).code("LOT-A").status(1)
                .validFrom(TIME.minusSeconds(60)).validTo(TIME.plusSeconds(60)).build();
        when(repo.findReceiptCatalogs(context, Set.of(50L)))
                .thenReturn(List.of(new ReceiptCatalog(catalog, null, null)));
        ReceiptCatalogs batch = policy.prepareDraftCatalogs(context, List.of(line),
                List.of(item(10L, "ITEM-A")), false);
        BusinessException missingDate = policy.applyDraftPolicy(item(10L, "ITEM-A"), null, line, batch);
        assertThat(missingDate.getMessage()).endsWith(".detail.missing_date");
        assertThat(message(missingDate, locale)).contains("ITEM-A", "LOT-A").doesNotContain("{", "}");
        line.setWarehouseId(null);
        BusinessException missingDimensions = policy.applyDraftPolicy(item(10L, "ITEM-A"), TIME, line, batch);
        assertThat(missingDimensions.getMessage()).endsWith(".detail.missing_dimensions");
        assertThat(message(missingDimensions, locale)).contains("ITEM-A", "LOT-A").doesNotContain("{", "}");
        verify(repo).findReceiptCatalogs(context, Set.of(50L));
        verifyNoMoreInteractions(repo);
    }

    private static Stream<Arguments> invalidCases() {
        return Stream.of("inactive", "invalid_period", "not_yet_valid", "no_longer_valid", "expired",
                        "binding_inactive", "binding_item", "binding_site", "binding_warehouse", "binding_location",
                        "shared_item", "shared_site", "shared_warehouse", "shared_location", "not_found")
                .flatMap(scenario -> Stream.of("vi", "en", "lo").map(language -> Arguments.of(scenario, language)));
    }

    private static String message(BusinessException failure, Locale locale) {
        assertThat(failure).isNotNull();
        return MessageContext.getMessage(failure.getMessage(), failure.getArgs(), locale);
    }

    private static ItemDTO item(Long id, String code) {
        return ItemDTO.builder().id(id).code(code).status(1).useManualLot(true).build();
    }

    private static InvTransactionDTO line(Long itemId, String itemCode) {
        return InvTransactionDTO.builder().itemId(itemId).itemCode(itemCode).siteId(30L).warehouseId(40L)
                .useManualLot(true).selectedLotCatalogId(50L).selectedLotCatalogCode("LOT-A").build();
    }
}
