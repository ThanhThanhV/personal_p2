package com.xdp.inv.service;

import com.xdp.inv.dto.response.EligibleLotCatalogResponse;
import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotBindingRepo;
import com.xdp.inv.repository.LotCatalogRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ManualLotReceiptResolverTest {

    @Mock LotCatalogRepo catalogRepo;
    @Mock LotBindingRepo bindingRepo;
    @Mock LotMasterRepo lotMasterRepo;

    ManualLotReceiptResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new ManualLotReceiptResolver(catalogRepo, bindingRepo, lotMasterRepo);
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
        when(catalogRepo.findByCompanyIdAndId(1L, 50L)).thenReturn(Optional.of(catalog));
        when(catalogRepo.findEligible(1L, 10L, 20L, 30L, 40L, transactionTime)).thenReturn(List.of(
                new EligibleLotCatalogResponse(50L, "LOT-SEP", null, catalog.getValidFrom(), catalog.getValidTo(),
                        "MATCHED", 70L, "WAREHOUSE")));
        when(bindingRepo.findExactActive(
                1L, 50L, 10L, 20L, 30L, 40L, "LOCATION")).thenReturn(Optional.of(binding));
        when(lotMasterRepo.findByCompanyIdAndLotBindingId(1L, 60L)).thenReturn(Optional.of(existing));
        InvTransactionDTO transaction = InvTransactionDTO.builder().id(80L).itemId(10L).siteId(20L)
                .warehouseId(30L).locationId(40L)
                .useManualLot(true).selectedLotCatalogId(50L).build();
        LotMasterDTO receipt = baseLot().quantity(new BigDecimal("20")).available(new BigDecimal("20"))
                .unitCost(new BigDecimal("20")).totalAmount(new BigDecimal("400")).build();

        var result = resolver.resolve(RequestContext.of(1L, "tester"),
                InvHeaderDTO.builder().id(90L).transDate(transactionTime).build(),
                transaction, receipt, new HashMap<>(), new HashMap<>());

        assertThat(result.master().getId()).isEqualTo(70L);
        assertThat(result.master().getQuantity()).isEqualByComparingTo("120");
        assertThat(result.master().getAvailable()).isEqualByComparingTo("120");
        assertThat(transaction.getLotId()).isEqualTo(70L);
        assertThat(transaction.getLotCode()).isEqualTo("LOT-SEP");
        assertThat(result.movement().getAvailable()).isEqualByComparingTo("20");
    }

    @Test
    void twoReceiptLinesKeepNewMasterAsInsertAndShareOnePendingBinding() {
        Instant time = Instant.parse("2026-09-15T08:00:00Z");
        LotCatalog catalog = LotCatalog.builder().id(50L).companyId(1L).code("LOT-SEP")
                .validFrom(time.minusSeconds(60)).validTo(time.plusSeconds(60)).status(1).build();
        when(catalogRepo.findByCompanyIdAndId(1L, 50L)).thenReturn(Optional.of(catalog));
        when(catalogRepo.findEligible(1L, 10L, 20L, 30L, null, time)).thenReturn(List.of(
                new EligibleLotCatalogResponse(50L, "LOT-SEP", null, catalog.getValidFrom(),
                        catalog.getValidTo(), "UNUSED", null, "WAREHOUSE")));
        when(bindingRepo.findExactActive(1L, 50L, 10L, 20L, 30L, null, "WAREHOUSE"))
                .thenReturn(Optional.empty());
        when(lotMasterRepo.findByCompanyIdAndLotBindingId(eq(1L), any())).thenReturn(Optional.empty());
        var masters = new HashMap<Long, LotMasterDTO>();
        var bindings = new HashMap<Long, ManualLotReceiptResolver.PendingBinding>();
        var context = RequestContext.of(1L, "tester");
        var header = InvHeaderDTO.builder().id(90L).transDate(time).build();
        for (long id : List.of(80L, 81L)) {
            var transaction = InvTransactionDTO.builder().id(id).itemId(10L).siteId(20L)
                    .warehouseId(30L).useManualLot(true).selectedLotCatalogId(50L).build();
            resolver.resolve(context, header, transaction,
                    baseLot().quantity(new BigDecimal("20")).available(new BigDecimal("20"))
                            .unitCost(new BigDecimal("10")).totalAmount(new BigDecimal("200")).build(),
                    masters, bindings);
        }
        assertThat(bindings).hasSize(1);
        assertThat(bindings.get(50L).insert()).isTrue();
        assertThat(masters).hasSize(1);
        var master = masters.values().iterator().next();
        assertThat(master.isNew()).isTrue();
        assertThat(master.getQuantity()).isEqualByComparingTo("40");
        assertThat(master.getAvailable()).isEqualByComparingTo("40");
        assertThat(master.getTotalAmount()).isEqualByComparingTo("400");
        verify(bindingRepo, org.mockito.Mockito.never()).save(any());
        verify(bindingRepo, org.mockito.Mockito.times(1))
                .findExactActive(1L, 50L, 10L, 20L, 30L, null, "WAREHOUSE");
    }

    private static LotMasterDTO.LotMasterDTOBuilder<?, ?> baseLot() {
        return LotMasterDTO.builder()
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .unit("EA");
    }
}
