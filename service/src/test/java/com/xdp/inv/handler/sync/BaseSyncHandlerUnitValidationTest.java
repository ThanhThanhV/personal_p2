package com.xdp.inv.handler.sync;

import com.xdp.inv.integration.MdInventoryCatalog;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
        verify(fixture.mdItemExchangeService(), never()).convertQuantity(
                anyLong(), anyString(), anyString(), any(), any(ItemDTO.class));
    }

    @Test
    void shouldRejectSourceBaseQuantityThatDoesNotMatchConversion() {
        SyncFixture fixture = fixture();
        InvTransactionDTO row = transaction("BOX", "EA", new BigDecimal("99"));
        when(fixture.mdItemExchangeService().convertQuantity(
                10L, "BOX", "EA", new BigDecimal("2"), fixture.item()))
                .thenReturn(new BigDecimal("20"));

        assertThatThrownBy(() -> handler.validateTransactions(fixture.context(), List.of(row)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void shouldCreateSnapshotOnlyAfterSourceUnitIsValidated() {
        SyncFixture fixture = fixture();
        InvTransactionDTO row = transaction("BOX", null, null);
        when(fixture.mdItemExchangeService().convertQuantity(
                10L, "BOX", "EA", new BigDecimal("2"), fixture.item()))
                .thenReturn(new BigDecimal("20"));

        handler.validateTransactions(fixture.context(), List.of(row));

        assertThat(row.getUnit()).isEqualTo("BOX");
        assertThat(row.getUnitBase()).isEqualTo("EA");
        assertThat(row.getBaseQuantity()).isEqualByComparingTo("20");
    }

    @Test
    void repeatedItemsUseOneDatabaseBatchAndReturnTheValidatedMapForReuse() {
        SyncFixture fixture = fixture();
        when(fixture.mdItemExchangeService().convertQuantity(
                10L, "BOX", "EA", new BigDecimal("2"), fixture.item()))
                .thenReturn(new BigDecimal("20"));

        InvTransactionDTO warehouseRow = transaction("BOX", null, null);
        InvTransactionDTO locationRow = transaction("BOX", null, null);
        locationRow.setLocationId(40L);
        Map<Long, ItemDTO> result = handler.validateTransactionIds(fixture.context(),
                List.of(warehouseRow, locationRow));

        assertThat(result).containsEntry(10L, fixture.item());
        verify(handler.mdCatalog).itemsWithExchangesByIds(fixture.context(), Set.of(10L));
        verify(handler.mdCatalog).sitesByIds(fixture.context(), Set.of(20L));
        verify(handler.mdCatalog).warehousesByIds(fixture.context(), Set.of(30L));
        verifyNoMoreInteractions(handler.mdCatalog);
        verify(fixture.mdItemExchangeService(), never()).loadMdItemsWithExchanges(any(), anySet());
    }

    @ParameterizedTest
    @CsvSource({",", "40,40", ",0"})
    void duplicateStorageIsRejectedBeforeSyncCanBuildLotsOrWrite(String first, String second) {
        SyncFixture fixture = fixture();
        when(fixture.mdItemExchangeService().convertQuantity(
                10L, "BOX", "EA", new BigDecimal("2"), fixture.item()))
                .thenReturn(new BigDecimal("20"));
        InvTransactionDTO firstRow = transaction("BOX", null, null);
        InvTransactionDTO secondRow = transaction("BOX", null, null);
        firstRow.setLocationId(first == null ? null : Long.valueOf(first));
        secondRow.setLocationId(second == null ? null : Long.valueOf(second));
        secondRow.setLotId(999L);

        assertThatThrownBy(() -> handler.validateTransactionIds(fixture.context(),
                List.of(firstRow, secondRow), "SYNC-1"))
                .isInstanceOfSatisfying(BusinessException.class, failure ->
                        assertThat(failure.getCode()).isEqualTo(
                                ApplicationConstants.ValidationCode.inv_header_duplicate_item_storage.getCode()));
        verify(handler.mdCatalog).itemsWithExchangesByIds(fixture.context(), Set.of(10L));
        verify(handler.mdCatalog).sitesByIds(fixture.context(), Set.of(20L));
        verify(handler.mdCatalog).warehousesByIds(fixture.context(), Set.of(30L));
        verifyNoMoreInteractions(handler.mdCatalog);
    }

    @ParameterizedTest
    @CsvSource({"0,item,6403", "1,service,6413", "1,asset,6413"})
    void invalidInventoryItemIsRejectedBeforeConversionAndSnapshotMutation(int status, String type, String code) {
        SyncFixture fixture = fixture();
        fixture.item().setStatus(status);
        fixture.item().setItemType(type);
        InvTransactionDTO row = transaction("BOX", null, null);

        assertThatThrownBy(() -> handler.validateTransactions(fixture.context(), List.of(row)))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getCode()).isEqualTo(code));
        assertThat(row.getUnitBase()).isNull();
        assertThat(row.getBaseQuantity()).isNull();
        verify(fixture.mdItemExchangeService(), never()).convertQuantity(
                anyLong(), anyString(), anyString(), any(), any(ItemDTO.class));
    }

    private SyncFixture fixture() {
        RequestContext context = mock(RequestContext.class);
        MdItemExchangeService mdItemExchangeService = mock(MdItemExchangeService.class);
        MdInventoryCatalog mdCatalog = mock(MdInventoryCatalog.class);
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
        when(mdCatalog.itemsWithExchangesByIds(context, Set.of(10L)))
                .thenReturn(Map.of(10L, item));
        when(mdCatalog.sitesByIds(context, Set.of(20L)))
                .thenReturn(Map.of(20L, site));
        when(mdCatalog.warehousesByIds(context, Set.of(30L)))
                .thenReturn(Map.of(30L, warehouse));
        handler.setDependencies(mdItemExchangeService, mdCatalog);
        return new SyncFixture(context, mdItemExchangeService, item);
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
            MdItemExchangeService mdItemExchangeService,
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
                MdItemExchangeService mdItemExchangeService,
                MdInventoryCatalog mdCatalog
        ) {
            this.mdItemExchangeService = mdItemExchangeService;
            this.mdCatalog = mdCatalog;
        }
    }
}
