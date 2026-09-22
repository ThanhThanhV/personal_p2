package com.xdp.inv.migrate.service.text;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants.EntityType;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl;
import org.hibernate.boot.model.naming.Identifier;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class TextSanitizationEntityCatalogTest {

    @Test
    void catalogCoversAllInventoryEntitiesAndPreservesLegacyValues() throws ClassNotFoundException {
        Set<String> tables = Arrays.stream(EntityType.values()).map(EntityType::getTableName)
                .collect(Collectors.toSet());
        // These entities are merged from the item-exchange/material branches in CI.
        assertThat(tables).contains("item_exchange_history", "item_material");
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));
        var entities = scanner.findCandidateComponents("com.xdp.inv");
        assertThat(entities).isNotEmpty();
        var namingStrategy = new PhysicalNamingStrategySnakeCaseImpl();
        for (var bean : entities) {
            Class<?> entity = Class.forName(bean.getBeanClassName());
            Table mapping = entity.getAnnotation(Table.class);
            String logicalName = mapping != null && !mapping.name().isBlank()
                    ? mapping.name() : entity.getSimpleName();
            String physicalName = namingStrategy.toPhysicalTableName(Identifier.toIdentifier(logicalName), null)
                    .getText();
            assertThat(tables).as("Entity %s", entity.getSimpleName()).contains(physicalName);
        }
        assertThat(EntityType.lot.getValue()).isEqualTo("lot");
        assertThat(EntityType.lot.getTableName()).isEqualTo("lot_master");
        assertThat(EntityType.inv_request_header.getValue()).isEqualTo("wms_request_header");
    }
}
