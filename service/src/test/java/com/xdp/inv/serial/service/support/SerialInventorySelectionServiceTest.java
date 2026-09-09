package com.xdp.inv.serial.service.support;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SerialInventorySelectionServiceTest {

    private static final RequestContext CONTEXT = RequestContext.of(137L, "test");

    @Mock InvTransactionRepo transactionRepository;
    @Mock ItemRepo itemRepository;
    @Mock LotTransactionRepo lotTransactionRepository;
    @Mock SerialInventoryCustomRepo customRepository;

    SerialInventorySelectionService service;

    @BeforeEach
    void setUp() {
        SerialTransactionSupport transactionSupport = new SerialTransactionSupport(
                transactionRepository, itemRepository);
        service = new SerialInventorySelectionService(
                transactionSupport, lotTransactionRepository, customRepository);
    }

    @Test
    void nhieuLotDuocChonTrongMotLanDocVaKhongTaiThuaSerial() {
        InvTransaction transaction = InvTransaction.builder()
                .id(200L).companyId(137L).itemId(300L)
                .quantity(BigDecimal.valueOf(3)).build();
        Item item = Item.builder().id(300L).companyId(137L)
                .serialRequired(true).build();
        LotTransaction firstLot = lot(401L, 200L, 40L, 2);
        LotTransaction secondLot = lot(402L, 200L, 41L, 1);
        when(lotTransactionRepository.findAllByCompanyIdAndInvTransactionIdIn(
                137L, Set.of(200L))).thenReturn(List.of(firstLot, secondLot));
        List<SerialInventory> inventories = List.of(
                inventory(501L, 40L), inventory(502L, 40L), inventory(503L, 41L));
        when(customRepository.findAvailableInventories(eq(CONTEXT), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn(inventories);

        Map<Long, List<SerialInventory>> result = service.selectByTransactions(
                CONTEXT, List.of(transaction), Map.of(300L, item));

        assertThat(result.get(200L)).extracting(SerialInventory::getId)
                .containsExactly(501L, 502L, 503L);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SerialInventoryCustomRepo.AvailabilityRequest>> captor =
                ArgumentCaptor.forClass(List.class);
        verify(customRepository, times(1)).findAvailableInventories(eq(CONTEXT), captor.capture());
        assertThat(captor.getValue()).extracting(
                SerialInventoryCustomRepo.AvailabilityRequest::quantity)
                .containsExactly(2, 1);
    }

    @Test
    void thieuTonTaiBatKyLotNaoPhaiDungToanBoGiaoDich() {
        InvTransaction transaction = InvTransaction.builder()
                .id(200L).companyId(137L).itemId(300L)
                .quantity(BigDecimal.valueOf(2)).build();
        Item item = Item.builder().id(300L).companyId(137L)
                .serialRequired(true).build();
        LotTransaction lot = lot(401L, 200L, 40L, 2);
        when(lotTransactionRepository.findAllByCompanyIdAndInvTransactionIdIn(
                137L, Set.of(200L))).thenReturn(List.of(lot));
        when(customRepository.findAvailableInventories(
                eq(CONTEXT), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn(List.of(inventory(501L, 40L)));

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.selectByTransactions(
                        CONTEXT, List.of(transaction), Map.of(300L, item)));

        assertEquals(ValidationCode.serial_validate_not_enough_inventory.getCode(),
                exception.getCode());
    }

    @Test
    void duyetDungSerialDaGiuVaKiemTraLaiDungViTriLot() {
        InvTransaction transaction = InvTransaction.builder()
                .id(200L).companyId(137L).itemId(300L)
                .quantity(BigDecimal.valueOf(2)).build();
        Item item = Item.builder().id(300L).companyId(137L)
                .serialRequired(true).build();
        when(lotTransactionRepository.findAllByCompanyIdAndInvTransactionIdIn(
                137L, Set.of(200L))).thenReturn(List.of(lot(401L, 200L, 40L, 2)));
        List<SerialInventory> inventories = List.of(
                inventory(501L, 40L), inventory(502L, 40L));
        List<InvTransactionSerial> reservations = inventories.stream()
                .map(inventory -> reservation(transaction, inventory)).toList();

        Map<Long, List<SerialInventory>> result = service.selectReservedByTransactions(
                CONTEXT, List.of(transaction), Map.of(300L, item),
                reservations, inventories);

        assertThat(result.get(200L)).extracting(SerialInventory::getId)
                .containsExactly(501L, 502L);
    }

    @Test
    void duyetDungNeuViTriSerialDaKhacReservation() {
        InvTransaction transaction = InvTransaction.builder()
                .id(200L).companyId(137L).itemId(300L)
                .quantity(BigDecimal.ONE).build();
        Item item = Item.builder().id(300L).companyId(137L)
                .serialRequired(true).build();
        when(lotTransactionRepository.findAllByCompanyIdAndInvTransactionIdIn(
                137L, Set.of(200L))).thenReturn(List.of(lot(401L, 200L, 40L, 1)));
        SerialInventory movedInventory = inventory(501L, 41L);
        InvTransactionSerial reservation = InvTransactionSerial.builder()
                .id(601L).companyId(137L).headerId(100L).transactionId(200L)
                .serialId(movedInventory.getSerialId()).itemId(300L)
                .lotId(40L).siteId(10L).warehouseId(20L).locationId(30L)
                .quantity(BigDecimal.ONE).state("DRAFT").build();

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.selectReservedByTransactions(
                        CONTEXT, List.of(transaction), Map.of(300L, item),
                        List.of(reservation), List.of(movedInventory)));

        assertEquals(ValidationCode.serial_validate_inventory_position_changed.getCode(),
                exception.getCode());
    }

    private LotTransaction lot(Long id, Long transactionId, Long lotId, int quantity) {
        return LotTransaction.builder()
                .id(id).companyId(137L).invTransactionId(transactionId).itemId(300L)
                .lotId(lotId).siteId(10L).warehouseId(20L).locationId(30L)
                .quantity(BigDecimal.valueOf(quantity)).build();
    }

    private SerialInventory inventory(Long id, Long lotId) {
        return SerialInventory.builder()
                .id(id).companyId(137L).serialId(id + 1_000).itemId(300L)
                .lotId(lotId).siteId(10L).warehouseId(20L).locationId(30L)
                .quantity(BigDecimal.ONE).state("AVAILABLE").build();
    }

    private InvTransactionSerial reservation(
            InvTransaction transaction,
            SerialInventory inventory
    ) {
        return InvTransactionSerial.builder()
                .id(inventory.getId() + 10_000L).companyId(137L).headerId(100L)
                .transactionId(transaction.getId()).serialId(inventory.getSerialId())
                .itemId(transaction.getItemId()).lotId(inventory.getLotId())
                .siteId(inventory.getSiteId()).warehouseId(inventory.getWarehouseId())
                .locationId(inventory.getLocationId()).quantity(BigDecimal.ONE)
                .state("DRAFT").build();
    }
}
