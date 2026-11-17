package com.xdp.inv.serial.handler.import_data;

import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.handler.import_data.dto.ImportSerials;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.Serial;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.support.SerialCodeGenerationSupport;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.inv.serial.support.SupplierSerialSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SerialDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SerialImportHandlerMasterTest {

    @Mock SerialTransactionSupport transactionSupport;
    @Mock InvHeaderRepo headerRepository;
    @Mock MdInventoryCatalog mdCatalog;
    @Mock SerialTransactionRepo serialTransactionRepository;
    @Mock SerialRepo serialRepository;
    @Mock SerialInventoryCustomRepo customRepository;
    @Mock SerialReservationSupport reservationSupport;
    @Mock EntityManager entityManager;
    @Mock SupplierSerialSupport supplierSerialSupport;
    @Mock SerialCodeGenerationSupport codeGenerationSupport;

    @Test
    void importNamNghinMasterSupplierBangMotBatchVaChuaGanChungTu() {
        SerialImportHandler handler = handler();
        ItemDTO item = ItemDTO.builder().id(10L).code("PHONE-01").serialRequired(true)
                .serialSupplierRequired(true).build();
        List<SerialDTO> rows = IntStream.range(0, 5_000)
                .<SerialDTO>mapToObj(index -> SerialDTO.builder()
                        .itemCode(" phone-01 ").supplierSerialCode(" sup-" + index + " ").build())
                .toList();
        when(mdCatalog.itemsByCodes(any(), eq(Set.of("PHONE-01"))))
                .thenReturn(Map.of(item.getCode(), item));
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                eq(137L), any())).thenReturn(List.of());
        when(codeGenerationSupport.generate(any(RequestContext.class), eq(5_000)))
                .thenReturn(IntStream.range(0, 5_000)
                        .mapToObj(index -> "SERIAL-" + index).toList());
        ImportSerials request = new ImportSerials();
        request.setSerials(rows);

        var result = handler.importData(RequestContext.of(137L, "tester"), request);

        assertThat(result.isSuccess()).isTrue();
        ArgumentCaptor<List<Serial>> captor = ArgumentCaptor.forClass(List.class);
        verify(customRepository, times(1)).insertSerials(any(), captor.capture());
        assertThat(captor.getValue()).hasSize(5_000).allSatisfy(serial -> {
            assertThat(serial.getSourceType()).isEqualTo("supplier");
            assertThat(serial.getSourceTransactionId()).isNull();
            assertThat(serial.getState()).isEqualTo("DRAFT");
            assertThat(serial.getSerialCode()).startsWith("SERIAL-");
            assertThat(serial.getSupplierSerialCode()).startsWith("SUP-");
        });
        assertThat(captor.getValue().getFirst().getSerialCode()).isEqualTo("SERIAL-0");
        assertThat(captor.getValue().getFirst().getSupplierSerialCode()).isEqualTo("SUP-0");
        verify(codeGenerationSupport, times(1)).generate(any(), eq(5_000));
    }

    @Test
    void importContractMoiTachMaNoiBoVaMaNhaCungCap() {
        SerialImportHandler handler = handler();
        ItemDTO item = ItemDTO.builder().id(10L).code("PHONE-01").serialRequired(true)
                .serialSupplierRequired(true).build();
        SerialDTO row = SerialDTO.builder().itemCode(" phone-01 ")
                .supplierSerialCode(" imei-001 ").build();
        when(mdCatalog.itemsByCodes(any(), eq(Set.of("PHONE-01"))))
                .thenReturn(Map.of(item.getCode(), item));
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                137L, Set.of("IMEI-001"))).thenReturn(List.of());
        when(codeGenerationSupport.generate(any(RequestContext.class), eq(1)))
                .thenReturn(List.of("SERIAL-000001"));
        ImportSerials request = new ImportSerials();
        request.setSerials(List.of(row));

        var result = handler.importData(RequestContext.of(137L, "tester"), request);

        assertThat(result.isSuccess()).isTrue();
        ArgumentCaptor<List<Serial>> captor = ArgumentCaptor.forClass(List.class);
        verify(customRepository).insertSerials(any(), captor.capture());
        assertThat(captor.getValue()).singleElement().satisfies(serial -> {
            assertThat(serial.getSerialCode()).isEqualTo("SERIAL-000001");
            assertThat(serial.getSupplierSerialCode()).isEqualTo("IMEI-001");
        });
    }

    @Test
    void importVanNhanAliasSerialCodeCuaUiCuNhungKhongDungLamMaNoiBo() {
        SerialImportHandler handler = handler();
        ItemDTO item = ItemDTO.builder().id(10L).code("PHONE-01").serialRequired(true)
                .serialSupplierRequired(true).build();
        SerialDTO row = SerialDTO.builder().itemCode("PHONE-01")
                .serialCode("IMEI-LEGACY-001").build();
        when(mdCatalog.itemsByCodes(any(), eq(Set.of("PHONE-01"))))
                .thenReturn(Map.of(item.getCode(), item));
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                137L, Set.of("IMEI-LEGACY-001"))).thenReturn(List.of());
        when(codeGenerationSupport.generate(any(RequestContext.class), eq(1)))
                .thenReturn(List.of("SERIAL-000002"));
        ImportSerials request = new ImportSerials();
        request.setSerials(List.of(row));

        handler.importData(RequestContext.of(137L, "tester"), request);

        ArgumentCaptor<List<Serial>> captor = ArgumentCaptor.forClass(List.class);
        verify(customRepository).insertSerials(any(), captor.capture());
        assertThat(captor.getValue()).singleElement().satisfies(serial -> {
            assertThat(serial.getSerialCode()).isEqualTo("SERIAL-000002");
            assertThat(serial.getSupplierSerialCode()).isEqualTo("IMEI-LEGACY-001");
        });
    }

    @Test
    void importItemKhongQuanLySerialBiChanTruocKhiCapMaNoiBo() {
        SerialImportHandler handler = handler();
        ItemDTO item = ItemDTO.builder().id(10L).code("XOAI").serialRequired(false)
                .serialSupplierRequired(false).build();
        when(mdCatalog.itemsByCodes(any(), eq(Set.of("XOAI"))))
                .thenReturn(Map.of(item.getCode(), item));
        ImportSerials request = new ImportSerials();
        request.setSerials(List.of(SerialDTO.builder()
                .itemCode("XOAI").supplierSerialCode("CCCCC").build()));

        ImportResult result = handler.importData(RequestContext.of(137L, "tester"), request);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getErrors().getRows()).containsOnlyKeys(1L);
        assertThat(result.getErrors().getRows().get(1L)).singleElement()
                .satisfies(message -> assertThat(message.getField()).isEqualTo("itemCode"));
        verify(codeGenerationSupport, never()).generate(any(), any(Integer.class));
        verify(customRepository, never()).insertSerials(any(), any());
    }

    @Test
    void importItemDungSerialHeThongBiChanTruocKhiCapMaNoiBo() {
        SerialImportHandler handler = handler();
        ItemDTO item = ItemDTO.builder().id(10L).code("PHONE-01").serialRequired(true)
                .serialSupplierRequired(false).build();
        when(mdCatalog.itemsByCodes(any(), eq(Set.of("PHONE-01"))))
                .thenReturn(Map.of(item.getCode(), item));
        ImportSerials request = new ImportSerials();
        request.setSerials(List.of(SerialDTO.builder()
                .itemCode("PHONE-01").supplierSerialCode("CCCCC").build()));

        ImportResult result = handler.importData(RequestContext.of(137L, "tester"), request);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getErrors().getRows()).containsOnlyKeys(1L);
        assertThat(result.getErrors().getRows().get(1L)).singleElement()
                .satisfies(message -> assertThat(message.getField()).isEqualTo("itemCode"));
        verify(codeGenerationSupport, never()).generate(any(), any(Integer.class));
        verify(customRepository, never()).insertSerials(any(), any());
    }

    @Test
    void importTraVeTatCaLoiTheoDungCheckIdUiVaKhongGhiDuLieu() {
        SerialImportHandler handler = handler();
        ImportSerials request = new ImportSerials();
        request.setSerials(List.of(
                SerialDTO.builder().checkId(701L).itemCode(" ")
                        .supplierSerialCode("BAD CODE").build(),
                SerialDTO.builder().checkId(909L).itemCode("MISSING")
                        .supplierSerialCode("SUP-02").build()));
        when(mdCatalog.itemsByCodes(any(), eq(Set.of("MISSING"))))
                .thenReturn(Map.of());

        ImportResult result = handler.importData(RequestContext.of(137L, "tester"), request);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getSuccessCount()).isZero();
        assertThat(result.getErrors().getRows()).containsOnlyKeys(701L, 909L);
        assertThat(result.getErrors().getRows().get(701L))
                .extracting("field").containsExactlyInAnyOrder("itemCode", "supplierSerialCode");
        assertThat(result.getErrors().getRows().get(909L))
                .extracting("field").containsExactly("itemCode");
        verify(serialRepository, never())
                .findByCompanyIdAndNormalizedAnySerialCodeIn(any(), any());
        verify(codeGenerationSupport, never()).generate(any(), any(Integer.class));
        verify(customRepository, never()).insertSerials(any(), any());
    }

    @Test
    void importFallbackCheckIdTheoIdSauDoTheoSoThuTuDong() {
        SerialImportHandler handler = handler();
        ImportSerials request = new ImportSerials();
        request.setSerials(List.of(
                SerialDTO.builder().id(88L).itemCode("").supplierSerialCode("SUP-01").build(),
                SerialDTO.builder().itemCode("").supplierSerialCode("SUP-02").build()));

        ImportResult result = handler.importData(RequestContext.of(137L, "tester"), request);

        assertThat(result.getErrors().getRows()).containsOnlyKeys(88L, 2L);
        assertThat(request.getSerials().get(0).getCheckId()).isEqualTo(88L);
        assertThat(request.getSerials().get(1).getCheckId()).isEqualTo(2L);
        verify(mdCatalog, never()).itemsByCodes(any(), any());
        verify(codeGenerationSupport, never()).generate(any(), any(Integer.class));
    }

    @Test
    void importHaiDongTrungSupplierCodeDanhDauCaHaiDong() {
        SerialImportHandler handler = handler();
        ImportSerials request = new ImportSerials();
        request.setSerials(List.of(
                SerialDTO.builder().checkId(11L).itemCode("PHONE-01")
                        .supplierSerialCode(" DUP-01 ").build(),
                SerialDTO.builder().checkId(12L).itemCode("PHONE-01")
                        .supplierSerialCode("dup-01").build()));

        ImportResult result = handler.importData(RequestContext.of(137L, "tester"), request);

        assertThat(result.getErrors().getRows()).containsOnlyKeys(11L, 12L);
        assertThat(result.getErrors().getRows().values())
                .allSatisfy(messages -> assertThat(messages).singleElement()
                        .satisfies(message -> assertThat(message.getField())
                                .isEqualTo("supplierSerialCode")));
        verify(mdCatalog, never()).itemsByCodes(any(), any());
        verify(codeGenerationSupport, never()).generate(any(), any(Integer.class));
        verify(customRepository, never()).insertSerials(any(), any());
    }

    @Test
    void importDongNullTraLoiTheoSoThuTu() {
        SerialImportHandler handler = handler();
        ImportSerials request = new ImportSerials();
        java.util.ArrayList<SerialDTO> rows = new java.util.ArrayList<>();
        rows.add(null);
        request.setSerials(rows);

        ImportResult result = handler.importData(RequestContext.of(137L, "tester"), request);

        assertThat(result.getErrors().getRows()).containsOnlyKeys(1L);
        assertThat(result.getErrors().getRows().get(1L)).singleElement()
                .satisfies(message -> assertThat(message.getField()).isEqualTo("row"));
        verify(mdCatalog, never()).itemsByCodes(any(), any());
        verify(serialRepository, never())
                .findByCompanyIdAndNormalizedAnySerialCodeIn(any(), any());
    }

    @Test
    void importCheckIdTrungNhauLaLoiRequestTrucTiep() {
        SerialImportHandler handler = handler();
        ImportSerials request = new ImportSerials();
        request.setSerials(List.of(
                SerialDTO.builder().checkId(5L).itemCode("PHONE-01")
                        .supplierSerialCode("SUP-01").build(),
                SerialDTO.builder().checkId(5L).itemCode("PHONE-01")
                        .supplierSerialCode("SUP-02").build()));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> handler.importData(RequestContext.of(137L, "tester"), request));

        assertEquals(ValidationCode.invalid_request.getCode(), exception.getCode());
        verify(mdCatalog, never()).itemsByCodes(any(), any());
        verify(codeGenerationSupport, never()).generate(any(), any(Integer.class));
    }

    private SerialImportHandler handler() {
        return new SerialImportHandler(transactionSupport, headerRepository, mdCatalog,
                serialTransactionRepository, serialRepository, customRepository,
                reservationSupport, entityManager, supplierSerialSupport,
                codeGenerationSupport);
    }
}
