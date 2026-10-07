package com.xdp.inv.report;

import org.junit.jupiter.api.Disabled;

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
class InventorySalesDashboardSqlTest {

    @Test
    void returnsNetIssuedSalesAndCurrentStockRatioWithExactColumns() throws Exception {
        var source = new DriverManagerDataSource(
                "jdbc:h2:mem:inventory_sales_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "sa", "");
        source.setDriverClassName("org.h2.Driver");
        var jdbc = new JdbcTemplate(source);
        var named = new NamedParameterJdbcTemplate(source);
        jdbc.execute("CREATE SCHEMA scm_inv_service_h2");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.item (id BIGINT, company_id BIGINT, name VARCHAR, unit VARCHAR, goods_group_id BIGINT)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.category (id BIGINT, company_id BIGINT, type VARCHAR, name VARCHAR)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.warehouse (id BIGINT, company_id BIGINT)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.item_warehouse (company_id BIGINT, warehouse_id BIGINT, item_id BIGINT, on_hand NUMERIC, status INT)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.inv_header (id BIGINT, company_id BIGINT, status INT, canceled BOOLEAN, ref_type VARCHAR, transaction VARCHAR, trans_type VARCHAR)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.inv_transaction (id BIGINT, company_id BIGINT, inv_header_id BIGINT, item_id BIGINT, base_quantity NUMERIC, base_unit VARCHAR, quantity NUMERIC, unit VARCHAR, status INT)");

        jdbc.execute("INSERT INTO scm_inv_service_h2.category VALUES (100, 7, 'goods-group', 'Nhóm A'), (200, 7, 'goods-group', 'Nhóm B'), (100, 8, 'goods-group', 'Other tenant')");
        jdbc.execute("INSERT INTO scm_inv_service_h2.item VALUES (1, 7, 'A', 'EA', 100), (2, 7, 'B', 'EA', 200), (1, 8, 'Other', 'EA', 100)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.warehouse VALUES (1, 7), (1, 8)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.item_warehouse VALUES (7, 1, 1, 20, 1), (7, 1, 1, 12, 1), (7, 1, 2, 5, 1), (7, 1, 1, 999, 0), (8, 1, 1, 999, 1)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.inv_header VALUES (1, 7, 1, FALSE, NULL, 'GI', 'GI-SO'), (2, 7, 1, FALSE, NULL, 'GI', 'GI-POS'), (3, 7, 1, FALSE, NULL, 'GI', 'SI'), (4, 7, 1, FALSE, NULL, 'GR', 'SR'), (5, 7, 1, TRUE, NULL, 'GI', 'GI-SO'), (6, 7, 1, FALSE, 'DOCUMENT-CANCEL', 'GI', 'GI-SO'), (7, 7, 0, FALSE, NULL, 'GI', 'GI-SO'), (8, 8, 1, FALSE, NULL, 'GI', 'GI-SO'), (9, 7, 1, FALSE, NULL, 'GI', 'GI-SO'), (10, 7, 1, FALSE, NULL, 'GR', 'SR'), (11, 7, 1, FALSE, NULL, 'GI', 'GI-SO')");
        jdbc.execute("INSERT INTO scm_inv_service_h2.inv_transaction VALUES (1, 7, 1, 1, 10, 'EA', 10, 'EA', 1), (2, 7, 2, 1, 5, 'EA', 5, 'EA', 1), (3, 7, 3, 1, NULL, NULL, 3, 'EA', 1), (4, 7, 4, 1, 2, 'EA', 2, 'EA', 1), (5, 7, 5, 1, 100, 'EA', 100, 'EA', 1), (6, 7, 6, 1, 100, 'EA', 100, 'EA', 1), (7, 7, 7, 1, 100, 'EA', 100, 'EA', 1), (8, 8, 8, 1, 999, 'EA', 999, 'EA', 1), (9, 7, 9, 2, 1, 'EA', 1, 'EA', 1), (10, 7, 10, 2, 1, 'EA', 1, 'EA', 1), (11, 7, 11, 1, 100, 'EA', 100, 'EA', 0)");

        jdbc.execute("ALTER TABLE scm_inv_service_h2.category ADD COLUMN code VARCHAR");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.item ADD COLUMN goods_type_id BIGINT");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.warehouse ADD COLUMN code VARCHAR DEFAULT 'W'");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.warehouse ADD COLUMN name VARCHAR DEFAULT 'Warehouse'");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.warehouse ADD COLUMN site_id BIGINT DEFAULT 10");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.item_warehouse ADD COLUMN location_id BIGINT");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.item_warehouse ADD COLUMN site_id BIGINT DEFAULT 10");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.inv_transaction ADD COLUMN site_id BIGINT DEFAULT 10");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.inv_transaction ADD COLUMN warehouse_id BIGINT DEFAULT 1");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.site (id BIGINT, company_id BIGINT, code VARCHAR, name VARCHAR)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.site VALUES (10, 7, 'S', 'Site'), (10, 8, 'S8', 'Site 8')");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.item_warehouse_history (company_id BIGINT, inv_transaction_id BIGINT, status INT, location_id BIGINT, site_id BIGINT, warehouse_id BIGINT)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.item_warehouse_history SELECT company_id, id, 1, NULL, 10, 1 FROM scm_inv_service_h2.inv_transaction");

        List<Map<String, Object>> sales = query(named, "inventory_group_sales_quantity.sql");
        assertThat(sales).hasSize(2);
        assertThat(sales.getFirst().keySet()).containsExactlyInAnyOrder("Nhóm sản phẩm", "Số lượng bán");
        assertThat(sales.getFirst().get("Nhóm sản phẩm")).isEqualTo("Nhóm A");
        assertThat(number(sales.getFirst(), "Số lượng bán")).isEqualByComparingTo("16");
        assertThat(number(sales.get(1), "Số lượng bán")).isZero();

        List<Map<String, Object>> ratios = query(named, "inventory_group_stock_sales_ratio.sql");
        assertThat(ratios).hasSize(2);
        assertThat(ratios.getFirst().keySet()).containsExactlyInAnyOrder("Nhóm sản phẩm", "Tỷ lệ tồn kho");
        assertThat(ratios.getFirst().get("Nhóm sản phẩm")).isEqualTo("Nhóm A");
        assertThat(number(ratios.getFirst(), "Tỷ lệ tồn kho")).isEqualByComparingTo("2");
        assertThat(ratios.get(1).get("Tỷ lệ tồn kho")).isNull();

        jdbc.execute("UPDATE scm_inv_service_h2.item_warehouse_history SET location_id = 99 WHERE inv_transaction_id = 1");
        List<Map<String, Object>> warehouseOnlySales = query(named, "inventory_group_sales_quantity.sql");
        assertThat(number(warehouseOnlySales.getFirst(), "Số lượng bán"))
                .isEqualByComparingTo("6");
    }

    private List<Map<String, Object>> query(NamedParameterJdbcTemplate jdbc, String filename) throws Exception {
        String sql = new ClassPathResource("report/dashboard/inventory_sales/" + filename)
                .getContentAsString(StandardCharsets.UTF_8)
                .replace("scm_inv_service.", "scm_inv_service_h2.");
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("companyId", 7L);
        parameters.put("type", null);
        parameters.put("warehouse", null);
        parameters.put("site", null);
        return jdbc.queryForList(sql, parameters);
    }

    private BigDecimal number(Map<String, Object> row, String column) {
        return new BigDecimal(row.get(column).toString());
    }
}
