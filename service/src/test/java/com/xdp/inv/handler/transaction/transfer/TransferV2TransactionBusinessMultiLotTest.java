package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.integration.MasterDataService;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.PackagingResolverService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

class TransferV2TransactionBusinessMultiLotTest {

    private static final RequestContext CONTEXT = RequestContext.of(1L, "test");

    @ParameterizedTest
    @CsvSource({"LOT,ID", "MANUAL_SPECIFIC_COST,CODE", "FIFO,ID", "FEFO,CODE", "LIFO,ID",
            "FIFO,NONE", "FEFO,NONE", "LIFO,NONE", "LOT,NONE", "MANUAL_SPECIFIC_COST,NONE"})
    void managedItemRequiresSelectedLotRegardlessOfPricingMethod(String pricingMethod, String selection) {
        ItemRepo itemRepo = mock(ItemRepo.class);
        LotMasterRepo lotRepo = mock(LotMasterRepo.class);
        PackagingResolverService packaging = mock(PackagingResolverService.class);
        ItemWarehouseService warehouseService = mock(ItemWarehouseService.class);
        TransferV2TransactionBusiness business = new TransferV2TransactionBusiness(
                itemRepo, lotRepo, packaging, mock(MasterDataService.class), warehouseService, mock(com.xdp.inv.repository.LotTransactionRepo.class));

        ItemDTO item = ItemDTO.builder()
                .id(100L).code("ITEM-1").name("Item 1").unit("EA")
                .stock(true).lotManaged(true).pricingMethod(pricingMethod).build();
        Item localItem = Item.builder()
                .id(100L).code("ITEM-1").unit("EA").stock(true)
                .lotManaged(true).pricingMethod(pricingMethod).companyId(1L).status(1).build();
        LotMaster selectedLot = lot(
                101L, "LOT-1", "30", "125", "2026-01-01T00:00:00Z");
        SiteDTO site = SiteDTO.builder().id(10L).code("SITE-1").isLocation(false).build();
        WarehouseDTO sourceWarehouse = WarehouseDTO.builder()
                .id(110L).code("WH-1").siteId(10L).siteCode("SITE-1").build();
        WarehouseDTO targetWarehouse = WarehouseDTO.builder()
                .id(120L).code("WH-2").siteId(10L).siteCode("SITE-1").build();

        RefTransactionResponse refs = new RefTransactionResponse();
        refs.setItemDTOMap(Map.of("ITEM-1", item));
        refs.setSiteDTOMap(Map.of("SITE-1", site));
        refs.setWarehouseDTOMap(Map.of("WH-1", sourceWarehouse, "WH-2", targetWarehouse));
        refs.getItemWarehouseDTOMap().put("SOURCE", ItemWarehouseDTO.builder()
                .itemId(100L).siteId(10L).warehouseId(110L).unit("EA")
                .available(new BigDecimal("30")).onHand(new BigDecimal("30")).build());

        when(itemRepo.findByCompanyIdAndId(1L, 100L)).thenReturn(Optional.of(localItem));
        when(lotRepo.getById(1L, 101L)).thenReturn(Optional.of(selectedLot));
        when(lotRepo.findByCompanyIdAndCode(1L, "LOT-1")).thenReturn(Optional.of(selectedLot));
        when(packaging.resolve(any(), any(), any())).thenReturn(null);
        when(warehouseService.buildItemWarehouseKey("EA", 100L, 10L, 110L, null))
                .thenReturn("SOURCE");

        InvTransactionDTO request = requestRow();
        request.setQuantity(new BigDecimal("12"));
        request.setRefId(200L);
        InvHeader transferHeader = InvHeader.builder().id(501L)
                .transaction("TRANSFER").transCode("INV-21")
                .refCode("REQ-TRANSFER-001").build();
        request.setUseManualLot(true);
        request.setSelectedLotCatalogId(999L);
        if ("ID".equals(selection)) request.setLotId(101L);
        if ("CODE".equals(selection)) request.setLotCode("LOT-1");
        TransactionRequest<InvTransactionDTO> command = TransactionRequest.<InvTransactionDTO>builder()
                .type("TRANSFER").transactions(List.of(request)).showError(true).build();
        Map<Long, List<InfoMessageDTO>> errors = new java.util.HashMap<>();
        business.processBusiness(
                CONTEXT,
                transferHeader,
                command, refs, errors);

        if ("NONE".equals(selection)) {
            assertThat(errors).containsKey(-1L);
            assertThat(errors.get(-1L)).extracting(InfoMessageDTO::getField).contains("lot");
            assertThat(refs.getInvTransactionDTOMap()).isEmpty();
            assertThat(refs.getLotTransactionDTOMap()).isEmpty();
            org.mockito.Mockito.verify(lotRepo, org.mockito.Mockito.never())
                    .findAvailableLotsForTransferV2(any(), any(), any(), any(), any(), any(), any());
            return;
        }
        assertThat(errors).isEmpty();
        assertThat(transferHeader.getRequestSourceType()).isEqualTo("WMS_REQUEST");
        assertThat(transferHeader.getRefType()).isEqualTo("REQ-TRANSFER");
        InvTransactionDTO transaction = refs.getInvTransactionDTOMap().values().iterator().next();
        assertThat(transaction.getUseManualLot()).isFalse();
        assertThat(transaction.getSelectedLotCatalogId()).isNull();
        assertThat(transaction.getLotId()).isEqualTo(101L);
        assertThat(transaction.getQuantity()).isEqualByComparingTo("12");
        assertThat(transaction.getUnitCost()).isEqualByComparingTo("125");
        assertThat(transaction.getTotalAmount()).isEqualByComparingTo("1500");

        List<LotTransactionDTO> rows = refs.getLotTransactionDTOMap().values().stream().toList();
        assertThat(rows).hasSize(2);
        assertThat(rows.stream().map(LotTransactionDTO::getRefCode).distinct()).hasSize(1);
        assertThat(rows).extracting(LotTransactionDTO::getRefType)
                .containsExactlyInAnyOrder("source", "target");
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.getRefId()).isEqualTo(200L);
            assertThat(row.getRefHeaderCode()).isEqualTo("REQ-TRANSFER-001");
            assertThat(row.getQuantity()).isEqualByComparingTo("12");
            assertThat(row.getUnitCost()).isEqualByComparingTo("125");
            assertThat(row.getTotalAmount()).isEqualByComparingTo("1500");
        });
        assertThat(rows.stream().filter(row -> "source".equals(row.getRefType())).findFirst()
                .orElseThrow().getLotId()).isEqualTo(101L);
        assertThat(rows.stream().filter(row -> "target".equals(row.getRefType())).findFirst()
                .orElseThrow().getLotId()).isZero();
    }

    @ParameterizedTest
    @CsvSource({"FIFO,false", "FIFO,true", "LOT,false", "MANUAL_SPECIFIC_COST,false"})
    void autoAllocationOfFiftyCreatesThreeAtomicSourceTargetPairs(String pricingMethod, boolean update) {
        ItemRepo itemRepo = mock(ItemRepo.class);
        LotMasterRepo lotRepo = mock(LotMasterRepo.class);
        PackagingResolverService packaging = mock(PackagingResolverService.class);
        ItemWarehouseService warehouseService = mock(ItemWarehouseService.class);
        TransferV2TransactionBusiness business = new TransferV2TransactionBusiness(
                itemRepo, lotRepo, packaging, mock(MasterDataService.class), warehouseService, mock(com.xdp.inv.repository.LotTransactionRepo.class));

        ItemDTO item = ItemDTO.builder()
                .id(100L).code("ITEM-1").name("Item 1").unit("EA")
                .stock(true).lotManaged(false).pricingMethod(pricingMethod).build();
        Item localItem = Item.builder()
                .id(100L).code("ITEM-1").unit("EA").stock(true)
                .lotManaged(false).pricingMethod(pricingMethod).companyId(1L).status(1).build();
        List<LotMaster> lots = List.of(
                lot(99L, "LOT-ZERO", "0", "999", "2025-11-01T00:00:00Z"),
                lot(100L, "LOT-HELD", "10", "999", "2025-12-01T00:00:00Z"),
                lot(101L, "LOT-1", "10", "100", "2026-01-01T00:00:00Z"),
                lot(102L, "LOT-2", "15", "200", "2026-02-01T00:00:00Z"),
                lot(103L, "LOT-3", "30", "300", "2026-03-01T00:00:00Z")
        );
        SiteDTO site = SiteDTO.builder().id(10L).code("SITE-1").isLocation(false).build();
        WarehouseDTO sourceWarehouse = WarehouseDTO.builder()
                .id(110L).code("WH-1").siteId(10L).siteCode("SITE-1").build();
        WarehouseDTO targetWarehouse = WarehouseDTO.builder()
                .id(120L).code("WH-2").siteId(10L).siteCode("SITE-1").build();

        RefTransactionResponse refs = new RefTransactionResponse();
        refs.setItemDTOMap(Map.of("ITEM-1", item));
        refs.setSiteDTOMap(Map.of("SITE-1", site));
        refs.setWarehouseDTOMap(Map.of("WH-1", sourceWarehouse, "WH-2", targetWarehouse));
        refs.getItemWarehouseDTOMap().put("SOURCE", ItemWarehouseDTO.builder()
                .itemId(100L).siteId(10L).warehouseId(110L).unit("EA")
                .available(new BigDecimal("50")).onHand(new BigDecimal("50")).build());

        refs.getTransferPendingQuantityByLot().put(100L, BigDecimal.TEN);
        when(itemRepo.findByCompanyIdAndId(1L, 100L)).thenReturn(Optional.of(localItem));
        when(lotRepo.findAvailableLotsForTransferV2(
                1L, 100L, "EA", 10L, 110L, null, 1)).thenReturn(lots);
        when(packaging.resolve(any(), any(), any())).thenReturn(null);
        when(warehouseService.buildItemWarehouseKey("EA", 100L, 10L, 110L, null))
                .thenReturn("SOURCE");

        InvTransactionDTO request = requestRow();
        request.setUseManualLot(true);
        if (update) {
            request.setId(700L);
            request.setSelectedLotCatalogId(999L);
            refs.getInvTransactionDTOMap().put(700L, InvTransactionDTO.builder()
                    .id(700L).itemId(100L).pricingMethod(pricingMethod)
                    .useManualLot(true).selectedLotCatalogId(999L).build());
        }
        TransactionRequest<InvTransactionDTO> command = TransactionRequest.<InvTransactionDTO>builder()
                .type("TRANSFER").transactions(List.of(request)).showError(true).build();
        Map<Long, List<InfoMessageDTO>> errors = new java.util.HashMap<>();
        business.processBusiness(
                CONTEXT,
                InvHeader.builder().id(500L).transaction("TRANSFER").transCode("INV-21").build(),
                command, refs, errors);

        assertThat(errors).isEmpty();
        assertThat(refs.getInvTransactionDTOMap()).hasSize(1);
        InvTransactionDTO transaction = refs.getInvTransactionDTOMap().values().iterator().next();
        assertThat(transaction.getQuantity()).isEqualByComparingTo("50");
        assertThat(transaction.getTotalAmount()).isEqualByComparingTo("11500");
        assertThat(transaction.getUnitCost()).isEqualByComparingTo("230");
        assertThat(transaction.getLotId()).isNull();
        assertThat(transaction.getUseManualLot()).isFalse();
        assertThat(transaction.getSelectedLotCatalogId()).isNull();
        assertThat(transaction.getDebit()).isNull();
        assertThat(transaction.getCredit()).isNull();
        assertThat(refs.getInvAccountingDTOs()).isEmpty();

        List<LotTransactionDTO> lotRows = refs.getLotTransactionDTOMap().values().stream().toList();
        assertThat(lotRows).hasSize(6);
        assertThat(lotRows.stream().map(LotTransactionDTO::getRefCode).distinct()).hasSize(3);
        assertThat(lotRows.stream().filter(row -> "source".equals(row.getRefType())).toList())
                .extracting(LotTransactionDTO::getQuantity)
                .containsExactlyInAnyOrder(
                        new BigDecimal("10"), new BigDecimal("15"), new BigDecimal("25"));
        assertThat(lotRows.stream().filter(row -> "target".equals(row.getRefType())).toList())
                .allSatisfy(row -> assertThat(row.getLotId()).isZero());

        Map<String, List<LotTransactionDTO>> pairs = lotRows.stream()
                .collect(java.util.stream.Collectors.groupingBy(LotTransactionDTO::getRefCode));
        assertThat(pairs.values()).allSatisfy(pair -> {
            assertThat(pair).hasSize(2);
            assertThat(pair).extracting(LotTransactionDTO::getRefType)
                    .containsExactlyInAnyOrder("source", "target");
            assertThat(pair.getFirst().getQuantity())
                    .isEqualByComparingTo(pair.getLast().getQuantity());
        });
    }

    @Test
    void autoAllocationAcrossOneHundredLotsCreatesOneHundredCompletePairs() {
        ItemRepo itemRepo = mock(ItemRepo.class);
        LotMasterRepo lotRepo = mock(LotMasterRepo.class);
        PackagingResolverService packaging = mock(PackagingResolverService.class);
        ItemWarehouseService warehouseService = mock(ItemWarehouseService.class);
        TransferV2TransactionBusiness business = new TransferV2TransactionBusiness(
                itemRepo, lotRepo, packaging, mock(MasterDataService.class), warehouseService, mock(com.xdp.inv.repository.LotTransactionRepo.class));

        ItemDTO item = ItemDTO.builder()
                .id(100L).code("ITEM-1").name("Item 1").unit("EA")
                .stock(true).lotManaged(false).pricingMethod("FIFO").build();
        Item localItem = Item.builder()
                .id(100L).code("ITEM-1").unit("EA").stock(true)
                .lotManaged(false).pricingMethod("FIFO").companyId(1L).status(1).build();
        List<LotMaster> lots = IntStream.rangeClosed(1, 100)
                .mapToObj(index -> lot(
                        1_000L + index, "LOT-" + index, "1", "10",
                        "2026-01-01T00:00:00Z"))
                .toList();
        SiteDTO site = SiteDTO.builder().id(10L).code("SITE-1").isLocation(false).build();
        WarehouseDTO sourceWarehouse = WarehouseDTO.builder()
                .id(110L).code("WH-1").siteId(10L).siteCode("SITE-1").build();
        WarehouseDTO targetWarehouse = WarehouseDTO.builder()
                .id(120L).code("WH-2").siteId(10L).siteCode("SITE-1").build();

        RefTransactionResponse refs = new RefTransactionResponse();
        refs.setItemDTOMap(Map.of("ITEM-1", item));
        refs.setSiteDTOMap(Map.of("SITE-1", site));
        refs.setWarehouseDTOMap(Map.of("WH-1", sourceWarehouse, "WH-2", targetWarehouse));
        refs.getItemWarehouseDTOMap().put("SOURCE", ItemWarehouseDTO.builder()
                .itemId(100L).siteId(10L).warehouseId(110L).unit("EA")
                .available(new BigDecimal("100")).onHand(new BigDecimal("100")).build());

        when(itemRepo.findByCompanyIdAndId(1L, 100L)).thenReturn(Optional.of(localItem));
        when(lotRepo.findAvailableLotsForTransferV2(
                1L, 100L, "EA", 10L, 110L, null, 1)).thenReturn(lots);
        when(packaging.resolve(any(), any(), any())).thenReturn(null);
        when(warehouseService.buildItemWarehouseKey("EA", 100L, 10L, 110L, null))
                .thenReturn("SOURCE");

        InvTransactionDTO request = requestRow();
        request.setQuantity(new BigDecimal("100"));
        TransactionRequest<InvTransactionDTO> command = TransactionRequest.<InvTransactionDTO>builder()
                .type("TRANSFER").transactions(List.of(request)).showError(true).build();
        Map<Long, List<InfoMessageDTO>> errors = new java.util.HashMap<>();
        business.processBusiness(
                CONTEXT,
                InvHeader.builder().id(502L).transaction("TRANSFER").transCode("INV-21").build(),
                command, refs, errors);

        assertThat(errors).isEmpty();
        List<LotTransactionDTO> rows = refs.getLotTransactionDTOMap().values().stream().toList();
        assertThat(rows).hasSize(200);
        Map<String, List<LotTransactionDTO>> pairs = rows.stream()
                .collect(java.util.stream.Collectors.groupingBy(LotTransactionDTO::getRefCode));
        assertThat(pairs).hasSize(100);
        assertThat(pairs.values()).allSatisfy(pair -> {
            assertThat(pair).hasSize(2);
            assertThat(pair).extracting(LotTransactionDTO::getRefType)
                    .containsExactlyInAnyOrder("source", "target");
            assertThat(pair.getFirst().getQuantity()).isEqualByComparingTo("1");
            assertThat(pair.getLast().getQuantity()).isEqualByComparingTo("1");
        });
        assertThat(rows.stream().filter(row -> "source".equals(row.getRefType())))
                .hasSize(100);
        assertThat(rows.stream().filter(row -> "target".equals(row.getRefType())))
                .hasSize(100)
                .allSatisfy(row -> assertThat(row.getLotId()).isZero());
    }

    private static InvTransactionDTO requestRow() {
        return InvTransactionDTO.builder()
                .checkId(-1L).itemId(100L).itemCode("ITEM-1")
                .siteId(10L).siteCode("SITE-1")
                .warehouseId(110L).warehouseCode("WH-1")
                .toSiteId(10L).toSiteCode("SITE-1")
                .toWarehouseId(120L).toWarehouseCode("WH-2")
                .unit("EA").quantity(new BigDecimal("50"))
                .build();
    }

    private static LotMaster lot(
            Long id, String code, String available, String cost, String receiverDate
    ) {
        return LotMaster.builder()
                .id(id).code(code).itemId(100L).siteId(10L).warehouseId(110L)
                .unit("EA").available(new BigDecimal(available)).unitCost(new BigDecimal(cost))
                .receiverDate(Instant.parse(receiverDate)).status(1).build();
    }
}
