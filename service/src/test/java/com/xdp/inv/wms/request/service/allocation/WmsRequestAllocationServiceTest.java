package com.xdp.inv.wms.request.service.allocation;

import com.xdp.inv.wms.request.service.allocation.WmsRequestAllocationService;

import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsRequestAllocationServiceTest {

    @Mock
    private WmsRequestLineRepo requestLineRepo;

    @Mock
    private ItemWarehouseRepo itemWarehouseRepo;

    @Mock
    private ItemWarehouseAllocationRepo allocationRepo;

    @Mock
    private WmsRequestFulfillmentRepo fulfillmentRepo;

    private WmsRequestAllocationService service;
    private RequestContext context;
    private WmsRequestHeader header;

    @BeforeEach
    void setUp() {
        service = new WmsRequestAllocationService(
                requestLineRepo,
                itemWarehouseRepo,
                allocationRepo,
                fulfillmentRepo
        );
        context = RequestContext.of(1L, "tester");
        header = WmsRequestHeader.builder()
                .id(100L)
                .companyId(1L)
                .build();
    }

    @Test
    void reservesWarehouseLevelStockWhenRequestHasNoOfficialLocation() {
        WmsRequestLine line = requestLine(500L, null, new BigDecimal("60"));
        ItemWarehouse warehouseStock = stock(600L, null, new BigDecimal("100"));

        mockReservationData(line, Stream.of(warehouseStock));

        service.reserve(context, header);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<ItemWarehouseAllocation>> allocationCaptor =
                ArgumentCaptor.forClass(Iterable.class);
        verify(allocationRepo).saveAll(allocationCaptor.capture());

        ItemWarehouseAllocation allocation = allocationCaptor.getValue()
                .iterator()
                .next();
        assertEquals(warehouseStock.getId(), allocation.getItemWarehouseId());
        assertNull(allocation.getLocationId());
        assertEquals(new BigDecimal("60"), allocation.getReservedQuantity());
        assertEquals(new BigDecimal("40"), warehouseStock.getAvailable());
        assertEquals(new BigDecimal("60"), warehouseStock.getAllocatedGi());
    }

    @Test
    void rejectsPhysicalLocationWhenOnlyWarehouseLevelInventoryExists() {
        WmsRequestLine line = requestLine(500L, 900L, new BigDecimal("60"));
        ItemWarehouse warehouseStock = stock(600L, null, new BigDecimal("100"));

        mockReservationData(line, Stream.of(warehouseStock));

        assertThrows(BusinessException.class, () -> service.reserve(context, header));
    }

    @Test
    void reservesExactOfficialLocationWithoutUsingPhysicalPutAwayLocation() {
        WmsRequestLine line = requestLine(500L, 900L, new BigDecimal("60"));
        ItemWarehouse officialStock = stock(601L, 900L, new BigDecimal("100"));

        mockReservationData(line, Stream.of(officialStock));

        service.reserve(context, header);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<ItemWarehouseAllocation>> allocationCaptor =
                ArgumentCaptor.forClass(Iterable.class);
        verify(allocationRepo).saveAll(allocationCaptor.capture());

        ItemWarehouseAllocation allocation = allocationCaptor.getValue()
                .iterator()
                .next();
        assertEquals(officialStock.getId(), allocation.getItemWarehouseId());
        assertEquals(900L, allocation.getLocationId());
    }

    @Test
    void doesNotMixWarehouseLevelStockWhenExactInventoryBucketExists() {
        WmsRequestLine line = requestLine(500L, 900L, new BigDecimal("60"));
        ItemWarehouse exactStock = stock(601L, 900L, new BigDecimal("20"));
        ItemWarehouse warehouseStock = stock(600L, null, new BigDecimal("100"));

        mockReservationData(line, Stream.of(exactStock, warehouseStock));

        assertThrows(BusinessException.class, () -> service.reserve(context, header));
    }

    private void mockReservationData(WmsRequestLine line, Stream<ItemWarehouse> stocks) {
        when(requestLineRepo.streamAllByCompanyIdAndHeaderId(1L, 100L))
                .thenReturn(Stream.of(line));
        when(allocationRepo.streamAllByCompanyIdAndTypeAndHeaderIdAndStatus(
                1L,
                ApplicationConstants.AllocationType.REQ_GI.getValue(),
                100L,
                ApplicationConstants.STATUS_ACTIVE
        )).thenReturn(Stream.empty());
        when(itemWarehouseRepo.streamForOutboundReservation(1L, 100L))
                .thenReturn(stocks);
    }

    private WmsRequestLine requestLine(
            Long id,
            Long officialLocationId,
            BigDecimal quantity
    ) {
        return WmsRequestLine.builder()
                .id(id)
                .companyId(1L)
                .headerId(100L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(officialLocationId)
                .reqQuantity(quantity)
                .unit("EA")
                .build();
    }

    private ItemWarehouse stock(Long id, Long locationId, BigDecimal available) {
        return ItemWarehouse.builder()
                .id(id)
                .companyId(1L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(locationId)
                .onHand(available)
                .available(available)
                .allocated(BigDecimal.ZERO)
                .allocatedSo(BigDecimal.ZERO)
                .allocatedGi(BigDecimal.ZERO)
                .allocatedTransfer(BigDecimal.ZERO)
                .unit("EA")
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
    }
}
