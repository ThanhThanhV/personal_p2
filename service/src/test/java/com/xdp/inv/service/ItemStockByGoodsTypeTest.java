package com.xdp.inv.service;

import com.xdp.inv.dto.md.ItemSyncRequest;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.model.Item;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.CategoryInfoDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ItemStockByGoodsTypeTest {
    @Mock
    private CategoryService categories;
    @InjectMocks
    private ItemService service;

    private final RequestContext context = RequestContext.of(137L, "tester");

    @ParameterizedTest
    @CsvSource(value = {"item,true", "raw_material,true", "semi_finished,true", "finished_goods,true",
            "tools_equipment,true", "asset,false", "service,false", "ITEM,true", "unknown,false",
            "NULL,false", "'',false"}, nullValues = "NULL")
    void createImportAndSyncDeriveStockFromCategory(String type, boolean stock) {
        CategoryDetailsDTO category = new CategoryDetailsDTO();
        category.setId(10L);
        CategoryInfoDTO info = new CategoryInfoDTO();
        info.setItemType(type);
        category.setInfo(info);
        when(categories.loadMdCategoriesByIds(context, Set.of(10L))).thenReturn(List.of(category));

        ItemRequest create = request(!stock);
        ReflectionTestUtils.invokeMethod(service, "validateCategories", context, create);
        assertThat(create.getStock()).isEqualTo(stock);
        assertThat(Item.of(context, create).getStock()).isEqualTo(stock);

        ItemRequest imported = request(!stock);
        Map<String, Object> errors = new HashMap<>();
        ReflectionTestUtils.invokeMethod(service, "validateCategory", imported, Map.of(10L, category), errors);
        assertThat(errors).isEmpty();
        assertThat(Item.of(context, imported).getStock()).isEqualTo(stock);
        Item existing = Item.builder().stock(!stock).build();
        existing.update(context, imported);
        assertThat(existing.getStock()).isEqualTo(stock);

        ItemSyncRequest sync = new ItemSyncRequest();
        sync.setGoodsTypeId(10L);
        sync.setStock(!stock);
        assertThat(service.validateCategories(context, sync)).isEqualTo(type);
        assertThat(sync.getStock()).isEqualTo(stock);
    }

    @Test
    void missingCategoryTypeDefaultsFalseInsteadOfTrustingClient() {
        ItemRequest create = new ItemRequest();
        create.setStock(true);
        ReflectionTestUtils.invokeMethod(service, "validateCategories", context, create);
        assertThat(create.getStock()).isFalse();

        ItemSyncRequest sync = new ItemSyncRequest();
        sync.setStock(true);
        assertThat(service.validateCategories(context, sync)).isNull();
        assertThat(sync.getStock()).isFalse();
    }

    private ItemRequest request(boolean stock) {
        ItemRequest request = new ItemRequest();
        request.setGoodsTypeId(10L);
        request.setGoodsGroupId(10L);
        request.setCode("STOCK-TEST");
        request.setStock(stock);
        return request;
    }
}
