package com.xdp.inv.service;

import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo.ReceiptCatalog;
import com.xdp.inv.service.ManualLotReceiptResolver.ReceiptBatch;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ManualLotReceiptResolverTest {

    @Mock
    ManualLotReceiptCustomRepo receiptRepo;

    @Mock
    RedisLockService locks;

    ManualLotReceiptResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new ManualLotReceiptResolver(receiptRepo, locks);
    }

    @Test
    void existingLotAddsOnlyReceiptDeltaAndRecalculatesRemainingWeightedCost() {
        LotMasterDTO master = baseLot()
                .quantity(new BigDecimal("150"))
                .available(new BigDecimal("100"))
                .unitCost(new BigDecimal("10"))
                .totalAmount(new BigDecimal("1000"))
                .isNew(false)
                .build();
        LotMasterDTO receipt = baseLot()
                .quantity(new BigDecimal("20"))
                .available(new BigDecimal("20"))
                .unitCost(new BigDecimal("20"))
                .totalAmount(new BigDecimal("400"))
                .build();

        ManualLotReceiptResolver.mergeIntoExisting(RequestContext.of(1L, "tester"), master, receipt);

        assertThat(master.getQuantity()).isEqualByComparingTo("170");
        assertThat(master.getAvailable()).isEqualByComparingTo("120");
        assertThat(master.getTotalAmount()).isEqualByComparingTo("1400");
        assertThat(master.getUnitCost()).isCloseTo(new BigDecimal("11.66666666666666666666666666666667"),
                within(new BigDecimal("0.00000000000000000000000000000001")));
    }

    @Test
    void existingBindingRejectsAReceiptWithDifferentStorageIdentity() {
        LotMasterDTO master = baseLot().available(BigDecimal.TEN).unitCost(BigDecimal.ONE).build();
        LotMasterDTO receipt = baseLot().warehouseId(999L).available(BigDecimal.ONE).unitCost(BigDecimal.ONE).build();

        assertThatThrownBy(() -> ManualLotReceiptResolver.mergeIntoExisting(
                RequestContext.of(1L, "tester"), master, receipt))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void approvalReusesBoundLotMasterAndAddsOnlyReceiptDelta() {
        Instant transactionTime = Instant.parse("2026-09-15T08:00:00Z");
        LotCatalog catalog = LotCatalog.builder().id(50L).companyId(1L).code("LOT-SEP")
                .validFrom(transactionTime.minusSeconds(60)).validTo(transactionTime.plusSeconds(60))
                .status(1).build();
        LotBinding binding = LotBinding.builder().id(60L).companyId(1L).lotCatalogId(50L)
                .itemId(10L).siteId(20L).warehouseId(30L).locationId(40L).bindingLevel("LOCATION")
                .state("ACTIVE").status(1).build();
        LotMaster existing = LotMaster.builder().id(70L).companyId(1L).code("LOT-SEP")
                .lotCatalogId(50L).lotBindingId(60L).itemId(10L).siteId(20L).warehouseId(30L)
                .quantity(new BigDecimal("100")).available(new BigDecimal("100"))
                .unit("EA").unitCost(new BigDecimal("10")).totalAmount(new BigDecimal("1000"))
                .status(1).build();
        when(receiptRepo.findReceiptCatalogs(any(), any())).thenReturn(List.of(new ReceiptCatalog(catalog, binding, 70L)));
        when(receiptRepo.findReceiptMasters(any(), any())).thenReturn(List.of(
                MapperUtils.copy(existing, new LotMasterDTO())));
        InvTransactionDTO transaction = InvTransactionDTO.builder().id(80L).itemId(10L).siteId(20L)
                .warehouseId(30L).locationId(40L)
                .useManualLot(true).selectedLotCatalogId(50L).build();
        LotMasterDTO receipt = baseLot().quantity(new BigDecimal("20")).available(new BigDecimal("20"))
                .unitCost(new BigDecimal("20")).totalAmount(new BigDecimal("400")).build();

        RequestContext context = RequestContext.of(1L, "tester");
        InvHeaderDTO header = InvHeaderDTO.builder().id(90L).transDate(transactionTime).build();
        freezeLines(List.of(transaction), transactionTime);
        ReceiptBatch batch = resolver.prepare(context, header, List.of(transaction));
        clearInvocations(receiptRepo, locks);
        ManualLotReceiptResolver.ResolvedReceipt result = resolver.resolve(context, header, transaction, receipt, batch);

        assertThat(result.master().getId()).isEqualTo(70L);
        assertThat(result.master().getQuantity()).isEqualByComparingTo("120");
        assertThat(result.master().getAvailable()).isEqualByComparingTo("120");
        assertThat(transaction.getLotId()).isEqualTo(70L);
        assertThat(transaction.getLotCode()).isEqualTo("LOT-SEP");
        assertThat(result.movement().getAvailable()).isEqualByComparingTo("20");
        verifyNoInteractions(receiptRepo, locks);
    }

    @Test
    void twoReceiptLinesKeepNewMasterAsInsertAndShareOnePendingBinding() {
        Instant time = Instant.parse("2026-09-15T08:00:00Z");
        LotCatalog catalog = LotCatalog.builder().id(50L).companyId(1L).code("LOT-SEP")
                .validFrom(time.minusSeconds(60)).validTo(time.plusSeconds(60)).status(1).build();
        when(receiptRepo.findReceiptCatalogs(any(), any())).thenReturn(List.of(new ReceiptCatalog(catalog, null, null)));
        RequestContext context = RequestContext.of(1L, "tester");
        InvHeaderDTO header = InvHeaderDTO.builder().id(90L).transDate(time).build();
        List<InvTransactionDTO> lines = List.of(80L, 81L).stream().<InvTransactionDTO>map(id -> InvTransactionDTO.builder()
                .id(id).itemId(10L).siteId(20L).warehouseId(30L).useManualLot(true).selectedLotCatalogId(50L).build())
                .toList();
        freezeLines(lines, time);
        ReceiptBatch batch = resolver.prepare(context, header, lines);
        clearInvocations(receiptRepo, locks);
        for (InvTransactionDTO transaction : lines) {
            resolver.resolve(context, header, transaction,
                    baseLot().quantity(new BigDecimal("20")).available(new BigDecimal("20"))
                            .unitCost(new BigDecimal("10")).totalAmount(new BigDecimal("200")).build(),
                    batch);
        }
        assertThat(batch.bindings()).hasSize(1);
        assertThat(batch.bindings().getFirst().insert()).isTrue();
        assertThat(batch.masters()).hasSize(1);
        LotMasterDTO master = batch.masters().getFirst();
        assertThat(master.isNew()).isTrue();
        assertThat(master.getQuantity()).isEqualByComparingTo("40");
        assertThat(master.getAvailable()).isEqualByComparingTo("40");
        assertThat(master.getTotalAmount()).isEqualByComparingTo("400");
        verifyNoInteractions(receiptRepo, locks);
    }

    @Test
    void autoReceiptDoesNotReadOrLockManualLotData() {
        ReceiptBatch batch = resolver.prepare(RequestContext.of(1L, "tester"), new InvHeaderDTO(),
                List.of(InvTransactionDTO.builder().useManualLot(false).build()));

        assertThat(batch.bindings()).isEmpty();
        assertThat(batch.masters()).isEmpty();
        assertThat(batch.catalogUpdates()).isEmpty();
        verifyNoInteractions(receiptRepo, locks);
    }

    @Test
    void thousandLinesAcrossCatalogsReadOneBatchAndResolveWithoutIo() {
        Instant time = Instant.parse("2026-10-10T05:00:00Z");
        RequestContext context = RequestContext.of(1L, "tester");
        InvHeaderDTO header = InvHeaderDTO.builder().id(90L).transDate(time).build();
        LotCatalog first = LotCatalog.builder().id(50L).companyId(1L).code("LOT-A").status(1)
                .validFrom(time.minusSeconds(60)).validTo(time.plusSeconds(60)).build();
        LotCatalog second = LotCatalog.builder().id(51L).companyId(1L).code("LOT-B").status(1)
                .validFrom(time.minusSeconds(60)).validTo(time.plusSeconds(60)).build();
        when(receiptRepo.findReceiptCatalogs(context, Set.of(50L, 51L)))
                .thenReturn(List.of(new ReceiptCatalog(first, null, null), new ReceiptCatalog(second, null, null)));
        List<InvTransactionDTO> lines = LongStream.range(0, 1000).<InvTransactionDTO>mapToObj(id ->
                InvTransactionDTO.builder().id(1000L + id).itemId(10L).siteId(20L)
                        .warehouseId(30L).useManualLot(true).selectedLotCatalogId(50L + id % 2).build()).toList();

        freezeLines(lines, time);
        ReceiptBatch batch = resolver.prepare(context, header, lines);
        verify(receiptRepo).findReceiptCatalogs(context, Set.of(50L, 51L));
        verifyNoMoreInteractions(receiptRepo);
        verify(locks).acquireItemLocksUntilTransactionCompletion(List.of(
                RedisLockService.LockKeyBuilder.lotCatalog(1L, 50L),
                RedisLockService.LockKeyBuilder.lotCatalog(1L, 51L)));
        clearInvocations(receiptRepo, locks);

        for (InvTransactionDTO line : lines) {
            resolver.resolve(context, header, line, baseLot().quantity(BigDecimal.ONE).available(BigDecimal.ONE)
                    .unitCost(BigDecimal.TEN).totalAmount(BigDecimal.TEN).build(), batch);
        }

        assertThat(batch.bindings()).hasSize(2);
        assertThat(batch.masters()).hasSize(2).allSatisfy(master -> {
            assertThat(master.isNew()).isTrue();
            assertThat(master.getQuantity()).isEqualByComparingTo("500");
        });
        verifyNoInteractions(receiptRepo, locks);
    }

    @Test
    void catalogCannotBeSharedByDifferentPendingScopesInOneReceipt() {
        Instant time = Instant.parse("2026-10-10T05:00:00Z");
        RequestContext context = RequestContext.of(1L, "tester");
        InvHeaderDTO header = InvHeaderDTO.builder().id(90L).transDate(time).build();
        LotCatalog catalog = LotCatalog.builder().id(50L).companyId(1L).code("LOT-A").status(1)
                .validFrom(time.minusSeconds(60)).validTo(time.plusSeconds(60)).build();
        when(receiptRepo.findReceiptCatalogs(context, Set.of(50L)))
                .thenReturn(List.of(new ReceiptCatalog(catalog, null, null)));
        InvTransactionDTO first = InvTransactionDTO.builder().id(80L).itemId(10L).siteId(20L).warehouseId(30L)
                .useManualLot(true).selectedLotCatalogId(50L).build();
        InvTransactionDTO second = InvTransactionDTO.builder().id(81L).itemId(10L).siteId(20L).warehouseId(31L)
                .useManualLot(true).selectedLotCatalogId(50L).build();
        freezeLines(List.of(first, second), time);
        ReceiptBatch batch = resolver.prepare(context, header, List.of(first, second));
        resolver.resolve(context, header, first, baseLot().quantity(BigDecimal.ONE).available(BigDecimal.ONE).build(), batch);
        clearInvocations(receiptRepo, locks);

        assertThatThrownBy(() -> resolver.resolve(context, header, second,
                baseLot().warehouseId(31L).quantity(BigDecimal.ONE).available(BigDecimal.ONE).build(), batch))
                .isInstanceOf(BusinessException.class);

        verifyNoInteractions(receiptRepo, locks);
    }

    @ParameterizedTest
    @ValueSource(strings = {"WRONG_WAREHOUSE", "LOCATION_REQUIRED", "INACTIVE_BINDING", "INACTIVE_CATALOG", "WRONG_COMPANY"})
    void batchEligibilityRejectsInvalidCatalogOrBoundScopeBeforeReadingMasters(String scenario) {
        Instant time = Instant.parse("2026-10-10T05:00:00Z");
        RequestContext context = RequestContext.of(1L, "tester");
        InvHeaderDTO header = InvHeaderDTO.builder().id(90L).transDate(time).build();
        LotCatalog catalog = LotCatalog.builder().id(50L).companyId(1L).code("LOT-A").status(1)
                .validFrom(time.minusSeconds(60)).validTo(time.plusSeconds(60)).build();
        LotBinding binding = LotBinding.builder().id(60L).companyId(1L).lotCatalogId(50L)
                .itemId(10L).siteId(20L).warehouseId(30L).bindingLevel("WAREHOUSE").state("ACTIVE").status(1).build();
        switch (scenario) {
            case "WRONG_WAREHOUSE" -> binding.setWarehouseId(31L);
            case "LOCATION_REQUIRED" -> {
                binding.setBindingLevel("LOCATION");
                binding.setLocationId(40L);
            }
            case "INACTIVE_BINDING" -> binding.setState("INACTIVE");
            case "INACTIVE_CATALOG" -> catalog.setStatus(0);
            case "WRONG_COMPANY" -> catalog.setCompanyId(2L);
            default -> throw new IllegalArgumentException(scenario);
        }
        when(receiptRepo.findReceiptCatalogs(context, Set.of(50L)))
                .thenReturn(List.of(new ReceiptCatalog(catalog, binding, 70L)));
        InvTransactionDTO line = InvTransactionDTO.builder().id(80L).itemId(10L).siteId(20L).warehouseId(30L)
                .useManualLot(true).selectedLotCatalogId(50L).build();

        assertThatThrownBy(() -> resolver.prepare(context, header, List.of(line))).isInstanceOf(BusinessException.class);

        verify(receiptRepo, never()).findReceiptMasters(any(), any());
        verify(receiptRepo, never()).processUpdateReceiptDates(any(), any(), any());
    }

    private static LotMasterDTO.LotMasterDTOBuilder<?, ?> baseLot() {
        return LotMasterDTO.builder()
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .unit("EA");
    }

    private static void freezeLines(List<InvTransactionDTO> lines, Instant time) {
        for (InvTransactionDTO line : lines) {
            ReceiptExpiryPolicy.capture(line, null, ItemDTO.builder().id(line.getItemId())
                    .expiryManaged(false).expiryPolicyVersion(1L).build(), time);
            ReceiptExpiryPolicy.freeze(line);
        }
    }
}
