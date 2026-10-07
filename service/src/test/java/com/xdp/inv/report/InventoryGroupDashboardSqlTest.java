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
class InventoryGroupDashboardSqlTest {

    @Test
    void groupsInventoryAndHeldValueWithExactDashboardColumns() throws Exception {
        var source = new DriverManagerDataSource(
                "jdbc:h2:mem:inventory_group_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "sa", "");
        source.setDriverClassName("org.h2.Driver");
        var jdbc = new JdbcTemplate(source);
        var named = new NamedParameterJdbcTemplate(source);
        jdbc.execute("CREATE SCHEMA scm_inv_service_h2");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.warehouse (id BIGINT, company_id BIGINT, name VARCHAR)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.category (id BIGINT, company_id BIGINT, type VARCHAR, name VARCHAR)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.item (id BIGINT, company_id BIGINT, name VARCHAR, unit VARCHAR, pricing_method VARCHAR, last_cost NUMERIC, standard_cost NUMERIC, goods_group_id BIGINT)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.item_warehouse (company_id BIGINT, site_id BIGINT, warehouse_id BIGINT, item_id BIGINT, unit VARCHAR, on_hand NUMERIC, allocated NUMERIC, status INT)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.item_site (company_id BIGINT, site_id BIGINT, item_id BIGINT, unit VARCHAR, average_cost NUMERIC, status INT)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.lot_master (id BIGINT, company_id BIGINT, site_id BIGINT, warehouse_id BIGINT, item_id BIGINT, unit VARCHAR, available NUMERIC, unit_cost NUMERIC, inv_transaction_id BIGINT, status INT)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.inv_transaction (id BIGINT, company_id BIGINT, standard_cost NUMERIC)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.inv_header (id BIGINT, company_id BIGINT, status INT)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.lot_transaction (id BIGINT, company_id BIGINT, lot_id BIGINT, inv_header_id BIGINT, standard_cost NUMERIC, create_date TIMESTAMP)");

        jdbc.execute("INSERT INTO scm_inv_service_h2.warehouse VALUES (1, 7, 'Kho A'), (1, 8, 'Other tenant')");
        jdbc.execute("INSERT INTO scm_inv_service_h2.category VALUES (100, 7, 'goods-group', 'Nhóm A'), (200, 7, 'goods-group', 'Nhóm B'), (300, 7, 'goods-group', 'Nhóm C'), (400, 7, 'goods-group', 'Nhóm D'), (100, 8, 'goods-group', 'Other tenant')");
        jdbc.execute("INSERT INTO scm_inv_service_h2.item VALUES (1, 7, 'WAC', 'EA', 'MOVING_AVERAGE', 99, 0, 100), (2, 7, 'Lot', 'EA', 'FIFO', 99, 0, 100), (3, 7, 'Standard', 'EA', 'STANDARD_COST', 99, 999, 200), (4, 7, 'Free', 'EA', 'NO_COST', 99, 0, 300), (5, 7, 'Invalid hold', 'EA', 'MOVING_AVERAGE', 5, 0, 400), (1, 8, 'Other', 'EA', 'MOVING_AVERAGE', 999, 0, 100)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.item_warehouse VALUES (7, 10, 1, 1, 'EA', 3, 1, 1), (7, 10, 1, 1, 'EA', 7, 3, 1), (7, 10, 1, 2, 'EA', 5, 2, 1), (7, 10, 1, 3, 'EA', 4, 1, 1), (7, 10, 1, 4, 'EA', 2, 1, 1), (7, 10, 1, 5, 'EA', 1, 2, 1), (8, 10, 1, 1, 'EA', 900, 900, 1), (7, 10, 1, 1, 'EA', 900, 900, 0)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.item_site VALUES (7, 10, 1, 'EA', 5, 1), (7, 10, 5, 'EA', 5, 1), (8, 10, 1, 'EA', 999, 1)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.lot_master VALUES (21, 7, 10, 1, 2, 'EA', 2, 7, NULL, 1), (22, 7, 10, 1, 2, 'EA', 3, 9, NULL, 1), (31, 7, 10, 1, 3, 'EA', 1, 100, NULL, 1), (32, 7, 10, 1, 3, 'EA', 3, 200, NULL, 1)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.inv_header VALUES (1, 7, 1)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.lot_transaction VALUES (1, 7, 31, 1, 10, TIMESTAMP '2026-01-01 00:00:00'), (2, 7, 32, 1, 20, TIMESTAMP '2026-01-01 00:00:00')");

        jdbc.execute("ALTER TABLE scm_inv_service_h2.warehouse ADD COLUMN code VARCHAR DEFAULT 'W'");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.warehouse ADD COLUMN site_id BIGINT DEFAULT 10");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.category ADD COLUMN code VARCHAR");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.item ADD COLUMN goods_type_id BIGINT");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.item_warehouse ADD COLUMN location_id BIGINT");
        jdbc.execute("ALTER TABLE scm_inv_service_h2.lot_master ADD COLUMN location_id BIGINT");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.site (id BIGINT, company_id BIGINT, code VARCHAR, name VARCHAR)");
        jdbc.execute("INSERT INTO scm_inv_service_h2.site VALUES (10, 7, 'S', 'Site'), (10, 8, 'S8', 'Site 8')");

