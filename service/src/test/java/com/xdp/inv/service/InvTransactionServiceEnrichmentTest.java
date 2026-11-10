package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;

import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.dto.response.ItemTransactionResponseDTO;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.service.external.PoItemUsageClient;
import com.xdp.inv.wms.operation.service.query.WmsPutAwayProgressService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class InvTransactionServiceEnrichmentTest {

    @Test
    void itemLabelsAndSerialPoliciesComeFromMdWhileTransactionSnapshotWins() {
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        RequestContext context = RequestContext.of(137L, "tester");
        ItemTransactionResponseDTO row = ItemTransactionResponseDTO.builder().itemId(10L)
                .itemPricingMethod("FIFO").unit("BOX").build();
        when(catalog.itemsWithExchangesByIds(context, Set.of(10L))).thenReturn(Map.of(10L,
                ItemDTO.builder().id(10L).code("MD-ITEM").name("MD name").unit("EA")
                        .pricingMethod("STANDARD").lotManaged(true).serialRequired(true).serialSupplierRequired(true).build()));
        doCallRealMethod().when(catalog).enrichCatalogRows(any(), any(), any());

        service(catalog).enrichItemTransactionResponseDTOs(context, List.of(row));

        assertThat(row.getItemCode()).isEqualTo("MD-ITEM");
        assertThat(row.getItemName()).isEqualTo("MD name");
        assertThat(row.getItemSerialRequired()).isTrue();
        assertThat(row.getItemSerialSupplierRequired()).isTrue();
        assertThat(row.getLotManaged()).isTrue();
        assertThat(row.getItemPricingMethod()).isEqualTo("FIFO");
        assertThat(row.getUnit()).isEqualTo("BOX");
        verify(catalog).itemsWithExchangesByIds(context, Set.of(10L));
    }

    @Test
    void returnsPersistedPickingExecutionInGiDetailUsingExistingSnapshotBatch() {
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        org.mockito.Mockito.doCallRealMethod().when(catalog).readCatalogRows(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        InvTransactionService service = service(catalog);
        InvTransactionRepo repository = mock(InvTransactionRepo.class);
        ReflectionTestUtils.setField(service, "invTransactionRepo", repository);
        RequestContext context = RequestContext.of(137L, "tester");
        InvTransaction entity = InvTransaction.builder().id(101L)
                .pickingExecutionId(30L)
                .data(Map.of("serialPolicy", Map.of("required", true)))
                .build();
        when(repository.findAllByCompanyIdAndIdIn(137L, Set.of(101L))).thenReturn(List.of(entity));
        when(repository.getInvTransactionDTOsBy(137L, Set.of(101L), Set.of(-1L)))
                .thenReturn(Stream.of(InvTransactionDTO.builder().id(101L).build()));

        Map<Long, InvTransactionDTO> result = service.getMapDTOByIds(context, Set.of(101L), Set.of());

        assertThat(result.get(101L).getPickingExecutionId()).isEqualTo(30L);
        verify(repository).findAllByCompanyIdAndIdIn(137L, Set.of(101L));
        verify(repository).getInvTransactionDTOsBy(137L, Set.of(101L), Set.of(-1L));
        verifyNoMoreInteractions(repository);
    }

    @Test
    void resolvesSourceAndDestinationNamesWithOneBatchCallPerReferenceType() {
        MdInventoryCatalog mdCatalog = mock(MdInventoryCatalog.class);
        InvTransactionService service = service(mdCatalog);
        RequestContext context = RequestContext.of(1L, "tester");
        ItemTransactionResponseDTO first = ItemTransactionResponseDTO.builder()
                .siteId(10L).toSiteId(11L)
                .warehouseId(20L).toWarehouseId(21L)
                .locationId(30L).toLocationId(31L)
                .build();
        ItemTransactionResponseDTO second = ItemTransactionResponseDTO.builder()
                .siteId(10L).toSiteId(11L)
                .warehouseId(20L).toWarehouseId(21L)
                .locationId(30L).toLocationId(31L)
                .build();

        when(mdCatalog.sitesByIds(context, Set.of(10L, 11L))).thenReturn(Map.of(
                10L, SiteDTO.builder().code("SITE-A").name("Nha may A").build(),
                11L, SiteDTO.builder().code("SITE-B").name("Nha may B").build()));
        when(mdCatalog.warehousesByIds(context, Set.of(20L, 21L))).thenReturn(Map.of(
                20L, WarehouseDTO.builder().code("WH-A").name("Kho A").build(),
                21L, WarehouseDTO.builder().code("WH-B").name("Kho B").build()));
        when(mdCatalog.locationsByIds(context, Set.of(30L, 31L))).thenReturn(Map.of(
                30L, WarehouseLocationDTO.builder().code("LOC-A").name("Vi tri A").build(),
                31L, WarehouseLocationDTO.builder().code("LOC-B").name("Vi tri B").build()));

        doCallRealMethod().when(mdCatalog).enrichCatalogRows(any(), any(), any());
        ReflectionTestUtils.invokeMethod(service, "enrichItemTransactionResponseDTOs", context, List.of(first, second));

        assertThat(first.getSiteName()).isEqualTo("Nha may A");
        assertThat(first.getToSiteName()).isEqualTo("Nha may B");
        assertThat(first.getWarehouseName()).isEqualTo("Kho A");
        assertThat(first.getToWarehouseName()).isEqualTo("Kho B");
        assertThat(first.getLocationName()).isEqualTo("Vi tri A");
        assertThat(first.getToLocationName()).isEqualTo("Vi tri B");
        assertThat(second.getSiteName()).isEqualTo("Nha may A");
        assertThat(second.getToSiteName()).isEqualTo("Nha may B");
        assertThat(second.getWarehouseName()).isEqualTo("Kho A");
        assertThat(second.getToWarehouseName()).isEqualTo("Kho B");
        assertThat(second.getLocationName()).isEqualTo("Vi tri A");
        assertThat(second.getToLocationName()).isEqualTo("Vi tri B");
        verify(mdCatalog).sitesByIds(context, Set.of(10L, 11L));
        verify(mdCatalog).warehousesByIds(context, Set.of(20L, 21L));
        verify(mdCatalog).locationsByIds(context, Set.of(30L, 31L));
        verify(mdCatalog).itemsWithExchangesByIds(context, Set.of());
        verify(mdCatalog).enrichCatalogRows(context, List.of(first, second), Map.of());
        verifyNoMoreInteractions(mdCatalog);
    }

    @Test
    void skipsReferenceCallsWhenCodesAreEmpty() {
        MdInventoryCatalog mdCatalog = mock(MdInventoryCatalog.class);
        InvTransactionService service = service(mdCatalog);
        RequestContext context = RequestContext.of(1L, "tester");

        ReflectionTestUtils.invokeMethod(
                service,
                "enrichItemTransactionResponseDTOs",
                context,
                List.of(ItemTransactionResponseDTO.builder().build())
        );

        verify(mdCatalog).itemsWithExchangesByIds(context, Set.of());
        verify(mdCatalog).enrichCatalogRows(org.mockito.ArgumentMatchers.eq(context), org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.eq(Map.of()));
        verifyNoMoreInteractions(mdCatalog);
    }

    private InvTransactionService service(
            MdInventoryCatalog mdCatalog
    ) {
        InvTransactionService service = new InvTransactionService(
                mock(WmsPutAwayProgressService.class), mock(InvHeaderRepo.class),
                mock(ReceiptExpiryService.class), mock(PoItemUsageClient.class),
                mock(InvHeaderWriter.class), mock(TransactionTemplate.class));
        ReflectionTestUtils.setField(service, "mdCatalog", mdCatalog);
        ReflectionTestUtils.setField(service, "mdCatalog", mdCatalog);
        ReflectionTestUtils.setField(service, "unitSharedService", mock(UnitSharedService.class));
        return service;
    }
}
