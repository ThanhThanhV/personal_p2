package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.dto.gr.GrReplaceItemsRequest;
import com.xdp.inv.migrate.service.gr.GrItemReplacementService;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GrItemReplacementControllerTest {
    private final GrItemReplacementService service = mock(GrItemReplacementService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new GrItemReplacementController(service)).build();
    }

    @Test
    void postBindsTenantReasonAndRowsAndDefaultsToPreview() throws Exception {
        when(service.replace(any(), any())).thenReturn(Map.of("checkOnly", true, "expectedVersion", 7));
        mvc.perform(post("/migrate-data/gr/replace-items").header("cid", "137").header("uid", "tester")
                        .queryParam("key", "test-key").contentType(MediaType.APPLICATION_JSON).content("""
                                {"code":"GR-JUNE","reason":"Đổi hàng nhập nhầm",
                                 "items":[{"transactionId":102,"expectedItemCode":"OLD","newItemCode":"NEW"}]}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        ArgumentCaptor<RequestContext> context = ArgumentCaptor.forClass(RequestContext.class);
        ArgumentCaptor<GrReplaceItemsRequest> request = ArgumentCaptor.forClass(GrReplaceItemsRequest.class);
        verify(service).replace(context.capture(), request.capture());
        assertThat(context.getValue().getCompanyId()).isEqualTo(137L);
        assertThat(context.getValue().getRequester()).isEqualTo("tester");
        assertThat(request.getValue().getCheck()).isTrue();
        assertThat(request.getValue().getKey()).isEqualTo("test-key");
        assertThat(request.getValue().getItems().getFirst().newItemCode()).isEqualTo("NEW");
    }

    @Test
    void blockedReplacementReturnsFalseSuccessAndTheWholeDetailedReport() throws Exception {
        when(service.replace(any(), any())).thenThrow(new InventoryWorkspaceValidationException(Map.of(
                "totalErrors", 1, "issues", List.of(Map.of("table", "lot_transaction", "details", List.of(Map.of(
                        "header_code", "GI-JULY", "item_code", "OLD", "item_name", "Hàng cũ", "lot_code", "LOT-OLD"))))),
                "Phiếu GI-JULY vẫn dùng OLD - Hàng cũ, lô LOT-OLD."));
        mvc.perform(post("/migrate-data/gr/replace-items").header("cid", "137")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"GR-JUNE\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value(InventoryWorkspaceValidationException.CODE))
                .andExpect(jsonPath("$.data.issues[0].table").value("lot_transaction"))
                .andExpect(jsonPath("$.data.issues[0].details[0].header_code").value("GI-JULY"));
    }

    @Test
    void missingTenantIsRejectedBeforeAnyServiceCallAndPermissionAnnotationIsPresent() throws Exception {
        mvc.perform(post("/migrate-data/gr/replace-items").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
        ActionMapping action = GrItemReplacementController.class.getMethod("replace", Long.class, String.class,
                String.class, GrReplaceItemsRequest.class).getAnnotation(ActionMapping.class);
        assertThat(action.action()).containsExactly(ApplicationPermission.CREATE);
    }
}
