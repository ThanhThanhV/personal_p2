package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.InvTransactionRequest;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Date;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Test class cho GoodsIssueService
 */
@ExtendWith(MockitoExtension.class)
class GoodsIssueServiceTest {

    @Mock
    private ItemExchangeService itemExchangeService;

    @Mock
    private ItemWarehouseRepo itemWarehouseRepo;

    @Mock
    private LotMasterRepo lotMasterRepo;

    @Mock
    private LotTransactionRepo lotTransactionRepo;

    @InjectMocks
    private GoodsIssueService goodsIssueService;

    private RequestContext context;
    private InvTransaction invTransaction;
    private InvTransactionRequest request;

    @BeforeEach
    void setUp() {
        context = new RequestContext();
        context.setCompanyId(1L);
        context.setRequester("test-user");
        context.setRequestTime(new Date());

        invTransaction = new InvTransaction();
        invTransaction.setId(1L);
        invTransaction.setInvHeader(100L);
        invTransaction.setItemId(200L);
        invTransaction.setFromSite(300L);
        invTransaction.setFromWarehouse(400L);
        invTransaction.setQuantity(10.0);
        invTransaction.setUnit("PCS");
        invTransaction.setUnitCost(100.0);
        invTransaction.setTotalAmount(BigDecimal.valueOf(1000.0));

        request = new InvTransactionRequest();
        request.setInvHeader(100L);
        request.setItemId(200L);
        request.setFromSite(300L);
        request.setFromWarehouse(400L);
        request.setQuantity(10.0);
        request.setUnit("PCS");
        request.setUnitCost(100.0);
        request.setTotalAmount(BigDecimal.valueOf(1000.0));
    }

    @Test
    void testProcessGoodsIssue_Success() {
        // Mock ItemExchangeService
        when(itemExchangeService.getItemWithExchanges(any(), eq(200L)))
                .thenReturn(Optional.of(createMockItemResponse()));

        // Mock ItemWarehouseRepo
        when(itemWarehouseRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnit(
                eq(1L), eq(300L), eq(400L), eq(200L), eq("PCS")))
                .thenReturn(Optional.of(createMockItemWarehouse()));

        // Mock LotMasterRepo
        when(lotMasterRepo.findAvailableLotsForAllocation(
                eq(1L), eq(200L), eq("PCS"), eq(400L), eq(300L), eq(ApplicationConstants.ENTITY_ACTIVE)))
                .thenReturn(createMockLotMasters());

        // Mock LotTransactionRepo
        when(lotTransactionRepo.findByInvHeaderAndPickStatus(
                eq(1L), eq(100L), eq(ApplicationConstants.STATUS_NEW)))
                .thenReturn(createMockLotTransactions());

        when(lotTransactionRepo.findByInvHeaderAndInvTransactionId(
                eq(1L), eq(100L), eq(1L)))
                .thenReturn(createMockLotTransactions());

        // Mock ItemExchangeService for quantity conversion
        when(itemExchangeService.convertQuantity(any(), eq(200L), eq("PCS"), eq("PCS"), eq(10.0)))
                .thenReturn(10.0);

        // Execute
        assertDoesNotThrow(() -> {
            goodsIssueService.processGoodsIssue(context, invTransaction, request);
        });

        // Verify interactions
        verify(itemWarehouseRepo, times(1)).save(any());
        verify(lotTransactionRepo, times(1)).saveAll(any());
    }

    @Test
    void testProcessGoodsIssue_InsufficientInventory() {
        // Mock ItemExchangeService
        when(itemExchangeService.getItemWithExchanges(any(), eq(200L)))
                .thenReturn(Optional.of(createMockItemResponse()));

        // Mock ItemWarehouseRepo with insufficient inventory
        var itemWarehouse = createMockItemWarehouse();
        itemWarehouse.setAvailable(5.0); // Less than required 10.0
        when(itemWarehouseRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnit(
                eq(1L), eq(300L), eq(400L), eq(200L), eq("PCS")))
                .thenReturn(Optional.of(itemWarehouse));

        // Mock ItemExchangeService for quantity conversion
        when(itemExchangeService.convertQuantity(any(), eq(200L), eq("PCS"), eq("PCS"), eq(10.0)))
                .thenReturn(10.0);

        // Execute and verify exception
        assertThrows(Exception.class, () -> {
            goodsIssueService.processGoodsIssue(context, createMockItem(), invTransaction, request);
        });
    }

    @Test
    void testProcessGoodsIssue_UpdateWithSameQuantity() {
        // Mock Item object
        var item = createMockItem();

        // Mock ItemExchangeService
        when(itemExchangeService.calculateBaseQuantity(any(), any()))
                .thenReturn(10.0);

        // Mock existing LotTransactions (same quantity)
        when(lotTransactionRepo.findByInvHeaderAndInvTransactionId(
                eq(1L), eq(100L), eq(1L)))
                .thenReturn(createMockLotTransactionsWithQuantity(10.0));

        // Execute - should not recalculate
        assertDoesNotThrow(() -> {
            goodsIssueService.processGoodsIssue(context, item, invTransaction, request);
        });

        // Verify no new calculations were performed
        verify(lotMasterRepo, never()).findAvailableLotsForAllocation(any(), any(), any(), any(), any(), any());
        verify(itemWarehouseRepo, never()).save(any());
    }

