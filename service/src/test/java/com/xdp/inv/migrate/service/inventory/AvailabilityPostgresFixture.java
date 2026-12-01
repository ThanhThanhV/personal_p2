package com.xdp.inv.migrate.service.inventory;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Fixture riêng cho query tồn, chỉ chạy trên cluster loopback đúng database/data_directory và schema UUID. */
final class AvailabilityPostgresFixture {

    private AvailabilityPostgresFixture() {
    }

    static void runFixture(Scenario scenario) throws Exception {
        String url = System.getenv("WAC_TEST_DB_URL");
        assertThat(url).startsWith("jdbc:postgresql://127.0.0.1:").endsWith("/scm_wac_it");
        DriverManagerDataSource source = new DriverManagerDataSource(url, System.getenv("WAC_TEST_DB_USER"), "");
        String schema = "availability_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = source.getConnection(); Statement raw = connection.createStatement()) {
            try (ResultSet check = raw.executeQuery("SELECT current_database(),current_setting('data_directory')")) {
                assertThat(check.next()).isTrue();
                assertThat(check.getString(1)).isEqualTo("scm_wac_it");
                assertThat(Path.of(check.getString(2)).toRealPath())
                        .isEqualTo(Path.of(System.getenv("WAC_TEST_DATA_DIRECTORY")).toRealPath());
            }
            try {
                raw.execute("CREATE SCHEMA " + schema);
                String columns = "id BIGINT PRIMARY KEY,company_id BIGINT NOT NULL,status INT DEFAULT 1,"
                        + "item_id BIGINT,site_id BIGINT,warehouse_id BIGINT,location_id BIGINT,"
                        + "location_type VARCHAR,unit VARCHAR,code VARCHAR,name VARCHAR,"
                        + "on_hand NUMERIC,allocated NUMERIC,available NUMERIC,"
                        + "item_warehouse_id BIGINT,type VARCHAR,ref_id BIGINT,state VARCHAR,"
                        + "remaining_quantity NUMERIC,"
                        + "inv_header_id BIGINT,trans_date TIMESTAMPTZ,command VARCHAR,quantity NUMERIC,"
                        + "cancelled BOOLEAN,data TEXT";
                for (String table : List.of("item", "site", "warehouse", "warehouse_location", "item_warehouse",
                        "item_warehouse_allocation", "item_warehouse_history", "inv_header")) {
                    raw.execute("CREATE TABLE " + schema + "." + table + "(" + columns + ")");
                }
                raw.execute("INSERT INTO " + schema + ".item(id,company_id,code,unit) VALUES(20,137,'ITEM','EA')");
                NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(source) {
                    @Override
                    public <T> List<T> query(String sql, Map<String, ?> params, RowMapper<T> mapper) {
                        // Lookup MD giả lập cũng phải đọc schema UUID, giống queryForObject của fixture.
                        return super.query(sql.replace("scm_inv_service", schema), params, mapper);
                    }

                    @Override
                    public <T> T queryForObject(String sql, Map<String, ?> params, Class<T> type) {
                        return super.queryForObject(sql.replace("scm_inv_service", schema), params, type);
                    }
                };
                Statement fixture = (Statement) Proxy.newProxyInstance(
                        Statement.class.getClassLoader(), new Class<?>[]{Statement.class}, (proxy, method, args) -> {
                            if (args != null && args.length > 0 && args[0] instanceof String sql) {
                                args[0] = sql.replace("fixture.", schema + ".");
                            }
                            return method.invoke(raw, args);
                        });
                scenario.run(fixture, jdbc, schema);
            } finally {
                raw.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            }
        }
    }

    @FunctionalInterface
    interface Scenario {
        void run(Statement sql, NamedParameterJdbcTemplate jdbc, String schema) throws Exception;
    }
}
