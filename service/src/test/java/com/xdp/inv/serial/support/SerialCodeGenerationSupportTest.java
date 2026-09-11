package com.xdp.inv.serial.support;

import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.EntityType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialGenCodeType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import com.xdp.inv.model.Serial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SerialCodeGenerationSupportTest {

    private static final RequestContext CONTEXT = RequestContext.of(137L, "test");

    private final SupportService supportService = mock(SupportService.class);
    private final SerialRepo serialRepository = mock(SerialRepo.class);
    private final SerialCodeGenerationSupport generationSupport =
            new SerialCodeGenerationSupport(supportService, serialRepository);

    @Test
    void sinhMotTramMaChiGoiMdMotLanVaChuanHoaMa() {
        List<String> generatedCodes = IntStream.rangeClosed(1, 100)
                .mapToObj(index -> "  serial-" + index + "  ")
                .toList();
        when(supportService.generateCodes(
                CONTEXT, SerialGenCodeType.SERIAL.getValue(), Map.of(), 100))
                .thenReturn(generatedCodes);

        List<String> result = generationSupport.generate(CONTEXT, 100);

        assertThat(result).hasSize(100);
        assertThat(result.getFirst()).isEqualTo("SERIAL-1");
        assertThat(result.getLast()).isEqualTo("SERIAL-100");
        verify(supportService, times(1)).generateCodes(
                CONTEXT, SerialGenCodeType.SERIAL.getValue(), Map.of(), 100);
        assertThat(EntityType.serial.getValue()).isEqualTo("serial");
        assertThat(SerialGenCodeType.SERIAL.getValue()).isEqualTo("SERIAL");
    }

    @Test
    void soLuongKhongDuKhongChoTaoDuLieuNuaChungTu() {
        when(supportService.generateCodes(
                CONTEXT, SerialGenCodeType.SERIAL.getValue(), Map.of(), 100))
                .thenReturn(IntStream.rangeClosed(1, 60)
                        .mapToObj(index -> "SERIAL-" + index)
                        .toList());

        assertCode(
                ValidationCode.serial_validate_generate_quantity_mismatch,
                () -> generationSupport.generate(CONTEXT, 100));
    }

    @Test
    void danhSachRongDuocBaoLaSaiSoLuong() {
        when(supportService.generateCodes(
                CONTEXT, SerialGenCodeType.SERIAL.getValue(), Map.of(), 2))
                .thenReturn(List.of());

        assertCode(
                ValidationCode.serial_validate_generate_quantity_mismatch,
                () -> generationSupport.generate(CONTEXT, 2));
    }

    @Test
    void maTrungSauChuanHoaBiTuChoi() {
        when(supportService.generateCodes(
                CONTEXT, SerialGenCodeType.SERIAL.getValue(), Map.of(), 2))
                .thenReturn(List.of("serial-1", " SERIAL-1 "));

        assertCode(
                ValidationCode.serial_validate_generate_code_duplicate,
                () -> generationSupport.generate(CONTEXT, 2));
    }

    @Test
    void maCoKhoangTrangBenTrongHoacKyTuSaiBiTuChoi() {
        when(supportService.generateCodes(
                CONTEXT, SerialGenCodeType.SERIAL.getValue(), Map.of(), 2))
                .thenReturn(List.of("SERIAL 1", "SERIAL@2"));

        assertCode(
                ValidationCode.serial_validate_generate_code_invalid,
                () -> generationSupport.generate(CONTEXT, 2));
    }

    @Test
    void loiMdDuocQuyHoachVeMessageSerial() {
        when(supportService.generateCodes(
                CONTEXT, SerialGenCodeType.SERIAL.getValue(), Map.of(), 2))
                .thenThrow(new IllegalStateException("MD unavailable"));

        assertCode(
                ValidationCode.serial_validate_generate_failed,
                () -> generationSupport.generate(CONTEXT, 2));
    }

    @Test
    void soLuongBangKhongKhongGoiMd() {
        assertThat(generationSupport.generate(CONTEXT, 0)).isEmpty();

        verify(supportService, never()).generateCodes(
                CONTEXT, SerialGenCodeType.SERIAL.getValue(), Map.of(), 0);
    }

    @Test
    void maHeThongTrungMaSupplierDaCoBiTuChoi() {
        when(supportService.generateCodes(
                CONTEXT, SerialGenCodeType.SERIAL.getValue(), Map.of(), 1))
                .thenReturn(List.of("SERIAL-1"));
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                137L, java.util.Set.of("SERIAL-1")))
                .thenReturn(List.of(Serial.builder()
                        .serialCode("SERIAL-OLD")
                        .supplierSerialCode("SERIAL-1").build()));

        assertCode(ValidationCode.serial_validate_namespace_ambiguous,
                () -> generationSupport.generate(CONTEXT, 1));
    }

    private void assertCode(ValidationCode code, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(code.getCode(), exception.getCode());
    }
}
