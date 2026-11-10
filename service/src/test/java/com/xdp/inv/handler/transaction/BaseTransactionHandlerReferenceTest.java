package com.xdp.inv.handler.transaction;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.*;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class BaseTransactionHandlerReferenceTest {

    @Test
    void referenceLoadingKeepsInactiveDatabaseItemAndResolvesStorageByCodesAndIds() {
        TestHandler handler = new TestHandler();
        RequestContext context = RequestContext.of(7L, "tester");
        IdCollector collector = new IdCollector();
        collector.addItemCode("ITEM-10");
        collector.addItemId(10L);
        collector.addItemId(20L);
        collector.addWarehouseCode("WH-30");
        collector.addWarehouseId(40L);
        collector.addSiteCode("SITE-50");
        collector.addSiteId(60L);
        ItemDTO inactive = ItemDTO.builder().id(10L).code("ITEM-10").unit("EA").status(0).build();
        ItemDTO active = ItemDTO.builder().id(20L).code("ITEM-20").unit("EA").status(1).build();
        WarehouseDTO warehouse = WarehouseDTO.builder().id(30L).code("WH-30").siteId(50L).siteCode("SITE-50").status(1).build();
        WarehouseDTO warehouseById = WarehouseDTO.builder().id(40L).code("WH-40").siteId(60L).status(1).build();
        SiteDTO site = SiteDTO.builder().id(50L).code("SITE-50").status(1).build();
        SiteDTO siteById = SiteDTO.builder().id(60L).code("SITE-60").status(1).build();
        when(handler.mdCatalog.transactionItemsByCodes(context, Set.of("ITEM-10"))).thenReturn(Map.of("ITEM-10", inactive));
        when(handler.mdCatalog.transactionItemsByIds(context, Set.of(20L))).thenReturn(Map.of(20L, active));
        when(handler.mdCatalog.warehousesByCodes(context, Set.of("WH-30"))).thenReturn(Map.of("WH-30", warehouse));
        when(handler.mdCatalog.warehousesByIds(context, Set.of(40L))).thenReturn(Map.of(40L, warehouseById));
        when(handler.mdCatalog.sitesByCodes(context, Set.of("SITE-50"))).thenReturn(Map.of("SITE-50", site));
        when(handler.mdCatalog.sitesByIds(context, Set.of(60L)))
                .thenReturn(Map.of(60L, siteById));

        RefTransactionResponse response = handler.loadReferences(context, new InvHeader(), collector, Set.of());
        handler.completeStorageReferences(context, collector, response);

        assertThat(response.getItemDTOMap().get("ITEM-10").getStatus()).isZero();
        Map<Long, ItemDTO> itemsById = response.getItemDTOByIdMap();
        assertThat(itemsById).containsEntry(10L, inactive).containsEntry(20L, active);
        assertThat(response.getItemDTOByIdMap()).isSameAs(itemsById);
        assertThat(response.getWarehouseDTOByIdMap()).containsEntry(40L, warehouseById);
        assertThat(response.getSiteDTOByIdMap()).containsEntry(60L, siteById);
        verify(handler.mdCatalog).transactionItemsByCodes(context, Set.of("ITEM-10"));
        verify(handler.mdCatalog).transactionItemsByIds(context, Set.of(20L));
        verify(handler.mdCatalog).warehousesByCodes(context, Set.of("WH-30"));
        verify(handler.mdCatalog).warehousesByIds(context, Set.of(40L));
        verify(handler.mdCatalog).sitesByCodes(context, Set.of("SITE-50"));
        verify(handler.mdCatalog).sitesByIds(context, Set.of(60L));
    }

    @Test
    void idOnlyLocationKeepsServiceMapsAndResolvesWarehouseForPersistence() {
        TestHandler handler = new TestHandler();
        RequestContext context = RequestContext.of(7L, "tester");
        IdCollector collector = new IdCollector();
        collector.addItemId(20L);
        collector.addLocationId(70L);
        ItemDTO item = ItemDTO.builder().id(20L).code("ITEM-20").unit("EA").status(0).build();
        WarehouseLocationDTO location = WarehouseLocationDTO.builder().id(70L).code("LOC-70")
                .warehouseId(40L).siteId(60L).level(1).build();
        WarehouseDTO warehouse = WarehouseDTO.builder().id(40L).code("WH-40").siteId(60L).status(1).build();
        SiteDTO site = SiteDTO.builder().id(60L).code("SITE-60").status(1).build();
        when(handler.mdCatalog.transactionItemsByIds(context, Set.of(20L))).thenReturn(Map.of(20L, item));
        when(handler.mdCatalog.locationsByIds(context, Set.of(70L))).thenReturn(Map.of(70L, location));
        when(handler.mdCatalog.warehousesByIds(context, Set.of(40L, 70L))).thenReturn(Map.of(40L, warehouse));
        when(handler.mdCatalog.sitesByIds(context, Set.of(60L))).thenReturn(Map.of(60L, site));

        RefTransactionResponse response = handler.loadReferences(context, new InvHeader(), collector, Set.of());
        handler.completeStorageReferences(context, collector, response);
        assertThat(response.getItemDTOByIdMap()).containsEntry(20L, item);
        assertThat(response.getWarehouseLocationDTOByIdMap()).containsEntry(70L, location);
        assertThat(response.getWarehouseDTOByIdMap()).containsEntry(40L, warehouse);
        assertThat(response.getSiteDTOByIdMap()).containsEntry(60L, site);

        InvTransactionDTO row = InvTransactionDTO.builder().id(1L).itemId(20L).locationId(70L).build();
        response.getInvTransactionDTOMap().put(1L, row);
        ValidateUtils.normalizeStorageForPersistence(response);
        assertThat(row.getWarehouseId()).isEqualTo(40L);
        assertThat(row.getWarehouseCode()).isEqualTo("WH-40");
        assertThat(row.getLocationId()).isEqualTo(70L);
        assertThat(row.getLocationCode()).isEqualTo("LOC-70");
        verify(handler.mdCatalog).transactionItemsByIds(context, Set.of(20L));
        verify(handler.mdCatalog).locationsByIds(context, Set.of(70L));
    }

    @Test
    void seedsOnlyUnchangedActiveRowsAndLoadsThemOnceForTheWholeRequest() {
        TestHandler handler = new TestHandler();
        RequestContext context = RequestContext.of(7L, "tester");
        IdCollector collector = new IdCollector();
        collector.addRecordId(1L);
        InvHeader header = InvHeader.builder().id(100L).build();
        when(handler.invTransactionRepo.findByCompanyIdAndInvHeaderId(7L, 100L)).thenReturn(Stream.of(
                InvTransaction.builder().id(1L).itemId(20L).siteId(30L).warehouseId(40L).status(1).build(),
                InvTransaction.builder().id(2L).itemId(21L).siteId(30L).warehouseId(40L).status(1).build(),
                InvTransaction.builder().id(3L).itemId(22L).siteId(30L).warehouseId(40L).status(1).build(),
                InvTransaction.builder().id(4L).itemId(23L).siteId(30L).warehouseId(40L).status(0).build()));

        RefTransactionResponse refs = handler.loadReferences(context, header, collector, Set.of(2L));

        assertThat(refs.getItemStorageDuplicates().add(InvTransactionDTO.builder()
                .itemId(20L).siteId(30L).warehouseId(40L).build())).isTrue();
        assertThat(refs.getItemStorageDuplicates().add(InvTransactionDTO.builder()
                .itemId(21L).siteId(30L).warehouseId(40L).build())).isTrue();
        assertThat(refs.getItemStorageDuplicates().add(InvTransactionDTO.builder()
                .itemId(22L).siteId(30L).warehouseId(40L).build())).isFalse();
        assertThat(refs.getItemStorageDuplicates().add(InvTransactionDTO.builder()
                .itemId(23L).siteId(30L).warehouseId(40L).build())).isTrue();
        verify(handler.invTransactionRepo).findByCompanyIdAndInvHeaderId(7L, 100L);
        verifyNoMoreInteractions(handler.invTransactionRepo);
    }

    private static class TestHandler extends BaseTransactionHandler<InvTransactionDTO> {
        TestHandler() {
            invTransactionService = mock(InvTransactionService.class);
            invTransactionRepo = mock(InvTransactionRepo.class);
            mdCatalog = mock(MdInventoryCatalog.class);
            mdCatalog = mock(MdInventoryCatalog.class);
            configService = mock(ConfigService.class);
        }

        @Override public List<String> getTypes() { return List.of("GR"); }
        @Override protected BusinessHandler<InvTransactionDTO> getBusinessHandler() { return null; }
    }
}
