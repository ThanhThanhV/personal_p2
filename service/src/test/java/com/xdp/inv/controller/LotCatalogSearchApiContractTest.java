package com.xdp.inv.controller;

import com.xdp.inv.dto.search.LotCatalogSearch;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class LotCatalogSearchApiContractTest {

    @Test
    void searchUsesPostAndJsonPayload() throws Exception {
        Method method = LotCatalogController.class.getDeclaredMethod(
                "searchByPayload", Long.class, String.class,
                LotCatalogSearch.class, org.springframework.data.domain.Pageable.class);

        assertThat(method.getAnnotation(PostMapping.class).value())
                .containsExactly("/search");
        Parameter payload = Arrays.stream(method.getParameters())
                .filter(parameter -> parameter.getType().equals(LotCatalogSearch.class))
                .findFirst().orElseThrow();
        assertThat(payload.isAnnotationPresent(RequestBody.class)).isTrue();
    }
}
