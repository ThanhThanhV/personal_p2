package com.xdp.inv.report;

import org.junit.jupiter.api.Disabled;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.HashMap;

import static org.assertj.core.api.Assertions.assertThat;

@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class InventoryDashboardSqlTest {
    private JdbcTemplate jdbc;
    private NamedParameterJdbcTemplate namedJdbc;
    private boolean searchSchemaReady;

    @BeforeEach
    void setUp() {
        // Isolated in-memory database only; no Spring/Flyway or runtime datasource.
        var dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:dashboard_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        dataSource.setDriverClassName("org.h2.Driver");
        jdbc = new JdbcTemplate(dataSource);
        namedJdbc = new NamedParameterJdbcTemplate(dataSource);
        jdbc.execute("CREATE SCHEMA scm_inv_service_h2");
        jdbc.execute("SET SCHEMA scm_inv_service_h2");
        // Connections have separate search paths, so every fixture table is schema-qualified.
        jdbc.execute("CREATE TABLE scm_inv_service_h2.warehouse (id BIGINT, company_id BIGINT, name VARCHAR)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.item (id BIGINT, company_id BIGINT, name VARCHAR, unit VARCHAR, pricing_method VARCHAR, last_cost NUMERIC, standard_cost NUMERIC)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.item_warehouse (company_id BIGINT, site_id BIGINT, warehouse_id BIGINT, item_id BIGINT, unit VARCHAR, on_hand NUMERIC, status INT)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.item_site (company_id BIGINT, site_id BIGINT, item_id BIGINT, unit VARCHAR, average_cost NUMERIC, status INT)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.lot_master (id BIGINT, company_id BIGINT, site_id BIGINT, warehouse_id BIGINT, item_id BIGINT, unit VARCHAR, available NUMERIC, unit_cost NUMERIC, inv_transaction_id BIGINT, status INT)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.inv_transaction (id BIGINT, company_id BIGINT, standard_cost NUMERIC)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.inv_header (id BIGINT, company_id BIGINT, status INT)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.lot_transaction (id BIGINT, company_id BIGINT, lot_id BIGINT, inv_header_id BIGINT, standard_cost NUMERIC, create_date TIMESTAMP)");
    }

    @Test
    void valuesCurrentStockWithoutMultiplyingLocationsOrCrossingTenants() throws Exception {
        jdbc.execute("INSERT INTO scm_inv_service_h2.warehouse VALUES (1, 7, 'Kho A'), (1, 8, 'Other tenant')");
        jdbc.execute("INSERT INTO scm_inv_service_h2.item VALUES (1, 7, 'WAC', 'EA', 'MOVING_AVERAGE', 99, 0), (2, 7, 'Standard', 'EA', 'STANDARD_COST', 99, 999), (3, 7, 'Lot', 'EA', 'FIFO', 99, 0), (4, 7, 'Free', 'EA', 'NO_COST', 99, 0), (1, 8, 'Other tenant', 'EA', 'MOVING_AVERAGE', 999, 0)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.item_warehouse VALUES (7, 10, 1, 1, 'EA', 3, 1), (7, 10, 1, 1, 'EA', 7, 1), (7, 10, 1, 2, 'EA', 4, 1), (7, 10, 1, 3, 'EA', 5, 1), (7, 10, 1, 4, 'EA', 2, 1), (8, 10, 1, 1, 'EA', 900, 1), (7, 10, 1, 1, 'EA', 900, 0)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.item_site VALUES (7, 10, 1, 'EA', 5, 1), (7, 0, 1, 'EA', 100, 1), (8, 10, 1, 'EA', 999, 1)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.lot_master VALUES (21, 7, 10, 1, 2, 'EA', 1, 100, NULL, 1), (22, 7, 10, 1, 2, 'EA', 3, 200, NULL, 1), (31, 7, 10, 1, 3, 'EA', 2, 7, NULL, 1), (32, 7, 10, 1, 3, 'EA', 3, 9, NULL, 1), (33, 8, 10, 1, 3, 'EA', 900, 999, NULL, 1)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.inv_header VALUES (1, 7, 1), (2, 7, 0)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.lot_transaction VALUES (1, 7, 21, 1, 10, TIMESTAMP '2026-01-01 00:00:00'), (2, 7, 22, 1, 20, TIMESTAMP '2026-01-01 00:00:00'), (3, 7, 21, 1, 888, TIMESTAMP '2026-02-01 00:00:00'), (4, 7, 21, 2, 888, TIMESTAMP '2025-01-01 00:00:00')");

        var detail = query("detail");
        assertThat(detail).hasSize(4);
        assertThat(detail.getFirst().keySet()).containsExactlyInAnyOrder(
                "Kho", "Vật tư/hàng hóa", "Số lượng tồn kho", "Giá trị tồn kho");
        assertThat(detail.getFirst().get("Vật tư/hàng hóa")).isEqualTo("WAC");
        assertThat(number(detail.getFirst(), "Số lượng tồn kho")).isEqualByComparingTo("10");
        assertThat(number(detail.getFirst(), "Giá trị tồn kho")).isEqualByComparingTo("50");
        var total = query("total").getFirst();
        assertThat(number(total, "Số lượng tồn kho")).isEqualByComparingTo("21");
        assertThat(number(total, "Giá trị tồn kho")).isEqualByComparingTo("161");
        assertThat(detail.stream().map(row -> number(row, "Giá trị tồn kho")).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(number(total, "Giá trị tồn kho"));
        var valueKpi = queryKpi("inventory_value_kpi.sql").getFirst();
        var quantityKpi = queryKpi("inventory_quantity_kpi.sql").getFirst();
        assertThat(valueKpi.keySet()).containsExactly("SUM(inventory_value)");
        assertThat(quantityKpi.keySet()).containsExactly("SỐ LƯỢNG HÀNG TỒN KHO");
        assertThat(number(valueKpi, "SUM(inventory_value)"))
                .isEqualByComparingTo(number(total, "Giá trị tồn kho"));
        assertThat(number(quantityKpi, "SỐ LƯỢNG HÀNG TỒN KHO"))
                .isEqualByComparingTo(number(total, "Số lượng tồn kho"));
    }

    @Test
    void emptyTenantReturnsZeroKpisAndNoDetails() throws Exception {
        assertThat(query("detail")).isEmpty();
        var total = query("total").getFirst();
        assertThat(number(total, "Số lượng tồn kho")).isZero();
        assertThat(number(total, "Giá trị tồn kho")).isZero();
        assertThat(number(queryKpi("inventory_value_kpi.sql").getFirst(), "SUM(inventory_value)"))
                .isZero();
        assertThat(number(queryKpi("inventory_quantity_kpi.sql").getFirst(), "SỐ LƯỢNG HÀNG TỒN KHO"))
                .isZero();
    }

    @Test
    void totalsAreNotLimitedToTop100AndSameNamesRemainSeparate() throws Exception {
        jdbc.execute("INSERT INTO scm_inv_service_h2.warehouse VALUES (1, 7, 'Kho A')");
        for (int itemId = 1; itemId <= 101; itemId++) {
            jdbc.update("INSERT INTO scm_inv_service_h2.item VALUES (?, 7, 'Same name', 'EA', 'NO_COST', 0, 0)", itemId);
            jdbc.update("INSERT INTO scm_inv_service_h2.item_warehouse VALUES (7, 10, 1, ?, 'EA', 1, 1)", itemId);
        }
        assertThat(query("detail")).hasSize(100);
        assertThat(number(query("total").getFirst(), "Số lượng tồn kho")).isEqualByComparingTo("101");
    }

    @Test
    void warehouseValueUsesExactDemoColumnsAndCurrentTenantStock() throws Exception {
        jdbc.execute("INSERT INTO scm_inv_service_h2.warehouse VALUES (1, 7, 'Kho A'), (2, 7, 'Kho B'), (1, 8, 'Other tenant')");
        jdbc.execute("INSERT INTO scm_inv_service_h2.item VALUES (1, 7, 'WAC', 'EA', 'MOVING_AVERAGE', 99, 0), (1, 8, 'Other tenant', 'EA', 'MOVING_AVERAGE', 999, 0)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.item_warehouse VALUES (7, 10, 1, 1, 'EA', 3, 1), (7, 10, 1, 1, 'EA', 7, 1), (7, 10, 2, 1, 'EA', 4, 1), (7, 10, 2, 1, 'EA', 900, 0), (8, 10, 1, 1, 'EA', 900, 1)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.item_site VALUES (7, 10, 1, 'EA', 5, 1), (8, 10, 1, 'EA', 999, 1)");

        var warehouses = queryWarehouseValues();
        assertThat(warehouses).hasSize(2);
        assertThat(warehouses.getFirst().keySet()).containsExactlyInAnyOrder(
                "warehouse", "SUM(inventory_value)");
        assertThat(warehouses.getFirst().get("warehouse")).isEqualTo("Kho A");
        assertThat(number(warehouses.getFirst(), "SUM(inventory_value)"))
                .isEqualByComparingTo("50");
        assertThat(warehouses.get(1).get("warehouse")).isEqualTo("Kho B");
        assertThat(number(warehouses.get(1), "SUM(inventory_value)"))
                .isEqualByComparingTo("20");
        assertThat(number(query("total").getFirst(), "Giá trị tồn kho"))
                .isEqualByComparingTo("70");
    }

    @Test
    void warehouseValueHasNoRowsForEmptyTenant() throws Exception {
        assertThat(queryWarehouseValues()).isEmpty();
    }

    @Test
    void textFiltersMatchTypeGroupWarehouseAndSiteWithoutLocationStock() throws Exception {
        prepareSearchSchema();
        jdbc.execute("INSERT INTO scm_inv_service_h2.warehouse (id, company_id, name, code, site_id) VALUES (1, 7, 'Kho A', 'WH-A', 10), (2, 7, 'Kho B', 'WH-B', 10)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.category VALUES (100, 7, 'TYPE-A', 'Loại A', 'goods-type'), (200, 7, 'GROUP-A', 'Nhóm A', 'goods-group')");
        jdbc.execute("INSERT INTO scm_inv_service_h2.item (id, company_id, name, unit, pricing_method, last_cost, standard_cost, goods_type_id, goods_group_id) VALUES (1, 7, 'A', 'EA', 'NO_COST', 0, 0, 100, 200), (2, 7, 'B', 'EA', 'NO_COST', 0, 0, NULL, NULL)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.item_warehouse (company_id, site_id, warehouse_id, item_id, unit, on_hand, status, location_id) VALUES (7, 10, 1, 1, 'EA', 5, 1, NULL), (7, 10, 1, 1, 'EA', 900, 1, 99), (7, 10, 2, 1, 'EA', 7, 1, NULL), (7, 10, 1, 2, 'EA', 11, 1, NULL)");

        String sql = new ClassPathResource("report/dashboard/inventory/inventory_quantity_kpi.sql")
                .getContentAsString(StandardCharsets.UTF_8)
                .replace("scm_inv_service.", "scm_inv_service_h2.");
        for (String type : List.of("Loại A", "Nhóm A", "TYPE-A", "GROUP-A")) {
            Map<String, Object> filters = new HashMap<>();
            filters.put("companyId", 7L);
            filters.put("type", type);
            filters.put("warehouse", "Kho A");
            filters.put("site", "Site");
            assertThat(number(namedJdbc.queryForList(sql, filters).getFirst(), "SỐ LƯỢNG HÀNG TỒN KHO"))
                    .isEqualByComparingTo("5");
        }
    }

    @Test
    void locationLotDoesNotInflateWarehouseValue() throws Exception {
        prepareSearchSchema();
        jdbc.execute("INSERT INTO scm_inv_service_h2.warehouse (id, company_id, name, code, site_id) VALUES (1, 7, 'Kho A', 'WH-A', 10)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.item (id, company_id, name, unit, pricing_method, last_cost, standard_cost) VALUES (1, 7, 'Lot item', 'EA', 'FIFO', 0, 0)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.item_warehouse (company_id, site_id, warehouse_id, item_id, unit, on_hand, status, location_id) VALUES (7, 10, 1, 1, 'EA', 5, 1, NULL), (7, 10, 1, 1, 'EA', 100, 1, 99)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.lot_master (id, company_id, site_id, warehouse_id, item_id, unit, available, unit_cost, inv_transaction_id, status, location_id) VALUES (1, 7, 10, 1, 1, 'EA', 5, 7, NULL, 1, NULL), (2, 7, 10, 1, 1, 'EA', 100, 7, NULL, 1, 99)");

        var detail = query("detail");
        assertThat(detail).hasSize(1);
        assertThat(number(detail.getFirst(), "Số lượng tồn kho")).isEqualByComparingTo("5");
        assertThat(number(detail.getFirst(), "Giá trị tồn kho")).isEqualByComparingTo("35");
    }

    private List<Map<String, Object>> query(String suffix) throws Exception {
        prepareSearchSchema();
        String sql = new ClassPathResource("report/dashboard/inventory/inventory_dashboard_" + suffix + ".sql")
                .getContentAsString(StandardCharsets.UTF_8)
                .replace("scm_inv_service.", "scm_inv_service_h2.");
        return namedJdbc.queryForList(sql, parameters());
    }

    private List<Map<String, Object>> queryWarehouseValues() throws Exception {
        prepareSearchSchema();
        String sql = new ClassPathResource("report/dashboard/inventory/inventory_warehouse_value.sql")
                .getContentAsString(StandardCharsets.UTF_8)
                .replace("scm_inv_service.", "scm_inv_service_h2.");
        return namedJdbc.queryForList(sql, parameters());
    }

    private List<Map<String, Object>> queryKpi(String filename) throws Exception {
        prepareSearchSchema();
        String sql = new ClassPathResource("report/dashboard/inventory/" + filename)
                .getContentAsString(StandardCharsets.UTF_8)
                .replace("scm_inv_service.", "scm_inv_service_h2.");
        return namedJdbc.queryForList(sql, parameters());
    }

    private Map<String, Object> parameters() {
        Map<String, Object> values = new HashMap<>();
        values.put("companyId", 7L);
        values.put("type", null);
        values.put("warehouse", null);
        values.put("site", null);
        return values;
    }

    private void prepareSearchSchema() {
        if (searchSchemaReady) {
            return;
        }
        jdbc.execute("ALTER TABLE scm_inv_service_h2.warehouse ADD COLUMN code VARCHAR DEFAULT 'W'");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.warehouse ADD COLUMN site_id BIGINT DEFAULT 10");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.item ADD COLUMN goods_type_id BIGINT");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.item ADD COLUMN goods_group_id BIGINT");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.item_warehouse ADD COLUMN location_id BIGINT");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.lot_master ADD COLUMN location_id BIGINT");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.site (id BIGINT, company_id BIGINT, code VARCHAR, name VARCHAR)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.site VALUES (10, 7, 'S', 'Site'), (10, 8, 'S8', 'Site 8')");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.category (id BIGINT, company_id BIGINT, code VARCHAR, name VARCHAR, type VARCHAR)");
        searchSchemaReady = true;
    }

    private BigDecimal number(Map<String, Object> row, String column) {
        return new BigDecimal(row.get(column).toString());
    }
}
