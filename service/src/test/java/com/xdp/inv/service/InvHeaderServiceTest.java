package com.xdp.inv.service;

import com.xdp.inv.dto.request.InvHeaderRequest;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InvHeaderServiceTest {

    @Mock
    private InvHeaderRepo invHeaderRepo;

    @Mock
    private SiteService siteService;

    @Mock
    private WarehouseService warehouseService;

    @InjectMocks
    private InvHeaderService invHeaderService;

    private RequestContext context;
    private InvHeaderRequest request;

    @BeforeEach
    void setUp() {
        context = RequestContext.of(1L, "test-user");
        request = InvHeaderRequest.builder()
                .application("INVENTORY")
                .refType("PURCHASE")
                .refCode("PO-001")
                .transDate(new Date())
                .transCode("INV-001")
                .currency("VND")
                .exchangeRate(1.0)
                .totalAmount(1000000.0)
                .description("Test invoice")
                .build();
    }

    @Test
    void create_WithValidRequest_ShouldSucceed() {
        // Arrange
        when(invHeaderRepo.save(any(InvHeader.class))).thenReturn(new InvHeader());

        // Act
        InvHeader result = invHeaderService.create(context, request);

        // Assert
        assertNotNull(result);
        verify(invHeaderRepo).save(any(InvHeader.class));
    }

    @Test
    void create_WithFromWarehouseButNoFromSite_ShouldThrowException() {
        // Arrange
        request.setFromWarehouse(1L);
        request.setFromSite(null);

        // Act & Assert
        BusinessException exception = assertThrows(BusinessException.class, 
            () -> invHeaderService.create(context, request));
        assertEquals(ApplicationConstants.ValidationCode.inv_header_from_site_required, exception.getCode());
    }

    @Test
    void create_WithToWarehouseButNoToSite_ShouldThrowException() {
        // Arrange
        request.setToWarehouse(1L);
        request.setToSite(null);

        // Act & Assert
        BusinessException exception = assertThrows(BusinessException.class, 
            () -> invHeaderService.create(context, request));
        assertEquals(ApplicationConstants.ValidationCode.inv_header_to_site_required, exception.getCode());
    }

    @Test
    void create_WithValidFromWarehouseAndSite_ShouldSucceed() {
        // Arrange
        request.setFromSite(1L);
        request.setFromWarehouse(1L);
        
        Site mockSite = new Site();
        mockSite.setId(1L);
        
        Warehouse mockWarehouse = new Warehouse();
        mockWarehouse.setId(1L);
        mockWarehouse.setSiteId(1L);
        
        when(siteService.findById(context, 1L)).thenReturn(mockSite);
        when(warehouseService.findById(context, 1L)).thenReturn(mockWarehouse);
        when(warehouseService.isWarehouseBelongsToSite(context, 1L, 1L)).thenReturn(true);
        when(invHeaderRepo.save(any(InvHeader.class))).thenReturn(new InvHeader());

        // Act
        InvHeader result = invHeaderService.create(context, request);

        // Assert
        assertNotNull(result);
        verify(siteService).findById(context, 1L);
        verify(warehouseService).findById(context, 1L);
        verify(warehouseService).isWarehouseBelongsToSite(context, 1L, 1L);
    }

    @Test
    void create_WithWarehouseNotBelongingToSite_ShouldThrowException() {
        // Arrange
        request.setFromSite(1L);
        request.setFromWarehouse(1L);
        
        Site mockSite = new Site();
        mockSite.setId(1L);
        
        Warehouse mockWarehouse = new Warehouse();
        mockWarehouse.setId(1L);
        mockWarehouse.setSiteId(2L); // Different site
        
        when(siteService.findById(context, 1L)).thenReturn(mockSite);
        when(warehouseService.findById(context, 1L)).thenReturn(mockWarehouse);
        when(warehouseService.isWarehouseBelongsToSite(context, 1L, 1L)).thenReturn(false);

        // Act & Assert
        BusinessException exception = assertThrows(BusinessException.class, 
            () -> invHeaderService.create(context, request));
        assertEquals(ApplicationConstants.ValidationCode.inv_header_warehouse_site_mismatch, exception.getCode());
    }

    @Test
    void create_WithSameFromAndToWarehouse_ShouldThrowException() {
        // Arrange
        request.setFromSite(1L);
        request.setFromWarehouse(1L);
        request.setToSite(1L);
        request.setToWarehouse(1L);
        
        Site mockSite = new Site();
        mockSite.setId(1L);
        
        Warehouse mockWarehouse = new Warehouse();
        mockWarehouse.setId(1L);
        mockWarehouse.setSiteId(1L);
        
        when(siteService.findById(context, 1L)).thenReturn(mockSite);
        when(warehouseService.findById(context, 1L)).thenReturn(mockWarehouse);
        when(warehouseService.isWarehouseBelongsToSite(context, 1L, 1L)).thenReturn(true);

        // Act & Assert
        BusinessException exception = assertThrows(BusinessException.class, 
            () -> invHeaderService.create(context, request));
        assertEquals(ApplicationConstants.ValidationCode.inv_header_same_warehouse, exception.getCode());
    }

    @Test
    void create_WithDifferentFromAndToWarehouse_ShouldSucceed() {
        // Arrange
        request.setFromSite(1L);
        request.setFromWarehouse(1L);
        request.setToSite(2L);
        request.setToWarehouse(2L);
        
        Site mockSite1 = new Site();
        mockSite1.setId(1L);
        
        Site mockSite2 = new Site();
        mockSite2.setId(2L);
        
        Warehouse mockWarehouse1 = new Warehouse();
        mockWarehouse1.setId(1L);
        mockWarehouse1.setSiteId(1L);
        
        Warehouse mockWarehouse2 = new Warehouse();
        mockWarehouse2.setId(2L);
        mockWarehouse2.setSiteId(2L);
        
        when(siteService.findById(context, 1L)).thenReturn(mockSite1);
        when(siteService.findById(context, 2L)).thenReturn(mockSite2);
        when(warehouseService.findById(context, 1L)).thenReturn(mockWarehouse1);
        when(warehouseService.findById(context, 2L)).thenReturn(mockWarehouse2);
        when(warehouseService.isWarehouseBelongsToSite(context, 1L, 1L)).thenReturn(true);
        when(warehouseService.isWarehouseBelongsToSite(context, 2L, 2L)).thenReturn(true);
        when(invHeaderRepo.save(any(InvHeader.class))).thenReturn(new InvHeader());

        // Act
        InvHeader result = invHeaderService.create(context, request);

        // Assert
        assertNotNull(result);
        verify(siteService, times(2)).findById(any(), anyLong());
        verify(warehouseService, times(2)).findById(any(), anyLong());
        verify(warehouseService, times(2)).isWarehouseBelongsToSite(any(), anyLong(), anyLong());
    }
}
