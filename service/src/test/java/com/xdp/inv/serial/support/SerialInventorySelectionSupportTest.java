package com.xdp.inv.serial.support;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.Serial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.AvailabilityRequest;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SerialDTO;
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
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SerialInventorySelectionSupportTest {

    private static final RequestContext CONTEXT = RequestContext.of(137L, "test");

    @Mock InvTransactionRepo transactionRepository;
    @Mock MdInventoryCatalog mdCatalog;
    @Mock LotTransactionRepo lotTransactionRepository;
    @Mock LotMasterRepo lotMasterRepository;
    @Mock SerialInventoryCustomRepo customRepository;
    @Mock SerialRepo serialRepository;
    @Mock SerialInventoryRepo serialInventoryRepository;

    SerialInventorySelectionSupport support;

    @BeforeEach
    void setUp() {
        SerialTransactionSupport transactionSupport = new SerialTransactionSupport(
                transactionRepository, mdCatalog);
        support = new SerialInventorySelectionSupport(
                transactionSupport, lotTransactionRepository, lotMasterRepository, customRepository,
                serialRepository, serialInventoryRepository);
    }

    @Test
    void nhieuLotDuocChonTrongMotLanDocVaKhongTaiThuaSerial() {
        InvTransaction transaction = InvTransaction.builder()
                .id(200L).companyId(137L).itemId(300L)
                .quantity(BigDecimal.valueOf(3)).build();
        ItemDTO item = ItemDTO.builder().id(300L).companyId(137L)
                .serialRequired(true).build();
        LotTransaction firstLot = lot(401L, 200L, 40L, 2);
        LotTransaction secondLot = lot(402L, 200L, 41L, 1);
        when(lotTransactionRepository.findAllByCompanyIdAndInvTransactionIdIn(
                137L, Set.of(200L))).thenReturn(List.of(firstLot, secondLot));
        List<SerialInventory> inventories = List.of(
                inventory(501L, 40L), inventory(502L, 40L), inventory(503L, 41L));
        when(customRepository.findAvailableInventories(eq(CONTEXT), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn(inventories);

        Map<Long, List<SerialInventory>> result = support.selectByTransactions(
                CONTEXT, List.of(transaction), Map.of(300L, item));

        assertThat(result.get(200L)).extracting(SerialInventory::getId)
                .containsExactly(501L, 502L, 503L);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AvailabilityRequest>> captor =
                ArgumentCaptor.forClass(List.class);
        verify(customRepository, times(1)).findAvailableInventories(eq(CONTEXT), captor.capture());
        assertThat(captor.getValue()).extracting(
                AvailabilityRequest::quantity)
                .containsExactly(2, 1);
    }

    @Test
    void thieuTonTaiBatKyLotNaoPhaiDungToanBoGiaoDich() {
        InvTransaction transaction = InvTransaction.builder()
                .id(200L).companyId(137L).itemId(300L)
                .quantity(BigDecimal.valueOf(2)).build();
        ItemDTO item = ItemDTO.builder().id(300L).companyId(137L)
                .serialRequired(true).build();
        LotTransaction lot = lot(401L, 200L, 40L, 2);
        when(lotTransactionRepository.findAllByCompanyIdAndInvTransactionIdIn(
                137L, Set.of(200L))).thenReturn(List.of(lot));
        when(customRepository.findAvailableInventories(
                eq(CONTEXT), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn(List.of(inventory(501L, 40L)));

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> support.selectByTransactions(
                        CONTEXT, List.of(transaction), Map.of(300L, item)));

        assertEquals(ValidationCode.serial_validate_not_enough_inventory.getCode(),
                exception.getCode());
    }

    @Test
    void duyetDungSerialDaGiuVaKiemTraLaiDungViTriLot() {
        InvTransaction transaction = InvTransaction.builder()
                .id(200L).companyId(137L).itemId(300L)
                .quantity(BigDecimal.valueOf(2)).build();
        ItemDTO item = ItemDTO.builder().id(300L).companyId(137L)
                .serialRequired(true).build();
        when(lotTransactionRepository.findAllByCompanyIdAndInvTransactionIdIn(
                137L, Set.of(200L))).thenReturn(List.of(lot(401L, 200L, 40L, 2)));
        List<SerialInventory> inventories = List.of(
                inventory(501L, 40L), inventory(502L, 40L));
        List<SerialTransaction> reservations = inventories.stream()
                .map(inventory -> reservation(transaction, inventory)).toList();

        Map<Long, List<SerialInventory>> result = support.selectReservedByTransactions(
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
        ItemDTO item = ItemDTO.builder().id(300L).companyId(137L)
                .serialRequired(true).build();
        when(lotTransactionRepository.findAllByCompanyIdAndInvTransactionIdIn(
                137L, Set.of(200L))).thenReturn(List.of(lot(401L, 200L, 40L, 1)));
        SerialInventory movedInventory = inventory(501L, 41L);
        SerialTransaction reservation = SerialTransaction.builder()
                .id(601L).companyId(137L).headerId(100L).transactionId(200L)
                .serialId(movedInventory.getSerialId()).itemId(300L)
                .lotId(40L).siteId(10L).warehouseId(20L).locationId(30L)
                .quantity(BigDecimal.ONE).state("DRAFT").build();

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> support.selectReservedByTransactions(
                        CONTEXT, List.of(transaction), Map.of(300L, item),
                        List.of(reservation), List.of(movedInventory)));

        assertEquals(ValidationCode.serial_validate_inventory_position_changed.getCode(),
                exception.getCode());
    }

    @Test
    void kiemKeGiamGiuDungSerialVatLyDaChon() {
        InvTransaction transaction = InvTransaction.builder()
                .id(200L).companyId(137L).itemId(300L)
                .quantity(BigDecimal.ONE).build();
        ItemDTO item = ItemDTO.builder().id(300L).code("ITEM-01").companyId(137L)
                .serialRequired(true).build();
        when(lotTransactionRepository.findAllByCompanyIdAndInvTransactionIdIn(
                137L, Set.of(200L))).thenReturn(List.of(lot(401L, 200L, 40L, 1)));
        Serial serial = Serial.builder().id(1_501L).companyId(137L).itemId(300L)
                .serialCode("SN001").state("ACTIVE").build();
        SerialInventory inventory = inventory(501L, 40L);
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                137L, Set.of("SN001"))).thenReturn(List.of(serial));
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                137L, Set.of(1_501L))).thenReturn(List.of(inventory));
        SerialDTO requested = SerialDTO.builder().itemCode(" item-01 ")
                .serialCode(" sn001 ").transactionCheckId(200L).build();

        Map<Long, List<SerialInventory>> result = support.selectRequestedByTransactions(
                CONTEXT, List.of(transaction), Map.of(300L, item), List.of(requested));

        assertThat(result.get(200L)).containsExactly(inventory);
        assertThat(requested.getItemCode()).isEqualTo("ITEM-01");
        assertThat(requested.getSerialCode()).isEqualTo("SN001");
        verify(customRepository, org.mockito.Mockito.never())
                .findAvailableInventories(eq(CONTEXT), org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void coTheQuetMaNhaCungCapDeChonDungSerialTon() {
        InvTransaction transaction = InvTransaction.builder()
                .id(200L).companyId(137L).itemId(300L)
                .quantity(BigDecimal.ONE).build();
        ItemDTO item = ItemDTO.builder().id(300L).code("ITEM-01").companyId(137L)
                .serialRequired(true).build();
        when(lotTransactionRepository.findAllByCompanyIdAndInvTransactionIdIn(
                137L, Set.of(200L))).thenReturn(List.of(lot(401L, 200L, 40L, 1)));
        Serial serial = Serial.builder().id(1_501L).companyId(137L).itemId(300L)
                .serialCode("SERIAL-000001").supplierSerialCode("IMEI-001")
                .state("ACTIVE").build();
        SerialInventory inventory = inventory(501L, 40L);
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                137L, Set.of("IMEI-001"))).thenReturn(List.of(serial));
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                137L, Set.of(1_501L))).thenReturn(List.of(inventory));
        SerialDTO requested = SerialDTO.builder().itemCode("ITEM-01")
                .supplierSerialCode(" imei-001 ").transactionCheckId(200L).build();

        Map<Long, List<SerialInventory>> result = support.selectRequestedByTransactions(
                CONTEXT, List.of(transaction), Map.of(300L, item), List.of(requested));

        assertThat(result.get(200L)).containsExactly(inventory);
        assertThat(requested.getSupplierSerialCode()).isEqualTo("IMEI-001");
    }

    @Test
    void tuChoiMaQuetMoHoGiuaMaNoiBoVaMaNhaCungCap() {
        InvTransaction transaction = InvTransaction.builder()
                .id(200L).companyId(137L).itemId(300L)
                .quantity(BigDecimal.ONE).build();
        ItemDTO item = ItemDTO.builder().id(300L).code("ITEM-01").companyId(137L)
                .serialRequired(true).build();
        when(lotTransactionRepository.findAllByCompanyIdAndInvTransactionIdIn(
                137L, Set.of(200L))).thenReturn(List.of(lot(401L, 200L, 40L, 1)));
        Serial byInternalCode = Serial.builder().id(1_501L).companyId(137L).itemId(300L)
                .serialCode("SCAN-001").state("ACTIVE").build();
        Serial bySupplierCode = Serial.builder().id(1_502L).companyId(137L).itemId(300L)
                .serialCode("SERIAL-000002").supplierSerialCode("SCAN-001")
                .state("ACTIVE").build();
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                137L, Set.of("SCAN-001"))).thenReturn(List.of(byInternalCode, bySupplierCode));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> support.selectRequestedByTransactions(
                        CONTEXT, List.of(transaction), Map.of(300L, item),
                        List.of(SerialDTO.builder().serialCode("SCAN-001").build())));

        assertEquals(ValidationCode.serial_validate_selection_serial_code_duplicate.getCode(),
                exception.getCode());
    }

    @Test
    void danhSachVatLyTrungMaBiChanTruocKhiQuery() {
        InvTransaction transaction = InvTransaction.builder()
                .id(200L).companyId(137L).itemId(300L)
                .quantity(BigDecimal.valueOf(2)).build();
        ItemDTO item = ItemDTO.builder().id(300L).code("ITEM-01").companyId(137L)
                .serialRequired(true).build();
        when(lotTransactionRepository.findAllByCompanyIdAndInvTransactionIdIn(
                137L, Set.of(200L))).thenReturn(List.of(lot(401L, 200L, 40L, 2)));
        List<SerialDTO> requested = List.of(
                SerialDTO.builder().serialCode("SN001").build(),
                SerialDTO.builder().serialCode(" sn001 ").build());

        BusinessException exception = assertThrows(BusinessException.class,
                () -> support.selectRequestedByTransactions(
                        CONTEXT, List.of(transaction), Map.of(300L, item), requested));

        assertEquals(ValidationCode.serial_validate_selection_serial_code_duplicate.getCode(),
                exception.getCode());
        verify(serialRepository, org.mockito.Mockito.never())
                .findByCompanyIdAndNormalizedAnySerialCodeIn(
                        eq(137L), org.mockito.ArgumentMatchers.anySet());
    }

    @Test
    void serialVatLySaiLotBiChan() {
        InvTransaction transaction = InvTransaction.builder()
                .id(200L).companyId(137L).itemId(300L)
                .quantity(BigDecimal.ONE).build();
        ItemDTO item = ItemDTO.builder().id(300L).code("ITEM-01").companyId(137L)
                .serialRequired(true).build();
        when(lotTransactionRepository.findAllByCompanyIdAndInvTransactionIdIn(
                137L, Set.of(200L))).thenReturn(List.of(lot(401L, 200L, 40L, 1)));
        Serial serial = Serial.builder().id(1_501L).companyId(137L).itemId(300L)
                .serialCode("SN001").state("ACTIVE").build();
        SerialInventory inventory = inventory(501L, 99L);
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                137L, Set.of("SN001"))).thenReturn(List.of(serial));
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                137L, Set.of(1_501L))).thenReturn(List.of(inventory));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> support.selectRequestedByTransactions(
                        CONTEXT, List.of(transaction), Map.of(300L, item),
                        List.of(SerialDTO.builder().serialCode("SN001").build())));

        assertEquals(ValidationCode.serial_validate_selection_position_mismatch.getCode(),
                exception.getCode());
    }

    @Test
    void dieuChuyenGiuDungSerialDichDanhTaiSourceLot() {
        InvTransaction transaction = InvTransaction.builder()
                .id(200L).invHeaderId(100L).companyId(137L).itemId(300L)
                .quantity(BigDecimal.ONE).build();
        ItemDTO item = ItemDTO.builder().id(300L).code("ITEM-01").companyId(137L)
                .serialRequired(true).build();
        LotTransaction source = lot(401L, 200L, 40L, 1);
        Serial serial = Serial.builder().id(1_501L).companyId(137L).itemId(300L)
                .serialCode("SN001").state("ACTIVE").build();
        SerialInventory inventory = inventory(501L, 40L);
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                137L, Set.of("SN001"))).thenReturn(List.of(serial));
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                137L, Set.of(1_501L))).thenReturn(List.of(inventory));
        when(transactionRepository.findByCompanyIdAndInvHeaderId(137L, 100L))
                .thenReturn(Stream.of(transaction));
        when(mdCatalog.itemsByIds(any(), eq(Set.of(300L))))
                .thenReturn(Map.of(item.getId(), item));
        when(lotMasterRepository.findAllByCompanyIdAndIdIn(137L, Set.of(40L)))
                .thenReturn(List.of(LotMaster.builder().id(40L).companyId(137L)
                        .code("LOT-40").build()));
        SerialDTO requested = SerialDTO.builder().itemCode(" item-01 ")
                .serialCode(" sn001 ").lotCode(" lot-40 ")
                .transactionCheckId(200L).build();

        Map<Long, List<SerialInventory>> result = support.selectRequestedByTransferLots(
                CONTEXT, List.of(source), List.of(requested));

        assertThat(result.get(401L)).containsExactly(inventory);
        assertThat(requested.getItemCode()).isEqualTo("ITEM-01");
        assertThat(requested.getSerialCode()).isEqualTo("SN001");
        assertThat(requested.getLotCode()).isEqualTo("LOT-40");
    }

    @Test
    void dieuChuyenTuChoiSerialCuaHangHoaKhac() {
        InvTransaction transaction = InvTransaction.builder()
                .id(200L).invHeaderId(100L).companyId(137L).itemId(300L)
                .quantity(BigDecimal.ONE).build();
        ItemDTO item = ItemDTO.builder().id(300L).code("ITEM-01").companyId(137L)
                .serialRequired(true).build();
        LotTransaction source = lot(401L, 200L, 40L, 1);
        Serial serial = Serial.builder().id(1_501L).companyId(137L).itemId(999L)
                .serialCode("SN-WRONG").state("ACTIVE").build();
        SerialInventory inventory = SerialInventory.builder()
                .id(501L).companyId(137L).serialId(1_501L).itemId(999L)
                .lotId(40L).siteId(10L).warehouseId(20L).locationId(30L)
                .quantity(BigDecimal.ONE).state("AVAILABLE").build();
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                137L, Set.of("SN-WRONG"))).thenReturn(List.of(serial));
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                137L, Set.of(1_501L))).thenReturn(List.of(inventory));
        when(transactionRepository.findByCompanyIdAndInvHeaderId(137L, 100L))
                .thenReturn(Stream.of(transaction));
        when(mdCatalog.itemsByIds(any(), eq(Set.of(300L))))
                .thenReturn(Map.of(item.getId(), item));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> support.selectRequestedByTransferLots(
                        CONTEXT, List.of(source), List.of(SerialDTO.builder()
                                .itemCode("ITEM-01").serialCode("SN-WRONG")
                                .transactionCheckId(200L).build())));

        assertEquals(ValidationCode.serial_validate_selection_item_mismatch.getCode(),
                exception.getCode());
    }

    @Test
    void dieuChuyenTuChoiSerialKhongThuocLotNguoiDungGui() {
        InvTransaction transaction = InvTransaction.builder()
                .id(200L).invHeaderId(100L).companyId(137L).itemId(300L)
                .quantity(BigDecimal.ONE).build();
        ItemDTO item = ItemDTO.builder().id(300L).code("ITEM-01").companyId(137L)
                .serialRequired(true).build();
        LotTransaction source = lot(401L, 200L, 40L, 1);
        Serial serial = Serial.builder().id(1_501L).companyId(137L).itemId(300L)
                .serialCode("SN001").state("ACTIVE").build();
        SerialInventory inventory = inventory(501L, 40L);
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                137L, Set.of("SN001"))).thenReturn(List.of(serial));
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                137L, Set.of(1_501L))).thenReturn(List.of(inventory));
        when(lotMasterRepository.findAllByCompanyIdAndIdIn(137L, Set.of(40L)))
                .thenReturn(List.of(LotMaster.builder().id(40L).companyId(137L)
                        .code("LOT-40").build()));
        when(transactionRepository.findByCompanyIdAndInvHeaderId(137L, 100L))
                .thenReturn(Stream.of(transaction));
        when(mdCatalog.itemsByIds(any(), eq(Set.of(300L))))
                .thenReturn(Map.of(item.getId(), item));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> support.selectRequestedByTransferLots(
                        CONTEXT, List.of(source), List.of(SerialDTO.builder()
                                .itemCode("ITEM-01").serialCode("SN001")
                                .lotCode("LOT-OTHER").transactionCheckId(200L).build())));

        assertEquals(ValidationCode.serial_validate_selection_position_mismatch.getCode(),
                exception.getCode());
    }

    private LotTransaction lot(Long id, Long transactionId, Long lotId, int quantity) {
        return LotTransaction.builder()
                .id(id).companyId(137L).invHeaderId(100L)
                .invTransactionId(transactionId).itemId(300L)
                .lotId(lotId).siteId(10L).warehouseId(20L).locationId(30L)
                .quantity(BigDecimal.valueOf(quantity)).build();
    }

    private SerialInventory inventory(Long id, Long lotId) {
        return SerialInventory.builder()
                .id(id).companyId(137L).serialId(id + 1_000).itemId(300L)
                .lotId(lotId).siteId(10L).warehouseId(20L).locationId(30L)
                .quantity(BigDecimal.ONE).state("AVAILABLE").build();
    }

    private SerialTransaction reservation(
            InvTransaction transaction,
            SerialInventory inventory
    ) {
        return SerialTransaction.builder()
                .id(inventory.getId() + 10_000L).companyId(137L).headerId(100L)
                .transactionId(transaction.getId()).serialId(inventory.getSerialId())
                .itemId(transaction.getItemId()).lotId(inventory.getLotId())
                .siteId(inventory.getSiteId()).warehouseId(inventory.getWarehouseId())
                .locationId(inventory.getLocationId()).quantity(BigDecimal.ONE)
                .state("DRAFT").build();
    }
}