        List<Map<String, Object>> amounts = query(named, "inventory_group_value_reserve.sql");
        assertThat(amounts).hasSize(4);
        assertThat(amounts.getFirst().keySet()).containsExactlyInAnyOrder(
                "Nhóm sản phẩm", "Hàng tồn kho", "Dự phòng hàng tồn kho");
        assertThat(amounts.getFirst().get("Nhóm sản phẩm")).isEqualTo("Nhóm A");
        assertThat(number(amounts.getFirst(), "Hàng tồn kho")).isEqualByComparingTo("91");
        assertThat(number(amounts.getFirst(), "Dự phòng hàng tồn kho")).isEqualByComparingTo("36.4");
        assertThat(number(amounts.get(1), "Hàng tồn kho")).isEqualByComparingTo("70");
        assertThat(number(amounts.get(1), "Dự phòng hàng tồn kho")).isEqualByComparingTo("17.5");
        assertThat(amounts.get(2).get("Dự phòng hàng tồn kho")).isNull();

        List<Map<String, Object>> ratios = query(named, "inventory_group_reserve_ratio.sql");
        assertThat(ratios).hasSize(4);
        assertThat(ratios.getFirst().keySet()).containsExactlyInAnyOrder(
                "Nhóm sản phẩm", "% Dự phòng hàng  tồn kho");
        assertThat(ratios.getFirst().get("Nhóm sản phẩm")).isEqualTo("Nhóm A");
        assertThat(number(ratios.getFirst(), "% Dự phòng hàng  tồn kho")).isEqualByComparingTo("0.4");
        assertThat(number(ratios.get(1), "% Dự phòng hàng  tồn kho")).isEqualByComparingTo("0.25");
        assertThat(ratios.get(2).get("% Dự phòng hàng  tồn kho")).isNull();
        assertThat(ratios.get(3).get("% Dự phòng hàng  tồn kho")).isNull();

        List<Map<String, Object>> stockValues = query(named, "inventory_group_stock_value.sql");
        assertThat(stockValues).hasSize(4);
        assertThat(stockValues.getFirst().keySet()).containsExactlyInAnyOrder("group", "Giá trị tồn kho");
        for (int index = 0; index < stockValues.size(); index++) {
            assertThat(stockValues.get(index).get("group"))
                    .isEqualTo(amounts.get(index).get("Nhóm sản phẩm"));
            assertThat(number(stockValues.get(index), "Giá trị tồn kho"))
                    .isEqualByComparingTo(number(amounts.get(index), "Hàng tồn kho"));
        }
    }

    private List<Map<String, Object>> query(NamedParameterJdbcTemplate jdbc, String filename) throws Exception {
        String sql = new ClassPathResource("report/dashboard/inventory_group/" + filename)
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
