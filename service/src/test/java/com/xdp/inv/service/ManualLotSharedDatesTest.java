package com.xdp.inv.service;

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
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ManualLotSharedDatesTest {

    private static final Instant TIME = Instant.parse("2026-10-27T03:00:00Z");

    @ParameterizedTest
    @CsvSource({"MANUFACTURE,FORM", "EXPIRY,FORM", "NULL_THEN_DATE,FORM",
            "MANUFACTURE,IMPORT", "EXPIRY,IMPORT", "NULL_THEN_DATE,IMPORT",
            "MANUFACTURE,SUBMIT", "EXPIRY,SUBMIT", "NULL_THEN_DATE,SUBMIT"})
    void rejectsDifferentDatesAcrossLinesOfOneUnusedLotBeforeApproval(String difference, String stage) {
        RequestContext context = RequestContext.of(137L, "tester");
        ManualLotReceiptCustomRepo repo = mock(ManualLotReceiptCustomRepo.class);
        LotCatalog catalog = LotCatalog.builder().id(50L).companyId(137L).code("LOT-A").status(1)
                .validFrom(TIME.minusSeconds(86400)).validTo(TIME.plusSeconds(86400)).build();
        List<ReceiptCatalog> rows = List.of(new ReceiptCatalog(catalog, null, null));
        when(repo.findReceiptCatalogs(context, Set.of(50L))).thenReturn(rows);
        when(repo.findReceiptCatalogsByCodes(context, Set.of("LOT-A"))).thenReturn(rows);
        LotAssignmentPolicyService policy = new LotAssignmentPolicyService(repo);
        InvTransactionDTO first = line();
        InvTransactionDTO second = line();
        if ("MANUFACTURE".equals(difference)) {
            second.setManufacturedAt(TIME.minusSeconds(86400 * 2));
        } else {
            second.setExpiredAt(TIME.plusSeconds(86400 * 2));
            if ("NULL_THEN_DATE".equals(difference)) {
                first.setExpiredAt(null);
            }
        }
        List<InvTransactionDTO> lines = List.of(first, second);
        ItemDTO item = ItemDTO.builder().id(10L).code("ITEM-A").status(1).useManualLot(true).build();
        boolean imported = "IMPORT".equals(stage);
        ReceiptCatalogs batch = "SUBMIT".equals(stage)
                ? policy.prepareReceiptCatalogs(context, lines, TIME)
                : policy.prepareDraftCatalogs(context, lines, List.of(item), imported);
        batch.seedDates(first, TIME);
        batch.validateDates(first, TIME);
        batch.seedDates(second, TIME);

        assertThatThrownBy(() -> batch.validateDates(second, TIME))
                .isInstanceOfSatisfying(BusinessException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("14502");
                    assertThat(MessageContext.getMessage(failure.getMessage(), failure.getArgs(),
                            Locale.forLanguageTag("vi")))
                            .contains("ITEM-A", "LOT-A", "ngày sản xuất", "hạn sử dụng", "Vui lòng")
                            .doesNotContain("{", "}");
                    assertThat(MessageContext.getMessage(failure.getMessage(), failure.getArgs(), Locale.ENGLISH))
                            .contains("ITEM-A", "LOT-A", "dates differ").doesNotContain("{", "}");
                    assertThat(MessageContext.getMessage(failure.getMessage(), failure.getArgs(),
                            Locale.forLanguageTag("lo")))
                            .contains("ITEM-A", "LOT-A").doesNotContain("{", "}");
                });
        assertThat(catalog.getManufacturedAt()).isNull();
        assertThat(catalog.getExpiredAt()).isNull();
        if (imported) {
            verify(repo).findReceiptCatalogsByCodes(context, Set.of("LOT-A"));
        } else {
            verify(repo).findReceiptCatalogs(context, Set.of(50L));
        }
        verifyNoMoreInteractions(repo);
    }

    @ParameterizedTest
    @CsvSource({"SAME,FORM", "SEED_MISSING,FORM", "NO_DATES,FORM", "SAME_DAY,FORM",
            "SAME,IMPORT", "SEED_MISSING,IMPORT", "NO_DATES,IMPORT", "SAME_DAY,IMPORT",
            "SAME,SUBMIT", "SEED_MISSING,SUBMIT", "NO_DATES,SUBMIT", "SAME_DAY,SUBMIT"})
    void matchingOrSeededDatesRemainEligibleAndDoNotMutateTheCatalog(String scenario, String stage) {
        RequestContext context = RequestContext.of(137L, "tester");
        ManualLotReceiptCustomRepo repo = mock(ManualLotReceiptCustomRepo.class);
        LotCatalog catalog = LotCatalog.builder().id(50L).companyId(137L).code("LOT-A").status(1)
                .validFrom(TIME.minusSeconds(86400)).validTo(TIME.plusSeconds(86400)).build();
        List<ReceiptCatalog> rows = List.of(new ReceiptCatalog(catalog, null, null));
        when(repo.findReceiptCatalogs(context, Set.of(50L))).thenReturn(rows);
        when(repo.findReceiptCatalogsByCodes(context, Set.of("LOT-A"))).thenReturn(rows);
        LotAssignmentPolicyService policy = new LotAssignmentPolicyService(repo);
        InvTransactionDTO first = line();
        InvTransactionDTO second = line();
        if ("SEED_MISSING".equals(scenario) || "NO_DATES".equals(scenario)) {
            second.setManufacturedAt(null);
            second.setExpiredAt(null);
        }
        if ("NO_DATES".equals(scenario)) {
            first.setManufacturedAt(null);
            first.setExpiredAt(null);
        } else if ("SAME_DAY".equals(scenario)) {
            second.setManufacturedAt(first.getManufacturedAt().plusSeconds(3600));
        }
        List<InvTransactionDTO> lines = List.of(first, second);
        ItemDTO item = ItemDTO.builder().id(10L).code("ITEM-A").status(1).useManualLot(true).build();
        boolean imported = "IMPORT".equals(stage);
        ReceiptCatalogs batch = "SUBMIT".equals(stage)
                ? policy.prepareReceiptCatalogs(context, lines, TIME)
                : policy.prepareDraftCatalogs(context, lines, List.of(item), imported);
        batch.seedDates(first, TIME);
        batch.validateDates(first, TIME);
        batch.seedDates(second, TIME);
        assertThatCode(() -> batch.validateDates(second, TIME)).doesNotThrowAnyException();
        assertThat(second.getExpiredAt()).isEqualTo(first.getExpiredAt());
        if (!"SAME_DAY".equals(scenario)) {
            assertThat(second.getManufacturedAt()).isEqualTo(first.getManufacturedAt());
        }
        assertThat(catalog.getManufacturedAt()).isNull();
        assertThat(catalog.getExpiredAt()).isNull();
        if (imported) {
            verify(repo).findReceiptCatalogsByCodes(context, Set.of("LOT-A"));
        } else {
            verify(repo).findReceiptCatalogs(context, Set.of(50L));
        }
        verifyNoMoreInteractions(repo);
    }

    @ParameterizedTest
    @ValueSource(strings = {"MANUFACTURE", "EXPIRY", "NULL_THEN_DATE"})
    void approvalUsesTheSameDateConflictGuardWithoutWritingTheFirstLineEarly(String difference) {
        RequestContext context = mock(RequestContext.class);
        when(context.getCompanyId()).thenReturn(137L);
        when(context.getRequestTime()).thenReturn(TIME);
        ManualLotReceiptCustomRepo repo = mock(ManualLotReceiptCustomRepo.class);
        LotCatalog catalog = LotCatalog.builder().id(50L).companyId(137L).code("LOT-A").status(1)
                .validFrom(TIME.minusSeconds(86400)).validTo(TIME.plusSeconds(86400)).build();
        when(repo.findReceiptCatalogs(context, Set.of(50L)))
                .thenReturn(List.of(new ReceiptCatalog(catalog, null, null)));
        ManualLotReceiptResolver resolver = new ManualLotReceiptResolver(repo, mock(RedisLockService.class));
        InvTransactionDTO first = line();
        first.setId(11L);
        InvTransactionDTO second = line();
        second.setId(12L);
        if ("MANUFACTURE".equals(difference)) {
            second.setManufacturedAt(TIME.minusSeconds(86400 * 2));
        } else {
            second.setExpiredAt(TIME.plusSeconds(86400 * 2));
            if ("NULL_THEN_DATE".equals(difference)) {
                first.setExpiredAt(null);
            }
        }
        ItemDTO item = ItemDTO.builder().id(10L).code("ITEM-A").expiryManaged(false).build();
        ReceiptExpiryPolicy.capture(first, null, item, TIME);
        ReceiptExpiryPolicy.freeze(first);
        ReceiptExpiryPolicy.capture(second, null, item, TIME);
        ReceiptExpiryPolicy.freeze(second);
        InvHeaderDTO header = InvHeaderDTO.builder().id(100L).transDate(TIME).build();
        ManualLotReceiptResolver.ReceiptBatch batch = resolver.prepare(context, header, List.of(first, second));
        clearInvocations(repo);
        LotMasterDTO movement = LotMasterDTO.builder().itemId(10L).siteId(20L).warehouseId(30L).unit("EA")
                .quantity(BigDecimal.ONE).available(BigDecimal.ONE).unitCost(BigDecimal.TEN).build();
        resolver.resolve(context, header, first, LotMasterDTO.copy(movement), batch);

        assertThatThrownBy(() -> resolver.resolve(context, header, second, LotMasterDTO.copy(movement), batch))
                .isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getMessage()).endsWith(".detail.shared_dates"));
        assertThat(batch.masters()).singleElement()
                .satisfies(master -> assertThat(master.getAvailable()).isEqualByComparingTo(BigDecimal.ONE));
        verifyNoInteractions(repo);
    }

    private static InvTransactionDTO line() {
        return InvTransactionDTO.builder().itemId(10L).itemCode("ITEM-A").siteId(20L).warehouseId(30L)
                .useManualLot(true).selectedLotCatalogId(50L).selectedLotCatalogCode("LOT-A")
                .manufacturedAt(TIME.minusSeconds(86400)).expiredAt(TIME.plusSeconds(86400)).build();
    }
}
