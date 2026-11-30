package com.xdp.inv.controller;

import com.xdp.inv.dto.request.GrPoRefRequest;
import com.xdp.inv.dto.response.GrPoLineResponse;
import com.xdp.inv.service.GrPoRefQueryService;
import com.xdp.inv.service.GrPoRefService;
import org.springframework.web.bind.annotation.PostMapping;
import com.xdp.scm_po.sdk.dto.GrHeaderDTO;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Kiem tra binding {} va JSON envelope thuc te qua MVC, khong can DB/service ngoai.
 */
class GrPoControllerTest {
    @Test
    void batchApprovedQuantitiesExposeTypedPerGrSnapshot() throws Exception {
        GrPoRefService references = mock(GrPoRefService.class);
        when(references.approvedProgressSnapshot(any(), any())).thenReturn(Map.of(
                "GR-1", List.of(new GrPoLineResponse.ProgressLine(10L, "KG", 1, new BigDecimal("50"))),
                "GR-2", List.of()));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new GrPoController(mock(GrPoRefQueryService.class), references)).build();
        mvc.perform(post("/gr-po/inventory-approved-quantities").header("cid", "137").header("uid", "tester")
                        .contentType(MediaType.APPLICATION_JSON).content("[\"GR-1\",\"GR-2\"]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data['GR-1'][0].sourceTransId").value(10))
                .andExpect(jsonPath("$.data['GR-1'][0].quantity").value(50))
                .andExpect(jsonPath("$.data['GR-2']").isEmpty());
        verify(references, times(1)).approvedProgressSnapshot(any(), any());
    }

    @Test
    void refsNhanBodyRongVaTraDungContentPhanTrangChoUI() throws Exception {
        GrPoRefQueryService service = mock(GrPoRefQueryService.class);
        when(service.refs(any(), any(), any())).thenReturn(new PageImpl<>(
                List.of(GrHeaderDTO.builder().code("GR-1").build()), PageRequest.of(0, 20), 1));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new GrPoController(service, mock(GrPoRefService.class)))
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver()).build();

        mvc.perform(post("/gr-po/refs").header("cid", "137").header("uid", "tester")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].code").value("GR-1"))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.pageSize").value(20))
                .andExpect(jsonPath("$.data.total").value(1));
        verify(service).refs(argThat(context -> context.getCompanyId().equals(137L)),
                argThat(request -> request.getReceiptCode() == null && request.getSiteId() == null),
                argThat(page -> page.getPageNumber() == 0 && page.getPageSize() == 20));
    }

    @Test
    void linesTraDuSoLuongVaNhanMaGRTheoPayload() throws Exception {
        GrPoRefQueryService service = mock(GrPoRefQueryService.class);
        GrTransactionDTO source = GrTransactionDTO.builder().id(10L).headerCode("GR-1")
                .itemId(20L).itemCode("ITEM-1").itemName("Hang mau")
                .siteId(30L).siteCode("SITE-1").siteName("Nha may 1")
                .warehouseId(40L).warehouseCode("WH-1").warehouseName("Kho 1")
                .quantity(BigDecimal.TEN).unit("EA").build();
        when(service.lines(any(), any(), any())).thenReturn(new PageImpl<>(List.of(
                new GrPoLineResponse(source, new BigDecimal("6"), BigDecimal.ONE,
                        new BigDecimal("2"), new BigDecimal("3"), new BigDecimal("4"))), PageRequest.of(0, 10), 1));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new GrPoController(service, mock(GrPoRefService.class)))
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver()).build();

        mvc.perform(post("/gr-po/lines?page=0&size=10").header("cid", "137")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"grCode\":\"GR-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].source.id").value(10))
                .andExpect(jsonPath("$.data.content[0].source.itemId").value(20))
                .andExpect(jsonPath("$.data.content[0].source.itemCode").value("ITEM-1"))
                .andExpect(jsonPath("$.data.content[0].source.itemName").value("Hang mau"))
                .andExpect(jsonPath("$.data.content[0].source.siteId").value(30))
                .andExpect(jsonPath("$.data.content[0].source.siteCode").value("SITE-1"))
                .andExpect(jsonPath("$.data.content[0].source.siteName").value("Nha may 1"))
                .andExpect(jsonPath("$.data.content[0].source.warehouseId").value(40))
                .andExpect(jsonPath("$.data.content[0].source.warehouseCode").value("WH-1"))
                .andExpect(jsonPath("$.data.content[0].source.warehouseName").value("Kho 1"))
                .andExpect(jsonPath("$.data.content[0].usedQuantity").value(6))
                .andExpect(jsonPath("$.data.content[0].draftQuantity").value(1))
                .andExpect(jsonPath("$.data.content[0].ownQuantity").value(2))
                .andExpect(jsonPath("$.data.content[0].availableQuantity").value(3))
                .andExpect(jsonPath("$.data.content[0].receiptOrderQuantity").value(4))
                .andExpect(jsonPath("$.data.pageSize").value(10));
        verify(service).lines(any(), argThat(request -> "GR-1".equals(request.getGrCode())), any());
    }

    @ParameterizedTest
    @ValueSource(ints = {990, 1000})
    void linesBindSizeLonVaGiuPageSizeTrongResponse(int size) throws Exception {
        GrPoRefQueryService service = mock(GrPoRefQueryService.class);
        when(service.lines(any(), any(), any())).thenReturn(new PageImpl<>(
                List.of(), PageRequest.of(0, size), 0));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new GrPoController(service, mock(GrPoRefService.class)))
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver()).build();
        mvc.perform(post("/gr-po/lines?page=0&size=" + size).header("cid", "137")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"grCode\":\"GR-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageSize").value(size));
        verify(service).lines(any(), any(), argThat(page -> page.getPageSize() == size));
    }

    @Test
    void maQuaDaiBiChanTaiBienApi() throws Exception {
        GrPoRefQueryService service = mock(GrPoRefQueryService.class);
        try (LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean()) {
            validator.afterPropertiesSet();
            MockMvc mvc = MockMvcBuilders.standaloneSetup(new GrPoController(service, mock(GrPoRefService.class)))
                    .setValidator(validator)
                    .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver()).build();
            mvc.perform(post("/gr-po/refs").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"receiptCode\":\"" + "X".repeat(101) + "\"}"))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    @Test
    void swaggerMoTaBodyRongVaDongTheoMaGRVaDayDuSchemaSoLuong() {
        for (Method method : GrPoController.class.getDeclaredMethods()) {
            Operation operation = method.getAnnotation(Operation.class);
            assertThat(operation).isNotNull();
            assertThat(operation.operationId()).isNotBlank();
            assertThat(operation.description()).isNotBlank();
            assertThat(operation.responses()[0].useReturnTypeSchema()).isTrue();
            if (method.getName().equals("approvedQuantities")) {
                assertThat(operation.description()).contains("APPROVED", "PENDING");
                assertThat(method.getGenericReturnType().getTypeName()).contains("BaseResponse", "Map", "List");
            } else if (method.isAnnotationPresent(PostMapping.class)) {
                assertThat(operation.description()).contains("data.content",
                        method.getName().equals("lines") ? "size 1..1000" : "size 1..200");
                assertThat(method.getGenericReturnType().getTypeName()).contains("BaseResponse", "PageResponse");
            } else {
                assertThat(method.getGenericReturnType().getTypeName()).contains("BaseResponse", "List");
            }
        }
        for (Field field : GrPoRefRequest.class.getDeclaredFields()) {
            assertThat(field.getAnnotation(Schema.class).description()).isNotBlank();
        }
        for (RecordComponent component : GrPoLineResponse.class.getRecordComponents()) {
            try {
                assertThat(GrPoLineResponse.class.getDeclaredField(component.getName())
                        .getAnnotation(Schema.class).description()).isNotBlank();
            } catch (NoSuchFieldException e) {
                throw new AssertionError(e);
            }
        }
    }
}
