package com.xdp.inv.service;

import com.xdp.inv.dto.response.EligibleLotCatalogResponse;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotCatalogRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LotAssignmentPolicyServiceTest {

    @Mock ItemRepo itemRepo;
    @Mock LotCatalogRepo catalogRepo;

    LotAssignmentPolicyService service;
    RequestContext context;

    @BeforeEach
    void setUp() {
        service = new LotAssignmentPolicyService(itemRepo, catalogRepo);
        context = RequestContext.of(1L, "tester");
    }

    @Test
    void autoItemClearsClientManualSelectionWithoutChangingLotManaged() {
        when(itemRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(item(false)));
        InvTransactionDTO transaction = transaction();
        transaction.setSelectedLotCatalogId(99L);
        transaction.setSelectedLotCatalogCode("CLIENT-LOT");
        transaction.setLotId(77L);
        transaction.setLotCode("CLIENT-LOT");

        var error = service.applyDraftPolicy(context, Instant.parse("2026-09-15T03:00:00Z"), transaction);

        assertThat(error).isNull();
        assertThat(transaction.getUseManualLot()).isFalse();
        assertThat(transaction.getSelectedLotCatalogId()).isNull();
        assertThat(transaction.getSelectedLotCatalogCode()).isNull();
        assertThat(transaction.getLotId()).isNull();
        assertThat(transaction.getLotCode()).isNull();
    }

    @Test
    void manualItemRequiresCatalogSelection() {
        Item manualItem = item(true);
        when(itemRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(manualItem));

        var error = service.applyDraftPolicy(
                context, Instant.parse("2026-09-15T03:00:00Z"), transaction());

        assertThat(error).isEqualTo(ApplicationConstants.ValidationCode.lot_policy_manual_catalog_required);
        assertThat(manualItem.getLotManaged()).isTrue();
    }

    @Test
    void eligibleManualSelectionIsKeptInTransactionSnapshot() {
        Instant businessTime = Instant.parse("2026-09-15T03:00:00Z");
        when(itemRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(item(true)));
        when(catalogRepo.findEligible(1L, 10L, 30L, 40L, null, businessTime)).thenReturn(List.of(
                new EligibleLotCatalogResponse(50L, "LOT-SEP-2026", "September", businessTime,
                        businessTime.plusSeconds(3600), "UNUSED", null, null)));
        InvTransactionDTO transaction = transaction();
        transaction.setSelectedLotCatalogId(50L);

        var error = service.applyDraftPolicy(context, businessTime, transaction);

        assertThat(error).isNull();
        assertThat(transaction.getUseManualLot()).isTrue();
        assertThat(transaction.getSelectedLotCatalogId()).isEqualTo(50L);
    }

    @Test
    void importManualItemResolvesNormalizedCatalogCodeToInternalId() {
        Instant businessTime = Instant.parse("2026-09-15T03:00:00Z");
        when(itemRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(item(true)));
        when(catalogRepo.findByCompanyIdAndNormalizedCode(1L, "LOT-SEP-2026"))
                .thenReturn(Optional.of(LotCatalog.builder().id(50L).companyId(1L)
                        .code("LOT-SEP-2026").normalizedCode("LOT-SEP-2026").status(1).build()));
        when(catalogRepo.findEligible(1L, 10L, 30L, 40L, null, businessTime)).thenReturn(List.of(
                new EligibleLotCatalogResponse(50L, "LOT-SEP-2026", null, businessTime,
                        businessTime.plusSeconds(3600), "UNUSED", null, null)));
        InvTransactionDTO transaction = transaction();
        transaction.setSelectedLotCatalogCode(" lot-sep-2026 ");

        var error = service.applyImportDraftPolicy(context, businessTime, transaction);

        assertThat(error).isNull();
        assertThat(transaction.getUseManualLot()).isTrue();
        assertThat(transaction.getSelectedLotCatalogCode()).isEqualTo("LOT-SEP-2026");
        assertThat(transaction.getSelectedLotCatalogId()).isEqualTo(50L);
    }

    @Test
    void importManualItemDoesNotAcceptInternalIdWithoutCatalogCode() {
        when(itemRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(item(true)));
        InvTransactionDTO transaction = transaction();
        transaction.setSelectedLotCatalogId(50L);

        var error = service.applyImportDraftPolicy(
                context, Instant.parse("2026-09-15T03:00:00Z"), transaction);

        assertThat(error).isEqualTo(
                ApplicationConstants.ValidationCode.lot_policy_manual_catalog_required);
        assertThat(transaction.getSelectedLotCatalogId()).isNull();
    }

    @Test
    void importAutoItemIgnoresCatalogCodeAndId() {
        when(itemRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(item(false)));
        InvTransactionDTO transaction = transaction();
        transaction.setSelectedLotCatalogCode("LOT-WILL-BE-IGNORED");
        transaction.setSelectedLotCatalogId(50L);

        var error = service.applyImportDraftPolicy(
                context, Instant.parse("2026-09-15T03:00:00Z"), transaction);

        assertThat(error).isNull();
        assertThat(transaction.getUseManualLot()).isFalse();
        assertThat(transaction.getSelectedLotCatalogCode()).isNull();
        assertThat(transaction.getSelectedLotCatalogId()).isNull();
    }

    private static Item item(boolean manual) {
        return Item.builder().id(10L).useManualLot(manual).lotManaged(true)
                .status(Constants.ENTITY_ACTIVE).build();
    }

    private static InvTransactionDTO transaction() {
        return InvTransactionDTO.builder().itemId(10L).siteId(30L).warehouseId(40L).build();
    }
}
