package com.xdp.inv.model;

import com.xdp.inv.dto.request.CategoryRequest;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class CategorySyncTest {

    @Test
    void partialUpdateOnlyChangesProvidedFields() {
        Category category = existingCategory();
        CategoryRequest request = CategoryRequest.builder()
                .name("New name")
                .build();

        boolean changed = category.updateSyncMD(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of("name")
        );

        assertThat(changed).isTrue();
        assertThat(category.getName()).isEqualTo("New name");
        assertThat(category.getDescription()).isEqualTo("Local description");
        assertThat(category.getAccountId()).isEqualTo("LOCAL_ACCOUNT");
        assertThat(category.getProps()).containsEntry("stock", true);
        assertThat(category.getStatus()).isZero();
    }

    @Test
    void explicitNullClearsFieldButMissingFieldIsPreserved() {
        Category category = existingCategory();
        CategoryRequest request = CategoryRequest.builder().build();

        boolean changed = category.updateSyncMD(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of("description")
        );

        assertThat(changed).isTrue();
        assertThat(category.getDescription()).isNull();
        assertThat(category.getAccountId()).isEqualTo("LOCAL_ACCOUNT");
        assertThat(category.getStatus()).isZero();
    }

    @Test
    void identicalPayloadDoesNotProduceUpdate() {
        Category category = existingCategory();
        CategoryRequest request = CategoryRequest.builder()
                .name(category.getName())
                .build();

        boolean changed = category.updateSyncMD(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of("name")
        );

        assertThat(changed).isFalse();
    }

    private static Category existingCategory() {
        Map<String, Object> props = new HashMap<>();
        props.put("stock", true);

        return Category.builder()
                .id(100L)
                .companyId(10L)
                .code("CAT-01")
                .type("goods-type")
                .name("Old name")
                .description("Local description")
                .accountId("LOCAL_ACCOUNT")
                .props(props)
                .status(0)
                .build();
    }
}
