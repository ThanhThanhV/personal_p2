package com.xdp.inv.config;

import org.hibernate.boot.model.relational.Namespace;
import org.hibernate.boot.model.relational.Sequence;
import org.hibernate.mapping.Table;
import org.hibernate.tool.schema.spi.SchemaFilter;
import org.hibernate.tool.schema.spi.SchemaFilterProvider;

/**
 * Giới hạn Hibernate schema update ở các bảng thường.
 *
 * warehouse_monthly_summary là bảng partition theo tháng và được
 * PartitionMaintenanceService bootstrap/tạo partition bằng PostgreSQL DDL.
 * Cho Hibernate chạm vào entity này sẽ làm schema update không ổn định giữa
 * bảng cha và các partition con, vì vậy entity được loại khỏi mọi thao tác
 * create, migrate, validate, drop và truncate của Hibernate.
 */
public final class InventorySchemaFilterProvider implements SchemaFilterProvider {

    private static final String WAREHOUSE_MONTHLY_SUMMARY = "warehouse_monthly_summary";

    private static final SchemaFilter FILTER = new SchemaFilter() {
        @Override
        public boolean includeNamespace(Namespace namespace) {
            return true;
        }

        @Override
        public boolean includeTable(Table table) {
            String tableName = table.getName();
            if (tableName == null && table.getNameIdentifier() != null) {
                tableName = table.getNameIdentifier().getText();
            }
            if (table.getQualifiedTableName() != null
                    && table.getQualifiedTableName().getTableName() != null) {
                String qualifiedName = table.getQualifiedTableName().getTableName().getText();
                if (WAREHOUSE_MONTHLY_SUMMARY.equalsIgnoreCase(qualifiedName)) {
                    return false;
                }
            }
            return !WAREHOUSE_MONTHLY_SUMMARY.equalsIgnoreCase(tableName)
                    && !WAREHOUSE_MONTHLY_SUMMARY.equalsIgnoreCase(String.valueOf(table));
        }

        @Override
        public boolean includeSequence(Sequence sequence) {
            return true;
        }
    };

    @Override
    public SchemaFilter getCreateFilter() {
        return FILTER;
    }

    @Override
    public SchemaFilter getDropFilter() {
        return FILTER;
    }

    @Override
    public SchemaFilter getTruncatorFilter() {
        return FILTER;
    }

    @Override
    public SchemaFilter getMigrateFilter() {
        return FILTER;
    }

    @Override
    public SchemaFilter getValidateFilter() {
        return FILTER;
    }
}