    @Test
    void testProcessGoodsIssue_UpdateWithQuantityIncrease() {
        // Mock Item object
        var item = createMockItem();

        // Mock ItemExchangeService
        when(itemExchangeService.calculateBaseQuantity(any(), any()))
                .thenReturn(15.0); // Increased quantity

        // Mock existing LotTransactions (old quantity)
        when(lotTransactionRepo.findByInvHeaderAndInvTransactionId(
                eq(1L), eq(100L), eq(1L)))
                .thenReturn(createMockLotTransactionsWithQuantity(10.0));

        // Mock ItemWarehouseRepo
        when(itemWarehouseRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnit(
                eq(1L), eq(300L), eq(400L), eq(200L), eq("PCS")))
                .thenReturn(Optional.of(createMockItemWarehouse()));

        // Mock LotMasterRepo for additional allocation
        when(lotMasterRepo.findAvailableLotsForAllocation(
                eq(1L), eq(200L), eq("PCS"), eq(400L), eq(300L), eq(ApplicationConstants.ENTITY_ACTIVE)))
                .thenReturn(createMockLotMasters());

        // Execute - should handle quantity increase
        assertDoesNotThrow(() -> {
            goodsIssueService.processGoodsIssue(context, item, invTransaction, request);
        });

        // Verify additional allocation was performed
        verify(lotMasterRepo, times(1)).findAvailableLotsForAllocation(any(), any(), any(), any(), any(), any());
        verify(itemWarehouseRepo, times(1)).save(any());
    }

    @Test
    void testProcessGoodsIssue_UpdateWithQuantityDecrease() {
        // Mock Item object
        var item = createMockItem();

        // Mock ItemExchangeService
        when(itemExchangeService.calculateBaseQuantity(any(), any()))
                .thenReturn(5.0); // Decreased quantity

        // Mock existing LotTransactions (old quantity)
        when(lotTransactionRepo.findByInvHeaderAndInvTransactionId(
                eq(1L), eq(100L), eq(1L)))
                .thenReturn(createMockLotTransactionsWithQuantity(10.0));

        // Mock ItemWarehouseRepo
        when(itemWarehouseRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnit(
                eq(1L), eq(300L), eq(400L), eq(200L), eq("PCS")))
                .thenReturn(Optional.of(createMockItemWarehouse()));

        // Execute - should handle quantity decrease
        assertDoesNotThrow(() -> {
            goodsIssueService.processGoodsIssue(context, item, invTransaction, request);
        });

        // Verify quantity reduction was handled
        verify(itemWarehouseRepo, times(1)).save(any());
    }

    // Helper methods to create mock objects
    private com.xdp.inv.dto.response.ItemResponse createMockItemResponse() {
        return com.xdp.inv.dto.response.ItemResponse.builder()
                .id(200L)
                .code("ITEM001")
                .name("Test Item")
                .unit("PCS")
                .build();
    }

    private com.xdp.inv.model.ItemWareHouse createMockItemWarehouse() {
        return com.xdp.inv.model.ItemWareHouse.builder()
                .id(1L)
                .companyId(1L)
                .itemId(200L)
                .siteId(300L)
                .warehouseId(400L)
                .unit("PCS")
                .onHand(100.0)
                .allocated(0.0)
                .available(100.0)
                .build();
    }

    private java.util.List<com.xdp.inv.model.LotMaster> createMockLotMasters() {
        var lotMaster = com.xdp.inv.model.LotMaster.builder()
                .id(1L)
                .companyId(1L)
                .itemId(200L)
                .siteId(300L)
                .warehouseId(400L)
                .unit("PCS")
                .quantity(50.0)
                .available(50.0)
                .unitCost(100.0)
                .receiverDate(new Date())
                .build();
        return java.util.List.of(lotMaster);
    }

    private java.util.List<com.xdp.inv.model.LotTransaction> createMockLotTransactions() {
        return java.util.List.of();
    }

    private java.util.List<com.xdp.inv.model.LotTransaction> createMockLotTransactionsWithQuantity(Double quantity) {
        var lotTransaction = com.xdp.inv.model.LotTransaction.builder()
                .id(1L)
                .companyId(1L)
                .invHeader(100L)
                .invTransactionId(1L)
                .lotId(1L)
                .itemId(200L)
                .warehouseId(400L)
                .siteId(300L)
                .unit("PCS")
                .quantity(quantity)
                .unitCost(100.0)
                .status(ApplicationConstants.STATUS_NEW)
                .build();
        return java.util.List.of(lotTransaction);
    }

    private com.xdp.inv.model.Item createMockItem() {
        return com.xdp.inv.model.Item.builder()
                .id(200L)
                .code("ITEM001")
                .name("Test Item")
                .unit("PCS")
                .build();
    }
}
