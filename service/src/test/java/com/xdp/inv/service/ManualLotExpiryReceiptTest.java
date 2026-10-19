package com.xdp.inv.service;

import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo.ReceiptCatalog;
import com.xdp.inv.service.ManualLotReceiptResolver.ReceiptBatch;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ManualLotExpiryReceiptTest {
    final ManualLotReceiptCustomRepo receiptRepo = mock(ManualLotReceiptCustomRepo.class);

    final RedisLockService locks = mock(RedisLockService.class);

    final ManualLotReceiptResolver service = new ManualLotReceiptResolver(receiptRepo, locks);

    final Instant now = Instant.parse("2026-10-10T05:00:00Z");

    final Instant manufacture = Instant.parse("2026-10-01T05:00:00Z");

    final Instant expiry = ExpiryDates.boundary(LocalDate.of(2026, 10, 31));

    final RequestContext context = mock(RequestContext.class);

    LotCatalog catalog() {
        when(context.getCompanyId()).thenReturn(137L);
        when(context.getRequestTime()).thenReturn(now);
        LotCatalog catalog = LotCatalog.builder().id(50L).companyId(137L).code("LOT-A").status(1)
                .validFrom(now.minusSeconds(86400)).validTo(now.plusSeconds(86400)).build();
        when(receiptRepo.findReceiptCatalogs(context, Set.of(50L)))
                .thenReturn(List.of(new ReceiptCatalog(catalog, null, null)));
        return catalog;
    }

    InvTransactionDTO line() {
        InvTransactionDTO line = InvTransactionDTO.builder().id(11L).itemId(10L).siteId(20L).warehouseId(30L)
                .useManualLot(true).selectedLotCatalogId(50L).selectedLotCatalogCode("LOT-A")
                .manufacturedAt(manufacture).expiredAt(expiry).build();
        ReceiptExpiryPolicy.capture(line, null, ItemDTO.builder().id(10L).expiryManaged(false)
                .expiryPolicyVersion(1L).build(), now);
        ReceiptExpiryPolicy.freeze(line);
        return line;
    }

    ManualLotReceiptResolver.ResolvedReceipt resolve(InvTransactionDTO line) {
        InvHeaderDTO header = InvHeaderDTO.builder().id(100L).transDate(now).build();
        ReceiptBatch batch = service.prepare(context, header, List.of(line));
        return service.resolve(context, header, line,
                LotMasterDTO.builder().itemId(10L).siteId(20L).warehouseId(30L).unit("EA")
                        .quantity(BigDecimal.ONE).available(BigDecimal.ONE).unitCost(BigDecimal.TEN)
                        .totalAmount(BigDecimal.TEN).build(),
                batch);
    }

    @Test
    void firstReceiptFillsOnlyMissingDatesAfterLockAndCopiesDatesToMovement() {
        LotCatalog catalog = catalog();
        ManualLotReceiptResolver.ResolvedReceipt result = resolve(line());
        assertThat(catalog.getManufacturedAt()).isEqualTo(manufacture);
        assertThat(catalog.getExpiredAt()).isEqualTo(expiry);
        assertThat(result.master().getManufacturedAt()).isEqualTo(manufacture);
        assertThat(result.movement().getExpiredDate()).isEqualTo(expiry);
        InOrder order = inOrder(locks, receiptRepo);
        order.verify(locks).acquireItemLocksUntilTransactionCompletion(
                List.of(RedisLockService.LockKeyBuilder.lotCatalog(137L, 50L)));
        order.verify(receiptRepo).findReceiptCatalogs(context, Set.of(50L));
        order.verifyNoMoreInteractions();
        verify(receiptRepo, never()).processUpdateReceiptDates(any(), any(), any());
    }

    @Test
    void usedCatalogCannotBeExtendedOrHaveMissingDatesFilled() {
        LotCatalog catalog = catalog();
        catalog.setExpiredAt(expiry);
        usedCatalog(catalog, null);
        InvTransactionDTO line = line();
        line.setExpiredAt(expiry.plusSeconds(86400));
        assertThatThrownBy(() -> resolve(line)).isInstanceOf(BusinessException.class);
        assertThat(catalog.getManufacturedAt()).isNull();
        assertThat(catalog.getExpiredAt()).isEqualTo(expiry);
        verify(receiptRepo, never()).processUpdateReceiptDates(any(), any(), any());
        line.setExpiredAt(expiry);
        assertThatThrownBy(() -> resolve(line)).isInstanceOf(BusinessException.class);
    }

    @Test
    void catalogExpiryOrManufactureMismatchRejectsReceiptWithoutChangingDates() {
        LotCatalog catalog = catalog();
        catalog.setManufacturedAt(manufacture.minusSeconds(86400));
        assertThatThrownBy(() -> resolve(line())).isInstanceOf(BusinessException.class);
        verify(receiptRepo, never()).processUpdateReceiptDates(any(), any(), any());
        catalog.setManufacturedAt(manufacture);
        catalog.setExpiredAt(now);
        assertThatThrownBy(() -> resolve(line())).isInstanceOf(BusinessException.class);
    }

    @Test
    void firstReceiptUsesFrozenFormulaAndPreservesTheCatalogDateAlreadyDeclared() {
        LotCatalog catalog = catalog();
        catalog.setManufacturedAt(manufacture);
        InvTransactionDTO line = line();
        ItemDTO item = ItemDTO.builder().id(10L).code("VT-A").expiryManaged(true)
                .expiryCalculationMethod(ExpiryCalculationMethod.MANUFACTURE_DATE)
                .expiryDays(30).expiryPolicyVersion(3L).build();
        ReceiptExpiryPolicy.capture(line, null, item, now);
        ReceiptExpiryPolicy.freeze(line);

        ManualLotReceiptResolver.ResolvedReceipt result = resolve(line);

        assertThat(catalog.getManufacturedAt()).isEqualTo(manufacture);
        assertThat(catalog.getExpiredAt()).isEqualTo(expiry);
        assertThat(result.master().getExpiredDate()).isEqualTo(expiry);
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("frozen")).isEqualTo(true);
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("expiryPolicyVersion")).isEqualTo(3L);
        verify(receiptRepo, never()).processUpdateReceiptDates(any(), any(), any());
    }

    @Test
    void pendingFormulaMismatchFailsBeforeFillingUnusedCatalogDates() {
        LotCatalog catalog = catalog();
        InvTransactionDTO line = line();
        ItemDTO item = ItemDTO.builder().id(10L).code("VT-A").expiryManaged(true)
                .expiryCalculationMethod(ExpiryCalculationMethod.MANUFACTURE_DATE)
                .expiryDays(30).expiryPolicyVersion(3L).build();
        ReceiptExpiryPolicy.capture(line, null, item, now);
        ReceiptExpiryPolicy.freeze(line);
        line.setExpiredAt(expiry.plusSeconds(86400));

        assertThatThrownBy(() -> resolve(line)).isInstanceOfSatisfying(BusinessException.class,
                failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.lot_master_expiry_dates_invalid.getCode()));

        assertThat(catalog.getManufacturedAt()).isNull();
        assertThat(catalog.getExpiredAt()).isNull();
        verify(receiptRepo, never()).processUpdateReceiptDates(any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = { "EXPIRED", "FUTURE_MANUFACTURE" })
    void invalidReceiptDatesCannotCreateOrFillManualLot(String scenario) {
        LotCatalog catalog = catalog();
        InvTransactionDTO line = line();
        if ("EXPIRED".equals(scenario)) {
            line.setExpiredAt(now);
        } else {
            line.setManufacturedAt(now.plusSeconds(86400));
        }

        assertThatThrownBy(() -> resolve(line)).isInstanceOf(BusinessException.class);

        assertThat(catalog.getManufacturedAt()).isNull();
        assertThat(catalog.getExpiredAt()).isNull();
        verify(receiptRepo, never()).processUpdateReceiptDates(any(), any(), any());
    }

    @Test
    void usedCatalogAndFreshMasterMustHaveMatchingDatesBeforeAddingStock() {
        LotCatalog catalog = catalog();
        catalog.setManufacturedAt(manufacture);
        catalog.setExpiredAt(expiry);
        usedCatalog(catalog, 70L);
        LotMasterDTO master = LotMasterDTO.builder().id(70L).lotCatalogId(50L).lotBindingId(60L).companyId(137L)
                .quantity(BigDecimal.TEN).available(BigDecimal.TEN).manufacturedAt(manufacture)
                .expiredDate(expiry.plusSeconds(86400)).build();
        when(receiptRepo.findReceiptMasters(context, Set.of(70L))).thenReturn(List.of(master));

        assertThatThrownBy(() -> resolve(line())).isInstanceOfSatisfying(BusinessException.class,
                failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.lot_master_expiry_dates_mismatch.getCode()));

        verify(locks).acquireItemLocksUntilTransactionCompletion(
                List.of(RedisLockService.LockKeyBuilder.lot(137L, 70L)));
        InOrder order = inOrder(locks, receiptRepo);
        order.verify(locks).acquireItemLocksUntilTransactionCompletion(
                List.of(RedisLockService.LockKeyBuilder.lotCatalog(137L, 50L)));
        order.verify(receiptRepo).findReceiptCatalogs(context, Set.of(50L));
        order.verify(locks).acquireItemLocksUntilTransactionCompletion(
                List.of(RedisLockService.LockKeyBuilder.lot(137L, 70L)));
        order.verify(receiptRepo).findReceiptMasters(context, Set.of(70L));
        assertThat(master.getQuantity()).isEqualByComparingTo(BigDecimal.TEN);
        assertThat(master.getAvailable()).isEqualByComparingTo(BigDecimal.TEN);
        verify(receiptRepo, never()).processUpdateReceiptDates(any(), any(), any());
    }

    private void usedCatalog(LotCatalog catalog, Long lotId) {
        LotBinding binding = LotBinding.builder().id(60L).companyId(137L).lotCatalogId(50L)
                .itemId(10L).siteId(20L).warehouseId(30L).bindingLevel("WAREHOUSE")
                .status(1).state("ACTIVE").build();
        when(receiptRepo.findReceiptCatalogs(context, Set.of(50L)))
                .thenReturn(List.of(new ReceiptCatalog(catalog, binding, lotId)));
    }

    @Test
    void repeatedCatalogFillsOnceAndFailureOnLaterLineNeverWritesEarly() {
        catalog();
        InvTransactionDTO first = line();
        InvTransactionDTO second = line();
        second.setId(12L);
        InvHeaderDTO header = InvHeaderDTO.builder().id(100L).transDate(now).build();
        ReceiptBatch batch = service.prepare(context, header, List.of(first, second));
        LotMasterDTO movement = LotMasterDTO.builder().itemId(10L).siteId(20L).warehouseId(30L).unit("EA")
                .quantity(BigDecimal.ONE).available(BigDecimal.ONE).unitCost(BigDecimal.TEN).build();
        clearInvocations(receiptRepo, locks);

        service.resolve(context, header, first, LotMasterDTO.copy(movement), batch);
        service.resolve(context, header, second, LotMasterDTO.copy(movement), batch);
        assertThat(batch.catalogUpdates()).hasSize(1);
        assertThat(batch.bindings()).hasSize(1);
        assertThat(batch.masters()).hasSize(1);
        second.setExpiredAt(expiry.plusSeconds(86400));

        assertThatThrownBy(() -> service.resolve(context, header, second, LotMasterDTO.copy(movement), batch))
                .isInstanceOf(BusinessException.class);

        verifyNoInteractions(receiptRepo, locks);
    }

}
