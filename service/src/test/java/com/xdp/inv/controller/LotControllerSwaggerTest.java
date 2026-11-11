package com.xdp.inv.controller;

import com.xdp.inv.dto.request.LotMasterRequest;
import com.xdp.inv.dto.response.LotAvailableResponse;
import com.xdp.inv.dto.response.LotBasicResponse;
import com.xdp.inv.dto.response.LotMasterResponse;
import com.xdp.inv.dto.response.LotWarehouseStatistic;
import com.xdp.inv.model.LotHistory;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LotControllerSwaggerTest {

    @Test
    void documentsControllerAndEveryMappedEndpoint() {
        assertThat(LotController.class).hasAnnotation(Tag.class);

        List<Method> mappedMethods = List.of(LotController.class.getDeclaredMethods()).stream()
                .filter(method -> AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class))
                .toList();

        assertThat(mappedMethods).isNotEmpty();
        assertThat(mappedMethods).allMatch(method -> method.isAnnotationPresent(Operation.class));
    }

    @Test
    void exposesSchemasForLotEntitiesAndProjections() {
        assertThat(List.of(
                LotMaster.class,
                LotHistory.class,
                LotTransaction.class,
                LotMasterRequest.class,
                LotAvailableResponse.class,
                LotBasicResponse.class,
                LotMasterResponse.class,
                LotWarehouseStatistic.class
        )).allMatch(type -> type.isAnnotationPresent(Schema.class));

        assertThat(List.of(LotMasterRequest.class.getDeclaredFields()).stream()
                .filter(field -> !field.isAnnotationPresent(com.fasterxml.jackson.annotation.JsonIgnore.class)).toList())
                .allMatch(method -> method.isAnnotationPresent(Schema.class));
        assertThat(List.of(LotMasterResponse.class.getDeclaredFields()).stream()
                .filter(field -> !field.isAnnotationPresent(com.fasterxml.jackson.annotation.JsonIgnore.class)).toList())
                .allMatch(method -> method.isAnnotationPresent(Schema.class));
        assertThat(List.of(LotWarehouseStatistic.class.getDeclaredMethods()))
                .allMatch(method -> method.isAnnotationPresent(Schema.class));
    }
}
