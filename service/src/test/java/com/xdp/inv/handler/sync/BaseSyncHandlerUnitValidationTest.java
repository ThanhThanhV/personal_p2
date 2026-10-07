package com.xdp.inv.handler.sync;

import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.SiteService;
import com.xdp.inv.service.WarehouseService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class BaseSyncHandlerUnitValidationTest {

    private final ExposedSyncHandler handler = new ExposedSyncHandler();

    @Test
    void shouldNormalizeUnitAndUnitBase() {
        InvTransactionDTO row = InvTransactionDTO.builder()
                .unit(" kg ")
                .unitBase(" ea ")
                .build();

        handler.validateUnit(row);

        assertThat(row.getUnit()).isEqualTo("KG");
        assertThat(row.getUnitBase()).isEqualTo("EA");
    }

    @Test
    void shouldThrowForInvalidSyncUnit() {
        InvTransactionDTO row = InvTransactionDTO.builder().unit("A B").build();

        assertThatThrownBy(() -> handler.validateUnit(row))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void shouldRejectMissingSyncUnitInsteadOfUsingItemUnit() {
        InvTransactionDTO row = InvTransactionDTO.builder().build();

        assertThatThrownBy(() -> handler.validateUnit(row))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void shouldRejectSourceBaseUnitThatDoesNotMatchItem() {
        SyncFixture fixture = fixture();
        InvTransactionDTO row = transaction("BOX", "PCS", null);

        assertThatThrownBy(() -> handler.validateTransactions(fixture.context(), List.of(row)))
                .isInstanceOf(BusinessException.class);
        verify(fixture.exchangeService(), never()).convertQuantity(
                anyLong(), anyString(), anyString(), any(), any());
    }

    @Test
    void shouldRejectSourceBaseQuantityThatDoesNotMatchConversion() {
        SyncFixture fixture = fixture();
        InvTransactionDTO row = transaction("BOX", "EA", new BigDecimal("99"));
        when(fixture.exchangeService().convertQuantity(
                10L, "BOX", "EA", new BigDecimal("2"), fixture.item()))
                .thenReturn(new BigDecimal("20"));

        assertThatThrownBy(() -> handler.validateTransactions(fixture.context(), List.of(row)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void shouldCreateSnapshotOnlyAfterSourceUnitIsValidated() {
        SyncFixture fixture = fixture();
        InvTransactionDTO row = transaction("BOX", null, null);
        when(fixture.exchangeService().convertQuantity(
                10L, "BOX", "EA", new BigDecimal("2"), fixture.item()))
                .thenReturn(new BigDecimal("20"));

        handler.validateTransactions(fixture.context(), List.of(row));

        assertThat(row.getUnit()).isEqualTo("BOX");
        assertThat(row.getUnitBase()).isEqualTo("EA");
        assertThat(row.getBaseQuantity()).isEqualByComparingTo("20");
    }

    private SyncFixture fixture() {
        RequestContext context = mock(RequestContext.class);
        ItemExchangeService exchangeService = mock(ItemExchangeService.class);
        SiteService siteService = mock(SiteService.class);
        WarehouseService warehouseService = mock(WarehouseService.class);
        ItemDTO item = ItemDTO.builder()
                .id(10L).code("ITEM-01").unit("EA")
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .build();
        SiteDTO site = SiteDTO.builder()
                .id(20L).code("SITE-01")
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .build();
        WarehouseDTO warehouse = WarehouseDTO.builder()
                .id(30L).code("WH-01").siteId(20L)
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .build();
        when(exchangeService.getItemMapWithExchanges(context, java.util.Set.of(10L)))
                .thenReturn(Map.of(10L, item));
        when(siteService.getMapByIds(context, java.util.Set.of(20L)))
                .thenReturn(Map.of(20L, site));
        when(warehouseService.getMapByIds(context, java.util.Set.of(30L)))
                .thenReturn(Map.of(30L, warehouse));
        handler.setDependencies(exchangeService, siteService, warehouseService);
        return new SyncFixture(context, exchangeService, item);
    }

    private InvTransactionDTO transaction(
            String unit,
            String unitBase,
            BigDecimal baseQuantity
    ) {
        return InvTransactionDTO.builder()
                .itemId(10L).siteId(20L).warehouseId(30L)
                .unit(unit).unitBase(unitBase)
                .quantity(new BigDecimal("2"))
                .baseQuantity(baseQuantity)
                .build();
    }

    private record SyncFixture(
            RequestContext context,
            ItemExchangeService exchangeService,
            ItemDTO item
    ) {}

    private static class ExposedSyncHandler extends BaseSyncHandler {
        @Override
        public List<ApplicationConstants.TransactionType> getTypes() {
            return List.of(ApplicationConstants.TransactionType.GI);
        }

        void validateUnit(InvTransactionDTO transaction) {
            validateAndNormalizeUnit(transaction);
        }

        void validateTransactions(
                RequestContext context,
                List<InvTransactionDTO> transactions
        ) {
            validateTransactionIds(context, transactions);
        }

        void setDependencies(
                ItemExchangeService exchangeService,
                SiteService siteService,
                WarehouseService warehouseService
        ) {
            this.itemExchangeService = exchangeService;
            this.siteService = siteService;
            this.warehouseService = warehouseService;
        }
    }
}
