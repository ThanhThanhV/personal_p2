package com.xdp.inv.service;

import com.xdp.inv.dto.response.ItemTransactionResponseDTO;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.wms.operation.service.query.WmsPutAwayProgressService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InvTransactionServiceEnrichmentTest {

    @Test
    void resolvesSourceAndDestinationNamesWithOneBatchCallPerReferenceType() {
        SiteClient siteClient = mock(SiteClient.class);
        WarehouseClient warehouseClient = mock(WarehouseClient.class);
        WarehouseLocationService locationService = mock(WarehouseLocationService.class);
        InvTransactionService service = service(siteClient, warehouseClient, locationService);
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

        when(siteClient.getMapByCodes(context, Set.of("SITE-A", "SITE-B"))).thenReturn(Map.of(
                "SITE-A", SiteDTO.builder().code("SITE-A").name("Nha may A").build(),
                "SITE-B", SiteDTO.builder().code("SITE-B").name("Nha may B").build()));
        when(warehouseClient.getMapByCodes(context, Set.of("WH-A", "WH-B"))).thenReturn(Map.of(
                "WH-A", WarehouseDTO.builder().code("WH-A").name("Kho A").build(),
                "WH-B", WarehouseDTO.builder().code("WH-B").name("Kho B").build()));
        when(locationService.getByCodes(context, Set.of("LOC-A", "LOC-B"))).thenReturn(Map.of(
                "LOC-A", WarehouseLocationDTO.builder().code("LOC-A").name("Vi tri A").build(),
                "LOC-B", WarehouseLocationDTO.builder().code("LOC-B").name("Vi tri B").build()));

        ReflectionTestUtils.invokeMethod(service, "enrichItemTransactionResponseDTOs", context, List.of(first, second));

        assertThat(first.getSiteName()).isEqualTo("Nha may A");
        assertThat(first.getToSiteName()).isEqualTo("Nha may B");
        assertThat(first.getWarehouseName()).isEqualTo("Kho A");
        assertThat(first.getToWarehouseName()).isEqualTo("Kho B");
        assertThat(first.getLocationName()).isEqualTo("Vi tri A");
        assertThat(first.getToLocationName()).isEqualTo("Vi tri B");
        assertThat(second.getToLocationName()).isEqualTo("Vi tri B");
        verify(siteClient).getMapByCodes(context, Set.of("SITE-A", "SITE-B"));
        verify(warehouseClient).getMapByCodes(context, Set.of("WH-A", "WH-B"));
        verify(locationService).getByCodes(context, Set.of("LOC-A", "LOC-B"));
    }

    @Test
    void skipsReferenceCallsWhenCodesAreEmpty() {
        SiteClient siteClient = mock(SiteClient.class);
        WarehouseClient warehouseClient = mock(WarehouseClient.class);
        WarehouseLocationService locationService = mock(WarehouseLocationService.class);
        InvTransactionService service = service(siteClient, warehouseClient, locationService);
        RequestContext context = RequestContext.of(1L, "tester");

        ReflectionTestUtils.invokeMethod(
                service,
                "enrichItemTransactionResponseDTOs",
                context,
                List.of(ItemTransactionResponseDTO.builder().build())
        );

        verifyNoInteractions(siteClient, warehouseClient, locationService);
    }

    private InvTransactionService service(
            SiteClient siteClient,
            WarehouseClient warehouseClient,
            WarehouseLocationService locationService) {
        InvTransactionService service = new InvTransactionService(
                mock(WmsPutAwayProgressService.class), mock(InvHeaderRepo.class),
                mock(ReceiptExpiryService.class));
        ReflectionTestUtils.setField(service, "siteClient", siteClient);
        ReflectionTestUtils.setField(service, "warehouseClient", warehouseClient);
        ReflectionTestUtils.setField(service, "warehouseLocationService", locationService);
        return service;
    }
}
