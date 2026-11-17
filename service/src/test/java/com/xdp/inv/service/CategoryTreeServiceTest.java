package com.xdp.inv.service;

import com.xdp.inv.model.Category;
import com.xdp.inv.repository.CategoryRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CategoryTreeServiceTest {

    private final CategoryRepo repo = mock(CategoryRepo.class);
    private final CategoryService service = new CategoryService(null);
    private final RequestContext context = RequestContext.of(137L, "tester");

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "repo", repo);
    }

    @Test
    void returnsFlatFullCategoriesAndNormalizesFilters() {
        Category root = Category.builder().id(1L).companyId(137L).type("goods-group")
                .code("ROOT").name("Gốc").description("Đầy đủ dữ liệu").build();
        Category child = Category.builder().id(2L).companyId(137L).type("goods-group")
                .parentId(1L).code("CHILD").name("Con").build();
        when(repo.findTreeRowsByType(137L, "goods-group", "#", -1)).thenReturn(List.of(root, child));

        List<Category> result = service.getTreeByType(context, " goods-group ", "  ", null);

        assertThat(result).containsExactly(root, child);
        assertThat(result.get(1).getParentId()).isEqualTo(1L);
        assertThat(result.get(0).getDescription()).isEqualTo("Đầy đủ dữ liệu");
        verify(repo).findTreeRowsByType(137L, "goods-group", "#", -1);
    }

    @Test
    void forwardsTrimmedSearchAndStatus() {
        service.getTreeByType(context, "goods-group", " leaf ", 1);
        verify(repo).findTreeRowsByType(137L, "goods-group", "leaf", 1);
    }

    @Test
    void requiresType() {
        assertThatThrownBy(() -> service.getTreeByType(context, " ", null, -1))
                .isInstanceOf(BusinessException.class);
    }
}