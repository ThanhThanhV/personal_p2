package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.integration.MasterDataService;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.PackagingResolverService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TransferV2PendingAvailabilityTest {
    @ParameterizedTest
    @CsvSource({"false,25,false", "true,25,false", "false,20,true", "true,20,true"})
    void saveUsesRemainingLotAfterOtherDocuments(boolean managed, String quantity, boolean allowed) {
        Fixture f = new Fixture(managed);
        Map<Long, List<InfoMessageDTO>> errors = f.process(List.of(f.line(-1L, quantity)));
        if (allowed) {
            assertThat(errors).isEmpty();
            assertThat(f.refs.getLotTransactionDTOMap()).hasSize(2);
        } else {
            assertThat(errors.get(-1L)).extracting(InfoMessageDTO::getField).contains("quantity");
            assertThat(f.refs.getInvTransactionDTOMap()).isEmpty();
            assertThat(f.refs.getLotTransactionDTOMap()).isEmpty();
        }
        verify(f.pending).sumPendingQuantities(1L, Set.of(101L), 500L);
    }

    @Test
    void autoAllocationSkipsCommittedLotAndUsesAnotherLot() {
        Fixture f = new Fixture(false);
        LotMaster other = LotMaster.builder().id(102L).code("LOT-2")
                .itemId(100L).siteId(10L).warehouseId(110L).unit("EA")
                .available(new BigDecimal("10")).unitCost(BigDecimal.ONE).status(1).build();
        when(f.lots.findAvailableLotsForTransferV2(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(f.lot, other));
        assertThat(f.process(List.of(f.line(-1L, "25")))).isEmpty();
        assertThat(f.refs.getLotTransactionDTOMap().values())
                .filteredOn(row -> "source".equals(row.getRefType()))
                .extracting(LotTransactionDTO::getQuantity)
                .containsExactlyInAnyOrder(new BigDecimal("20"), new BigDecimal("5"));
    }

    @ParameterizedTest
    @CsvSource({"false", "true"})
    void multipleRowsSharePendingSnapshotAndCannotOverAllocate(boolean managed) {
        Fixture f = new Fixture(managed);
        assertThat(f.process(List.of(f.line(-1L, "12"), f.line(-2L, "12")))).containsKey(-2L);
        verify(f.pending, times(1)).sumPendingQuantities(1L, Set.of(101L), 500L);
        assertThat(f.refs.getLotTransactionDTOMap()).hasSize(2);
    }

    static class Fixture {
        final LotMasterRepo lots = mock(LotMasterRepo.class);
        final LotTransactionRepo pending = mock(LotTransactionRepo.class);
        final RefTransactionResponse refs = new RefTransactionResponse();
        final LotMaster lot = LotMaster.builder().id(101L).code("LOT-1")
                .itemId(100L).siteId(10L).warehouseId(110L).unit("EA")
                .available(new BigDecimal("50")).unitCost(BigDecimal.ONE).status(1).build();
        final TransferV2TransactionBusiness business;
        final boolean managed;

        Fixture(boolean managed) {
            this.managed = managed;
            ItemRepo items = mock(ItemRepo.class);
            ItemWarehouseService stocks = mock(ItemWarehouseService.class);
            business = new TransferV2TransactionBusiness(items, lots,
                    mock(PackagingResolverService.class), mock(MasterDataService.class), stocks, pending);
            when(items.findByCompanyIdAndId(1L, 100L)).thenReturn(Optional.of(Item.builder()
                    .id(100L).lotManaged(managed).build()));
            when(lots.getById(1L, 101L)).thenReturn(Optional.of(lot));
            when(lots.findAvailableLotsForTransferV2(any(), any(), any(), any(), any(), any(), any()))
                    .thenReturn(List.of(lot));
            when(pending.sumPendingQuantities(anyLong(), anySet(), anyLong()))
                    .thenReturn(Collections.singletonList(new Object[]{101L, new BigDecimal("30")}));
            when(stocks.buildItemWarehouseKey("EA", 100L, 10L, 110L, null)).thenReturn("SOURCE");
            refs.setItemDTOMap(Map.of("ITEM-1", ItemDTO.builder().id(100L).code("ITEM-1")
                    .unit("EA").stock(true).lotManaged(managed).pricingMethod("FIFO").build()));
            refs.setSiteDTOMap(Map.of("SITE-1", SiteDTO.builder().id(10L).code("SITE-1")
                    .isLocation(false).build()));
            refs.setWarehouseDTOMap(Map.of(
                    "WH-1", WarehouseDTO.builder().id(110L).code("WH-1").siteId(10L).siteCode("SITE-1").build(),
                    "WH-2", WarehouseDTO.builder().id(120L).code("WH-2").siteId(10L).siteCode("SITE-1").build()));
            refs.getItemWarehouseDTOMap().put("SOURCE", ItemWarehouseDTO.builder().itemId(100L)
                    .siteId(10L).warehouseId(110L).unit("EA").available(new BigDecimal("130")).build());
        }

        InvTransactionDTO line(long checkId, String quantity) {
            return InvTransactionDTO.builder().checkId(checkId).itemId(100L).itemCode("ITEM-1")
                    .siteId(10L).siteCode("SITE-1").warehouseId(110L).warehouseCode("WH-1")
                    .toSiteId(10L).toSiteCode("SITE-1").toWarehouseId(120L).toWarehouseCode("WH-2")
                    .lotId(managed ? 101L : null).unit("EA").quantity(new BigDecimal(quantity)).build();
        }

        Map<Long, List<InfoMessageDTO>> process(List<InvTransactionDTO> lines) {
            Map<Long, List<InfoMessageDTO>> errors = new HashMap<>();
            business.processBusiness(RequestContext.of(1L, "test"),
                    InvHeader.builder().id(500L).transaction("TRANSFER").transCode("INV-21").build(),
                    TransactionRequest.<InvTransactionDTO>builder().type("TRANSFER")
                            .transactions(lines).showError(true).build(), refs, errors);
            return errors;
        }
    }
}
