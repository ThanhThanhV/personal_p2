package com.xdp.inv.serial.handler.transformation;

import com.xdp.inv.dto.request.SerialMergeRequest;
import com.xdp.inv.dto.request.SerialReplacementRequest;
import com.xdp.inv.dto.request.SerialSplitRequest;
import com.xdp.inv.model.Serial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.repository.LatestActiveSerialTransaction;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.support.SerialCodeGenerationSupport;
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
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SerialTransformationHandlerTest {

    private static final RequestContext CONTEXT = RequestContext.of(137L, "tester");

    @Mock SerialRepo serialRepository;
    @Mock SerialInventoryRepo inventoryRepository;
    @Mock SerialTransactionRepo transactionRepository;
    @Mock SerialInventoryCustomRepo customRepository;
    @Mock SerialCodeGenerationSupport codeGenerationSupport;

    SerialTransformationHandler handler;

    @BeforeEach
    void setUp() {
        handler = new SerialTransformationHandler(serialRepository, inventoryRepository,
                transactionRepository, customRepository, codeGenerationSupport);
    }

    @Test
    void replaceBaoToanViTriVaGhiHaiDauQuanHeTrongMotBatch() {
        Serial source = serial(1L, "SERIAL-OLD", null, 10L);
        SerialInventory inventory = inventory(11L, source, 100L);
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                137L, Set.of("SERIAL-OLD"))).thenReturn(List.of(source));
        when(inventoryRepository.findByCompanyIdAndSerialId(137L, 1L))
                .thenReturn(Optional.of(inventory));
        when(transactionRepository.findByCompanyIdAndSerialIdInAndState(
                137L, Set.of(1L), "DRAFT")).thenReturn(List.of());
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                137L, Set.of("IMEI-NEW"))).thenReturn(List.of());
        when(codeGenerationSupport.generate(CONTEXT, 1))
                .thenReturn(List.of("SERIAL-NEW"));
        when(serialRepository.updateStateBySnapshot(
                137L, 1L, "ACTIVE", "REPLACED", 0L)).thenReturn(1);
        when(customRepository.deleteAvailableAtPositions(CONTEXT, List.of(inventory)))
                .thenReturn(1);
        SerialReplacementRequest request = new SerialReplacementRequest();
        request.setSourceSerialCode(" serial-old ");
        request.setReplacementSupplierSerialCode(" imei-new ");
        request.setReferenceCode(" rma-001 ");
        request.setReason(" Thay thiet bi loi ");

        var response = handler.replace(CONTEXT, request);

        assertThat(response.getTransformationType()).isEqualTo("REPLACE");
        assertThat(response.getSourceSerialCodes()).containsExactly("SERIAL-OLD");
        assertThat(response.getTargetSerialCodes()).containsExactly("SERIAL-NEW");
        ArgumentCaptor<List<SerialInventory>> inventoryCaptor = ArgumentCaptor.forClass(List.class);
        verify(customRepository).insertInventories(eq(CONTEXT), inventoryCaptor.capture());
        assertThat(inventoryCaptor.getValue()).singleElement().satisfies(target -> {
            assertThat(target.getSerialId()).isNotEqualTo(source.getId());
            assertThat(target.getItemId()).isEqualTo(source.getItemId());
            assertThat(target.getWarehouseId()).isEqualTo(100L);
        });
        ArgumentCaptor<List<SerialTransaction>> historyCaptor = ArgumentCaptor.forClass(List.class);
        verify(customRepository).insertSerialTransactions(eq(CONTEXT), historyCaptor.capture());
        assertThat(historyCaptor.getValue()).hasSize(2)
                .extracting(SerialTransaction::getRelationType)
                .containsExactly("SOURCE", "TARGET");
    }

    @Test
    void splitChiGhiQuanHeSauKhiNguonDaXuatVaDichDaNhap() {
        Serial source = serial(1L, "PARENT", null, 10L);
        Serial childOne = serial(2L, "CHILD-1", null, 20L);
        Serial childTwo = serial(3L, "CHILD-2", null, 20L);
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                eq(137L), any())).thenReturn(List.of(source, childOne, childTwo));
        when(transactionRepository.findByCompanyIdAndSerialIdInAndState(
                eq(137L), any(), eq("DRAFT"))).thenReturn(List.of());
        when(inventoryRepository.findByCompanyIdAndSerialIdIn(eq(137L), any()))
                .thenReturn(List.of(inventory(12L, childOne, 100L),
                        inventory(13L, childTwo, 100L)));
        when(transactionRepository.findLatestActiveBySerialIds(
                137L, Set.of(1L), "ACTIVE"))
                .thenReturn(List.of(latest(1L, "GI")));
        SerialSplitRequest request = new SerialSplitRequest();
        request.setSourceSerialCode("parent");
        request.setTargetSerialCodes(List.of("child-1", "child-2"));
        request.setReferenceCode("split-001");

        var response = handler.split(CONTEXT, request);

        assertThat(response.getTransformationType()).isEqualTo("SPLIT");
        ArgumentCaptor<List<SerialTransaction>> captor = ArgumentCaptor.forClass(List.class);
        verify(customRepository).insertSerialTransactions(eq(CONTEXT), captor.capture());
        assertThat(captor.getValue()).hasSize(4);
        verify(customRepository, never()).insertInventories(any(), any());
        verify(customRepository, never()).deleteAvailableAtPositions(any(), any());
    }

    @Test
    void mergeTuChoiNeuSerialDichChuaDuocNhapKho() {
        Serial sourceOne = serial(1L, "PART-1", null, 10L);
        Serial sourceTwo = serial(2L, "PART-2", null, 10L);
        Serial target = serial(3L, "KIT", null, 20L);
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                eq(137L), any())).thenReturn(List.of(sourceOne, sourceTwo, target));
        when(transactionRepository.findByCompanyIdAndSerialIdInAndState(
                eq(137L), any(), eq("DRAFT"))).thenReturn(List.of());
        when(inventoryRepository.findByCompanyIdAndSerialIdIn(eq(137L), any()))
                .thenReturn(List.of());
        when(transactionRepository.findLatestActiveBySerialIds(
                137L, Set.of(1L, 2L), "ACTIVE"))
                .thenReturn(List.of(latest(1L, "ADJ-OUT"), latest(2L, "GI")));
        SerialMergeRequest request = new SerialMergeRequest();
        request.setSourceSerialCodes(List.of("part-1", "part-2"));
        request.setTargetSerialCode("kit");
        request.setReferenceCode("merge-001");

        assertCode(ValidationCode.serial_validate_transformation_target_not_available,
                () -> handler.merge(CONTEXT, request));
        verify(customRepository, never()).insertSerialTransactions(any(), any());
    }

    @Test
    void maMoHoGiuaHaiNamespaceBiTuChoiTruocKhiThayDoiDuLieu() {
        Serial internal = serial(1L, "DUP-001", null, 10L);
        Serial supplier = serial(2L, "SERIAL-002", "DUP-001", 10L);
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                137L, Set.of("DUP-001"))).thenReturn(List.of(internal, supplier));
        SerialReplacementRequest request = new SerialReplacementRequest();
        request.setSourceSerialCode("dup-001");
        request.setReferenceCode("rma-001");

        assertCode(ValidationCode.serial_validate_transformation_serial_ambiguous,
                () -> handler.replace(CONTEXT, request));
        verify(customRepository, never()).insertSerials(any(), any());
    }

    @Test
    void referenceDaDungBiTuChoiTruocKhiDocVaGhiSerial() {
        when(customRepository.transformationReferenceExists(
                CONTEXT, "REPLACE", "RMA-001")).thenReturn(true);
        SerialReplacementRequest request = new SerialReplacementRequest();
        request.setSourceSerialCode("serial-old");
        request.setReferenceCode("rma-001");

        assertCode(ValidationCode.serial_validate_transformation_concurrent_changed,
                () -> handler.replace(CONTEXT, request));

        verify(serialRepository, never())
                .findByCompanyIdAndNormalizedAnySerialCodeIn(any(), any());
        verify(customRepository, never()).insertSerialTransactions(any(), any());
    }

    private Serial serial(Long id, String code, String supplierCode, Long itemId) {
        return Serial.builder().id(id).companyId(137L).itemId(itemId)
                .itemCode("ITEM-" + itemId).serialCode(code)
                .supplierSerialCode(supplierCode).state("ACTIVE").version(0L).build();
    }

    private SerialInventory inventory(Long id, Serial serial, Long warehouseId) {
        return SerialInventory.builder().id(id).companyId(137L).serialId(serial.getId())
                .itemId(serial.getItemId()).lotId(50L).siteId(60L)
                .warehouseId(warehouseId).locationId(70L).state("AVAILABLE")
                .quantity(BigDecimal.ONE).build();
    }

    private LatestActiveSerialTransaction latest(Long serialId, String transaction) {
        return new LatestActiveSerialTransaction() {
            public Long getSerialId() { return serialId; }
            public String getTransaction() { return transaction; }
        };
    }

    private void assertCode(ValidationCode code, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(code.getCode(), exception.getCode());
    }
}
