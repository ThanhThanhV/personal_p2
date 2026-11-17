package com.xdp.inv.warehouse_location;

import com.xdp.inv.service.WarehouseLocationService;

import com.xdp.inv.controller.WarehouseLocationController;
import com.xdp.inv.warehouse_location.dto.*;
import com.xdp.inv.warehouse_location.service.WarehouseLocationOptionsService;
import com.xdp.inv.warehouse_location.repository.WarehouseLocationOptionsRepository;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.MediaType;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WarehouseLocationOptionsTest {
    @Test
    void sharedControllerBindsMultipleParentsAndAllLevels() throws Exception {
        var service = mock(WarehouseLocationOptionsService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new WarehouseLocationController(
                mock(WarehouseLocationService.class), service)).build();
        when(service.locationOptions(any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(Page.empty(PageRequest.of(0, 20)));
        for (var level : WarehouseLocationLevel.values()) {
            mvc.perform(post("/warehouse-location/options/" + level).header("cid", "137")
                    .param("size", "20").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"siteIds\":[1,2],\"warehouseIds\":[10,11],\"zoneIds\":[100,200],\"rackIds\":[101,201]}"))
                    .andExpect(status().isOk());
            var request = ArgumentCaptor.forClass(WarehouseLocationOptionsRequest.class);
            verify(service).locationOptions(any(), eq(level), request.capture(), eq(0), eq(20));
            assertThat(request.getValue().getSiteIds()).containsExactly(1L, 2L);
            assertThat(request.getValue().getWarehouseIds()).containsExactly(10L, 11L);
            assertThat(request.getValue().getZoneIds()).containsExactly(100L, 200L);
            assertThat(request.getValue().getRackIds()).containsExactly(101L, 201L);
        }
        mvc.perform(post("/warehouse-location/options/INVALID").header("cid", "137")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void serviceValidatesTenantAndPageBeforeQuery() {
        var repo = mock(WarehouseLocationOptionsRepository.class);
        var service = new WarehouseLocationOptionsService(repo);
        var request = new WarehouseLocationOptionsRequest();
        assertThatThrownBy(() -> service.locationOptions(null, WarehouseLocationLevel.ZONE, request, 0, 20))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.locationOptions(RequestContext.of(137L, "system"),
                WarehouseLocationLevel.ZONE, request, 0, 501)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(repo);
        service.locationOptions(RequestContext.of(137L, "system"), WarehouseLocationLevel.ZONE, request, 0, 20);
        verify(repo).locationOptions(137L, WarehouseLocationLevel.ZONE, request, 0, 20);
    }
}
