package com.xdp.inv.service;

import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.dto.response.ItemTransactionResponseDTO;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.service.external.PoItemUsageClient;
import com.xdp.inv.wms.operation.service.query.WmsPutAwayProgressService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class InvTransactionServiceEnrichmentTest {

    @Test
    void returnsPersistedPickingExecutionInGiDetailUsingExistingSnapshotBatch() {
        InvTransactionService service = service(
                mock(SiteService.class), mock(WarehouseService.class), mock(WarehouseLocationService.class));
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
        SiteService siteService = mock(SiteService.class);
        WarehouseService warehouseService = mock(WarehouseService.class);
        WarehouseLocationService locationService = mock(WarehouseLocationService.class);
        InvTransactionService service = service(siteService, warehouseService, locationService);
        RequestContext context = RequestContext.of(1L, "tester");
        ItemTransactionResponseDTO first = ItemTransactionResponseDTO.builder()
                .siteCode("SITE-A").toSiteCode("SITE-B")
                .warehouseCode("WH-A").toWarehouseCode("WH-B")
                .locationCode("LOC-A").toLocationCode("LOC-B")
                .build();
        ItemTransactionResponseDTO second = ItemTransactionResponseDTO.builder()
                .siteCode("SITE-A").toSiteCode("SITE-B")
                .warehouseCode("WH-A").toWarehouseCode("WH-B")
                .locationCode("LOC-A").toLocationCode("LOC-B")
                .build();

        when(siteService.findMapByCodes(context, Set.of("SITE-A", "SITE-B"))).thenReturn(Map.of(
                "SITE-A", SiteDTO.builder().code("SITE-A").name("Nha may A").build(),
                "SITE-B", SiteDTO.builder().code("SITE-B").name("Nha may B").build()));
        when(warehouseService.findMapByCodes(context, Set.of("WH-A", "WH-B"))).thenReturn(Map.of(
                "WH-A", WarehouseDTO.builder().code("WH-A").name("Kho A").build(),
                "WH-B", WarehouseDTO.builder().code("WH-B").name("Kho B").build()));
        when(locationService.findMapByCodes(context, Set.of("LOC-A", "LOC-B"))).thenReturn(Map.of(
                "LOC-A", WarehouseLocationDTO.builder().code("LOC-A").name("Vi tri A").build(),
                "LOC-B", WarehouseLocationDTO.builder().code("LOC-B").name("Vi tri B").build()));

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
        verify(siteService).findMapByCodes(context, Set.of("SITE-A", "SITE-B"));
        verify(warehouseService).findMapByCodes(context, Set.of("WH-A", "WH-B"));
        verify(locationService).findMapByCodes(context, Set.of("LOC-A", "LOC-B"));
        verifyNoMoreInteractions(siteService, warehouseService, locationService);
    }

    @Test
    void skipsReferenceCallsWhenCodesAreEmpty() {
        SiteService siteService = mock(SiteService.class);
        WarehouseService warehouseService = mock(WarehouseService.class);
        WarehouseLocationService locationService = mock(WarehouseLocationService.class);
        InvTransactionService service = service(siteService, warehouseService, locationService);
        RequestContext context = RequestContext.of(1L, "tester");

        ReflectionTestUtils.invokeMethod(
                service,
                "enrichItemTransactionResponseDTOs",
                context,
                List.of(ItemTransactionResponseDTO.builder().build())
        );

        verifyNoInteractions(siteService, warehouseService, locationService);
    }

    private InvTransactionService service(
            SiteService siteService,
            WarehouseService warehouseService,
            WarehouseLocationService locationService
    ) {
        InvTransactionService service = new InvTransactionService(
                mock(WmsPutAwayProgressService.class), mock(InvHeaderRepo.class),
                mock(ReceiptExpiryService.class), mock(PoItemUsageClient.class),
                mock(InvHeaderWriter.class), mock(TransactionTemplate.class));
        ReflectionTestUtils.setField(service, "siteService", siteService);
        ReflectionTestUtils.setField(service, "warehouseService", warehouseService);
        ReflectionTestUtils.setField(service, "warehouseLocationService", locationService);
        ReflectionTestUtils.setField(service, "unitSharedService", mock(UnitSharedService.class));
        return service;
    }
}
