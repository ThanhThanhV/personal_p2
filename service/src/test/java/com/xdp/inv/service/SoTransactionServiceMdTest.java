package com.xdp.inv.service;

import com.xdp.inv.integration.MdItemExchangeService;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.scm_so.sdk.dto.SoTransactionDTO;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

class SoTransactionServiceMdTest {

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void reservationAndRestoreResolveMdCatalogsByIdsOrCodes(boolean restore, boolean useCodes) {
        RequestContext context = RequestContext.of(137L, "tester");
        MdInventoryCatalog md = mock(MdInventoryCatalog.class);
        LotTransactionRepo movements = mock(LotTransactionRepo.class);
        ItemWarehouseRepo balances = mock(ItemWarehouseRepo.class);
        ItemWarehouseService stocks = mock(ItemWarehouseService.class);
        MdItemExchangeService mdItemExchangeService = mock(MdItemExchangeService.class);
        SoTransactionService service = new SoTransactionService(movements, balances, stocks, mdItemExchangeService, md);
        ItemDTO item = ItemDTO.builder().id(10L).code("ITEM01").unit("EA").status(restore ? 0 : 1).build();
        SiteDTO site = SiteDTO.builder().id(20L).code("SITE01").build();
        WarehouseDTO warehouse = WarehouseDTO.builder().id(30L).code("WH01").siteId(20L).build();
        Set<String> itemCodes = useCodes ? Set.of("ITEM01") : Set.of();
        Set<String> siteCodes = useCodes ? Set.of("SITE01") : Set.of();
        Set<String> warehouseCodes = useCodes ? Set.of("WH01") : Set.of();
        Set<Long> itemIds = useCodes ? Set.of() : Set.of(10L);
        Set<Long> siteIds = useCodes ? Set.of() : Set.of(20L);
        Set<Long> warehouseIds = useCodes ? Set.of() : Set.of(30L);
        when(md.itemsWithExchangesByCodes(context, itemCodes))
                .thenReturn(new HashMap<>(useCodes ? Map.of("ITEM01", item) : Map.of()));
        when(md.itemsWithExchangesByIds(context, itemIds)).thenReturn(useCodes ? Map.of() : Map.of(10L, item));
        when(md.sitesByCodes(context, siteCodes))
                .thenReturn(new HashMap<>(useCodes ? Map.of("SITE01", site) : Map.of()));
        when(md.sitesByIds(context, siteIds)).thenReturn(useCodes ? Map.of() : Map.of(20L, site));
        when(md.warehousesByCodes(context, warehouseCodes))
                .thenReturn(new HashMap<>(useCodes ? Map.of("WH01", warehouse) : Map.of()));
        when(md.warehousesByIds(context, warehouseIds)).thenReturn(useCodes ? Map.of() : Map.of(30L, warehouse));
        ItemWarehouse balance = ItemWarehouse.builder().itemId(10L).siteId(20L).warehouseId(30L).unit("EA")
                .onHand(new BigDecimal("20")).allocated(BigDecimal.TEN).available(BigDecimal.TEN).build();
        when(stocks.getItemWarehouseByMap(context, Set.of("SITE01"), Set.of("WH01"), Set.of("ITEM01")))
                .thenReturn(new HashMap<>(Map.of(StringUtils.buildMultiKey("EA", 10L, 20L, 30L, null), balance)));
        SoTransactionDTO line = SoTransactionDTO.builder().id(50L).code("SO-LINE01").unit("EA")
                .quantity(new BigDecimal("2")).build();
        if (useCodes) {
            line.setItemCode("ITEM01");
            line.setSiteCode("SITE01");
            line.setWarehouseCode("WH01");
        } else {
            line.setItemId(10L);
            line.setSiteId(20L);
            line.setWarehouseId(30L);
        }
        TransactionRequest<SoTransactionDTO> request = new TransactionRequest<>();
        request.setTransactions(List.of(line));
        request.setRestore(restore);

        assertThat(service.processInventory(context, request)).isEmpty();

        assertThat(line.getItemId()).isEqualTo(10L);
        assertThat(line.getSiteId()).isEqualTo(20L);
        assertThat(line.getWarehouseId()).isEqualTo(30L);
        assertThat(line.getItemCode()).isEqualTo("ITEM01");
        verify(balances).saveAll(any());
        if (restore) {
            verify(movements).deleteByCompanyIdAndRefCodeIn(137L, Set.of("SO-LINE01"));
            verify(movements, never()).saveAll(any());
        } else {
            verify(movements).saveAll(any());
        }
        verifyNoInteractions(mdItemExchangeService);
    }
}
