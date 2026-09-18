package com.xdp.inv.controller;

import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.serial.query.SerialQueryHandler;
import com.xdp.inv.serial.validation.SerialValidationHandler;
import com.xdp.inv.serial.validation.SerialValidationResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SerialControllerTest {

    @Test
    void controllerChiCongKhaiBasePathSerial() {
        RequestMapping mapping = SerialController.class.getAnnotation(RequestMapping.class);
        Tag tag = SerialController.class.getAnnotation(Tag.class);

        assertThat(mapping.value()).containsExactly("/serial");
        assertThat(tag.name()).isEqualTo("Quản lý serial");
        assertThat(tag.description()).contains("Tra cứu", "đối soát");
    }

    @Test
    void swaggerMoTaDayDuBangTiengViet() throws NoSuchMethodException {
        Operation searchOperation = SerialController.class
                .getMethod(
                        "search",
                        Long.class,
                        String.class,
                        com.xdp.inv.dto.filter.SerialFilter.class,
                        org.springframework.data.domain.Pageable.class)
                .getAnnotation(Operation.class);
        Operation importOperation = SerialController.class
                .getMethod(
                        "importData",
                        Long.class,
                        String.class,
                        com.xdp.inv.handler.import_data.dto.ImportSerials.class)
                .getAnnotation(Operation.class);
        Operation exportOperation = SerialController.class
                .getMethod("export", Long.class, String.class,
                        com.xdp.inv.dto.filter.SerialFilter.class)
                .getAnnotation(Operation.class);

        assertThat(searchOperation.summary()).isEqualTo("Tra cứu danh sách serial");
        assertThat(searchOperation.description()).contains("mã nhà cung cấp", "trạng thái");
        assertThat(importOperation.summary()).isEqualTo("Import serial nhà cung cấp cho phiếu nhập kho");
        assertThat(importOperation.description())
                .contains("phiếu GR", "DRAFT", "checkId", "errors.rows", "atomic");
        assertThat(exportOperation.summary()).isEqualTo("Xuất danh sách serial");
        assertThat(exportOperation.description()).contains("serialIds", "không phân trang");
    }

    @Test
    void controllerCoHaiDauExportChoDanhSachVaLichSu() throws NoSuchMethodException {
        PostMapping export = SerialController.class
                .getMethod("export", Long.class, String.class,
                        com.xdp.inv.dto.filter.SerialFilter.class)
                .getAnnotation(PostMapping.class);
        PostMapping exportByHeader = SerialController.class
                .getMethod("exportByHeader", Long.class, String.class,
                        com.xdp.inv.dto.filter.SerialFilter.class)
                .getAnnotation(PostMapping.class);

        assertThat(export.value()).containsExactly("/export");
        assertThat(exportByHeader.value()).containsExactly("/export-by-header");
    }

    @Test
    void controllerCoBaDauDoiTachGopVaSwaggerTiengViet() throws NoSuchMethodException {
        Operation replace = SerialController.class.getMethod(
                        "replace", Long.class, String.class,
                        com.xdp.inv.dto.request.SerialReplacementRequest.class)
                .getAnnotation(Operation.class);
        Operation split = SerialController.class.getMethod(
                        "split", Long.class, String.class,
                        com.xdp.inv.dto.request.SerialSplitRequest.class)
                .getAnnotation(Operation.class);
        Operation merge = SerialController.class.getMethod(
                        "merge", Long.class, String.class,
                        com.xdp.inv.dto.request.SerialMergeRequest.class)
                .getAnnotation(Operation.class);

        assertThat(replace.summary()).contains("thay thế thiết bị");
        assertThat(split.description()).contains("không tự thay đổi số lượng");
        assertThat(merge.description()).contains("GI/ADJ-OUT", "GR/ADJ-IN");
    }

    @Test
    void testLegacyChiGoiKiemTraReadOnly() {
        SerialQueryHandler queryService = mock(SerialQueryHandler.class);
        SerialValidationHandler validationService = mock(SerialValidationHandler.class);
        SerialFacade facade = mock(SerialFacade.class);
        SerialController controller = new SerialController(queryService, validationService, facade);
        SerialValidationResult result = new SerialValidationResult(
                99L, "GR", 5, 2, 2, 0, 2, 0, true, List.of());
        when(validationService.validate(
                argThat(context -> context.getCompanyId().equals(137L)),
                org.mockito.ArgumentMatchers.eq(99L))).thenReturn(result);

        controller.test(137L, "tester", 99L);

        verify(validationService).validate(
                argThat(context -> context.getCompanyId().equals(137L)),
                org.mockito.ArgumentMatchers.eq(99L));
        verifyNoInteractions(facade);
    }
}
