package com.xdp.inv.controller;

import com.xdp.inv.model.Category;
import com.xdp.inv.service.CategoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CategoryTreeControllerTest {

    private final CategoryService service = mock(CategoryService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        CategoryController controller = new CategoryController();
        ReflectionTestUtils.setField(controller, "categoryService", service);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void postBindsFiltersAndReturnsFlatRowsWithParentId() throws Exception {
        Category root = Category.builder().id(1L).code("ROOT").build();
        Category child = Category.builder().id(2L).parentId(1L).code("LEAF").build();
        when(service.getTreeByType(any(), eq("goods-group"), eq("leaf"), eq(1)))
                .thenReturn(List.of(root, child));

        mvc.perform(post("/category/tree/goods-group").header("cid", "137")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keyword\":\"leaf\",\"status\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].code").value("ROOT"))
                .andExpect(jsonPath("$.data[1].parentId").value(1));
        verify(service).getTreeByType(argThat(ctx -> ctx.getCompanyId().equals(137L)),
                eq("goods-group"), eq("leaf"), eq(1));
    }

    @Test
    void emptyObjectUsesAllStatuses() throws Exception {
        mvc.perform(post("/category/tree/goods-group")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        verify(service).getTreeByType(any(), eq("goods-group"), isNull(), eq(-1));
    }

    @Test
    void absentBodyLetsServiceApplyDefaultFilters() throws Exception {
        mvc.perform(post("/category/tree/goods-group")).andExpect(status().isOk());
        verify(service).getTreeByType(any(), eq("goods-group"), isNull(), isNull());
    }

    @Test
    void getIsNoLongerSupported() throws Exception {
        mvc.perform(get("/category/tree/goods-group"))
                .andExpect(status().isMethodNotAllowed());
        verifyNoInteractions(service);
    }
}
