package com.xdp.inv.config;

import org.hibernate.mapping.Table;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InventorySchemaFilterProviderTest {

    private final InventorySchemaFilterProvider provider = new InventorySchemaFilterProvider();

    @Test
    void excludesPartitionedWarehouseMonthlySummaryFromSchemaOperations() {
        Table partitionedTable = new Table();
        partitionedTable.setName("warehouse_monthly_summary");
        Table normalTable = new Table();
        normalTable.setName("item_warehouse");

        assertThat(provider.getMigrateFilter().includeTable(partitionedTable)).isFalse();
        assertThat(provider.getCreateFilter().includeTable(partitionedTable)).isFalse();
        assertThat(provider.getValidateFilter().includeTable(partitionedTable)).isFalse();
        assertThat(provider.getMigrateFilter().includeTable(normalTable)).isTrue();
    }
}
