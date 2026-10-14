package com.xdp.inv.wms.config.controller;

import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.scm_inv.sdk.dto.response.WmsConfigCheckResponse;
import com.xdp.scm_inv.sdk.dto.response.WmsConfigLayerResponse;
import com.xdp.scm_inv.sdk.dto.response.WmsTypeOptionResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class WmsConfigControllerTest {

    private final WmsConfigService service = mock(WmsConfigService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new WmsConfigController(service)).build();
    }

    @ParameterizedTest
    @CsvSource({"true,false,true", "false,true,false", "false,false,false"})
    void returnsThreeIndependentLayersForCompanyInHeader(boolean planning, boolean allocation,
                                                        boolean logistics) throws Exception {
        when(service.checkWmsConfig(any())).thenReturn(response(planning, allocation, logistics));

        mvc.perform(get("/wms/config/check").header("cid", "137").header("uid", "tester")
                        .param("companyId", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data.requestPlanning.length()").value(3))
                .andExpect(jsonPath("$.data.requestPlanning.enabled").value(planning))
                .andExpect(jsonPath("$.data.requestPlanning.name").value("Quản lý yêu cầu kho"))
                .andExpect(jsonPath("$.data.requestPlanning.types").isArray())
                .andExpect(jsonPath("$.data.allocation.length()").value(3))
                .andExpect(jsonPath("$.data.allocation.enabled").value(allocation))
                .andExpect(jsonPath("$.data.allocation.name").value("Giữ và phân bổ tồn kho"))
                .andExpect(jsonPath("$.data.allocation.types").isArray())
                .andExpect(jsonPath("$.data.warehouseLogistics.length()").value(3))
                .andExpect(jsonPath("$.data.warehouseLogistics.enabled").value(logistics))
                .andExpect(jsonPath("$.data.warehouseLogistics.name").value("Vận hành kho theo vị trí"))
                .andExpect(jsonPath("$.data.warehouseLogistics.types").isArray());
        verify(service).checkWmsConfig(argThat(context ->
                context.getCompanyId().equals(137L) && context.getRequester().equals("tester")));
    }

    @Test
    void serializesTypeCodesAndVietnameseNames() throws Exception {
        when(service.checkWmsConfig(any())).thenReturn(response(true, true, false));

        mvc.perform(get("/wms/config/check").header("cid", "137"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.requestPlanning.types[0].type").value("REQ-GR"))
                .andExpect(jsonPath("$.data.requestPlanning.types[0].name").value("Yêu cầu nhập kho"))
                .andExpect(jsonPath("$.data.allocation.types[0].type").value("REQ-GI"))
                .andExpect(jsonPath("$.data.allocation.types[0].name").value("Giữ hàng cho yêu cầu xuất kho"))
                .andExpect(jsonPath("$.data.warehouseLogistics.types[0].type").value("PUT_AWAY"))
                .andExpect(jsonPath("$.data.warehouseLogistics.types[0].name").value("Cất hàng"));
    }

    @Test
    void usesDefaultRequester() throws Exception {
        when(service.checkWmsConfig(any())).thenReturn(response(false, false, false));
        mvc.perform(get("/wms/config/check").header("cid", "137"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.requestPlanning.enabled").value(false))
                .andExpect(jsonPath("$.data.allocation.enabled").value(false))
                .andExpect(jsonPath("$.data.warehouseLogistics.enabled").value(false));
        verify(service).checkWmsConfig(argThat(context -> context.getRequester().equals("system")));
    }

    @Test
    void rejectsMissingOrInvalidCompanyHeader() throws Exception {
        mvc.perform(get("/wms/config/check")).andExpect(status().isBadRequest());
        mvc.perform(get("/wms/config/check").header("cid", "invalid"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    private WmsConfigCheckResponse response(boolean planning, boolean allocation, boolean logistics) {
        return WmsConfigCheckResponse.builder()
                .requestPlanning(new WmsConfigLayerResponse("Quản lý yêu cầu kho", planning,
                        List.of(new WmsTypeOptionResponse("REQ-GR", "Yêu cầu nhập kho"))))
                .allocation(new WmsConfigLayerResponse("Giữ và phân bổ tồn kho", allocation,
                        List.of(new WmsTypeOptionResponse("REQ-GI", "Giữ hàng cho yêu cầu xuất kho"))))
                .warehouseLogistics(new WmsConfigLayerResponse("Vận hành kho theo vị trí", logistics,
                        List.of(new WmsTypeOptionResponse("PUT_AWAY", "Cất hàng"))))
                .build();
    }
}
