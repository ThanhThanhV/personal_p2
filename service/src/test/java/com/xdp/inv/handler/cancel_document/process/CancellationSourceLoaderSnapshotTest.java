package com.xdp.inv.handler.cancel_document.process;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.InvTransactionService;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.service.ItemSiteService;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.scm_invoice.sdk.api.SharedInvoiceAPI;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class CancellationSourceLoaderSnapshotTest {

    private final InvTransactionService transactionService = mock(InvTransactionService.class);
    private final InvHeaderRepo headerRepo = mock(InvHeaderRepo.class);
    private final InvAccountingService accountingService = mock(InvAccountingService.class);
    private final LotMasterRepo lotMasterRepo = mock(LotMasterRepo.class);
    private final ItemWarehouseService warehouseService = mock(ItemWarehouseService.class);
    private final ItemSiteService siteService = mock(ItemSiteService.class);
    private final ConfigService configService = mock(ConfigService.class);
    private final SharedInvoiceAPI invoiceApi = mock(SharedInvoiceAPI.class);
    private final MdItemExchangeService mdItemExchangeService = mock(MdItemExchangeService.class);
    private final CancellationSourceLoader loader = new CancellationSourceLoader(
            transactionService, headerRepo, accountingService, lotMasterRepo, mock(MdInventoryCatalog.class),
            warehouseService, siteService, configService, invoiceApi, mdItemExchangeService);

    @Test
    void legacyTransactionUsesCurrentExchangeOnlyWhenSnapshotIsMissing() {
        RequestContext context = RequestContext.of(10L, "test");
        InvHeaderDTO header = header(1L, "ADJ", null);
        InvTransactionDTO transaction = transaction(2L, 1L, "2", "BOX", null, "EA");
        ItemDTO item = ItemDTO.builder().id(3L).unit("EA").build();
        when(transactionService.getListDTOByHeaderIds(context, Set.of(1L)))
                .thenReturn(List.of(transaction));
        when(mdItemExchangeService.loadMdItemsWithExchanges(context, Set.of(3L))).thenReturn(Map.of(3L, item));
        when(mdItemExchangeService.convertQuantity(
                3L, "BOX", "EA", new BigDecimal("2"), item))
                .thenReturn(new BigDecimal("20"));
        mockInventory(context);

        CancellationSourceData source = loader.load(context, List.of(header), false);

        assertThat(source.transactionsByHeader().get(1L).getFirst().getBaseQuantity())
                .isEqualByComparingTo("20");
        verify(mdItemExchangeService).convertQuantity(
                3L, "BOX", "EA", new BigDecimal("2"), item);
        verify(mdItemExchangeService).loadMdItemsWithExchanges(context, Set.of(3L));
        verifyNoMoreInteractions(mdItemExchangeService);
    }

    @Test
    void legacyTransactionUsesCurrentItemBaseUnitWhenFullSnapshotIsMissing() {
        RequestContext context = RequestContext.of(10L, "test");
        InvHeaderDTO header = header(1L, "ADJ", null);
        InvTransactionDTO transaction = transaction(2L, 1L, "2", "BOX", null, null);
        ItemDTO item = new ItemDTO();
        item.setId(3L);
        item.setCode("PHONE-A");
        item.setUnit("EA");
        when(transactionService.getListDTOByHeaderIds(context, Set.of(1L)))
                .thenReturn(List.of(transaction));
        when(mdItemExchangeService.loadMdItemsWithExchanges(context, Set.of(3L)))
                .thenReturn(Map.of(3L, item));
        when(mdItemExchangeService.convertQuantity(
                3L, "BOX", "EA", new BigDecimal("2"), item))
                .thenReturn(new BigDecimal("20"));
        mockInventory(context);

        CancellationSourceData source = loader.load(context, List.of(header), false);

        InvTransactionDTO resolved = source.transactionsByHeader().get(1L).getFirst();
        assertThat(resolved.getUnitBase()).isEqualTo("EA");
        assertThat(resolved.getBaseQuantity()).isEqualByComparingTo("20");
    }

    @Test
    void storedSnapshotDoesNotUseExchangeThatMayHaveChangedLater() {
        RequestContext context = RequestContext.of(10L, "test");
        InvHeaderDTO header = header(1L, "ADJ", null);
        InvTransactionDTO transaction = transaction(2L, 1L, "2", "BOX", "20", "EA");
        when(transactionService.getListDTOByHeaderIds(context, Set.of(1L)))
                .thenReturn(List.of(transaction));
        mockInventory(context);

        CancellationSourceData source = loader.load(context, List.of(header), false);

        assertThat(source.transactionsByHeader().get(1L).getFirst().getBaseQuantity())
                .isEqualByComparingTo("20");
        verifyNoInteractions(mdItemExchangeService);
    }

    @Test
    void cancelSnapshotMismatchWithSourceTransactionIsRejected() {
        RequestContext context = RequestContext.of(10L, "test");
        InvHeaderDTO cancelHeader = header(9L, "GR", "DOCUMENT-CANCEL");
        InvTransactionDTO cancel = transaction(90L, 9L, "2", "BOX", "20", "EA");
        cancel.setRefId(2L);
        InvTransactionDTO source = transaction(2L, 1L, "2", "BOX", "10", "EA");
        when(transactionService.getListDTOByHeaderIds(context, Set.of(9L)))
                .thenReturn(List.of(cancel));
        when(transactionService.getMapDTOByIds(context, Set.of(2L), Set.of(-1L)))
                .thenReturn(Map.of(2L, source));

        assertThatThrownBy(() -> loader.load(context, List.of(cancelHeader), false))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void cancelQuantityGreaterThanSourceTransactionIsRejected() {
        RequestContext context = RequestContext.of(10L, "test");
        InvHeaderDTO cancelHeader = header(9L, "GR", "DOCUMENT-CANCEL");
        InvTransactionDTO cancel = transaction(90L, 9L, "3", "BOX", "30", "EA");
        cancel.setRefId(2L);
        InvTransactionDTO source = transaction(2L, 1L, "2", "BOX", "20", "EA");
        when(transactionService.getListDTOByHeaderIds(context, Set.of(9L)))
                .thenReturn(List.of(cancel));
        when(transactionService.getMapDTOByIds(context, Set.of(2L), Set.of(-1L)))
                .thenReturn(Map.of(2L, source));

        assertThatThrownBy(() -> loader.load(context, List.of(cancelHeader), false))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void cancelMissingSnapshotUsesStoredSourceSnapshotWithoutCurrentExchange() {
        RequestContext context = RequestContext.of(10L, "test");
        InvHeaderDTO cancelHeader = header(9L, "GR", "DOCUMENT-CANCEL");
        InvTransactionDTO cancel = transaction(90L, 9L, "2", "BOX", null, null);
        cancel.setRefId(2L);
        InvTransactionDTO source = transaction(2L, 1L, "2", "BOX", "20", "EA");
        when(transactionService.getListDTOByHeaderIds(context, Set.of(9L)))
                .thenReturn(List.of(cancel));
        when(transactionService.getMapDTOByIds(context, Set.of(2L), Set.of(-1L)))
                .thenReturn(Map.of(2L, source));
        mockInventory(context);

        CancellationSourceData data = loader.load(context, List.of(cancelHeader), false);

        InvTransactionDTO resolved = data.transactionsByHeader().get(9L).getFirst();
        assertThat(resolved.getUnitBase()).isEqualTo("EA");
        assertThat(resolved.getBaseQuantity()).isEqualByComparingTo("20");
        verifyNoInteractions(mdItemExchangeService);
    }

    @Test
    void creatingCancelTransactionCopiesHistoricalBaseSnapshot() {
        RequestContext context = RequestContext.of(10L, "test");
        InvHeaderDTO sourceHeader = header(1L, "GR", null);
        InvHeader cancelHeader = new InvHeader();
        cancelHeader.setId(9L);
        cancelHeader.setCode("GR-CANCEL-001");
        InvTransactionDTO source = transaction(2L, 1L, "2", "BOX", "20", "EA");

        InvTransaction cancel = InvTransaction.ofDocumentCancel(
                context, sourceHeader, cancelHeader, source);

        assertThat(cancel.getRefId()).isEqualTo(2L);
        assertThat(cancel.getBaseQuantity()).isEqualByComparingTo("20");
        assertThat(cancel.getBaseUnit()).isEqualTo("EA");
    }

    private void mockInventory(RequestContext context) {
        ItemWarehouseDTO warehouse = new ItemWarehouseDTO();
        warehouse.setItemId(3L);
        warehouse.setSiteId(4L);
        warehouse.setWarehouseId(5L);
        warehouse.setUnit("EA");
        ItemSiteDTO site = new ItemSiteDTO();
        site.setItemId(3L);
        site.setSiteId(4L);
        site.setUnit("EA");
        when(warehouseService.getItemWarehouseDTOByIdsMap(
                context, Set.of(4L), Set.of(5L), Set.of(3L)))
                .thenReturn(Map.of("warehouse", warehouse));
        when(siteService.getItemSiteDTOByIdsMap(context, Set.of(4L), Set.of(3L)))
                .thenReturn(Map.of("site", site));
    }

    private InvHeaderDTO header(Long id, String transaction, String refType) {
        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(id);
        header.setCode("DOC-" + id);
        header.setTransaction(transaction);
        header.setRefType(refType);
        return header;
    }

    private InvTransactionDTO transaction(
            Long id,
            Long headerId,
            String quantity,
            String unit,
            String baseQuantity,
            String baseUnit
    ) {
        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setId(id);
        transaction.setInvHeaderId(headerId);
        transaction.setItemId(3L);
        transaction.setItemCode("PHONE-A");
        transaction.setSiteId(4L);
        transaction.setWarehouseId(5L);
        transaction.setQuantity(new BigDecimal(quantity));
        transaction.setUnit(unit);
        transaction.setBaseQuantity(baseQuantity == null ? null : new BigDecimal(baseQuantity));
        transaction.setUnitBase(baseUnit);
        return transaction;
    }
}
