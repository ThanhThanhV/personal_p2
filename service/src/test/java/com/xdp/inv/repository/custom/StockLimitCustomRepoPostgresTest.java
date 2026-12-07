package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;

import com.xdp.inv.repository.custom.StockLimitCustomRepo.Balance;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@EnabledIfEnvironmentVariable(named = "EXPIRY_POSTGRES_TEST", matches = "true")
class StockLimitCustomRepoPostgresTest {
    @Test
    void totalsAllWarehousesByItemAndUnitWithoutDependingOnSiteWarehouseCatalogs() throws Exception {
        String url = required("EXPIRY_TEST_DB_URL");
        assertThat(url).startsWith("jdbc:postgresql://127.0.0.1:").endsWith("/scm_expiry_it");
        DriverManagerDataSource source = new DriverManagerDataSource(url, required("EXPIRY_TEST_DB_USER"), "");
        try (Connection connection = source.getConnection(); Statement sql = connection.createStatement();
             ResultSet rows = sql.executeQuery("SELECT current_setting('data_directory')")) {
            assertThat(rows.next()).isTrue();
            assertThat(Path.of(rows.getString(1)).toRealPath())
                    .isEqualTo(Path.of(required("EXPIRY_TEST_DATA_DIRECTORY")).toRealPath());
        }
        JdbcTemplate jdbc = new JdbcTemplate(source);
        String schema = "limit_stock_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE SCHEMA " + schema);
        try {
            jdbc.execute("CREATE TABLE " + schema +
                    ".item_warehouse (id bigint GENERATED ALWAYS AS IDENTITY, company_id bigint,item_id bigint,"
                    + "warehouse_id bigint,status integer,unit text,on_hand numeric,allocated numeric DEFAULT 0)");
            jdbc.execute("INSERT INTO " + schema +
                    ".item_warehouse (company_id,item_id,warehouse_id,status,unit,on_hand) VALUES"
                    + "(137,1,10,1,'EA',100),(137,1,20,1,'EA',300),(137,1,20,1,'BOX',2),"
                    + "(137,1,10,0,'EA',999),(138,1,10,1,'EA',999),(137,2,10,1,'EA',999)");
            jdbc.execute("CREATE TABLE " + schema + ".item_warehouse_allocation (company_id bigint,"
                    +
                    "item_warehouse_id bigint,type text,header_id bigint,status integer,state text,remaining_quantity numeric)");
            jdbc.execute("UPDATE " + schema + ".item_warehouse SET allocated=60 WHERE id=1");
            jdbc.execute("INSERT INTO " + schema + ".item_warehouse_allocation VALUES"
                    + "(137,1,'GI',5,1,'HOLD',20),(137,1,'GI',5,1,'CONFIRMED',10),"
                    + "(137,1,'GI',6,1,'HOLD',15),(138,1,'GI',5,1,'HOLD',999),"
                    + "(137,1,'REQ_GI',5,1,'HOLD',999),(137,1,'GI',5,1,'CANCELLED',999),"
                    + "(137,1,'GI',5,0,'HOLD',999),(137,1,'GI',5,1,'EXECUTED',999)");
            MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
            when(catalog.itemsByCodes(any(RequestContext.class), eq(Set.of("A"))))
                    .thenReturn(Map.of("A", ItemDTO.builder().id(1L).code("A").build()));
            StockLimitCustomRepo repo = new StockLimitCustomRepo(new NamedParameterJdbcTemplate(source), catalog);
            ReflectionTestUtils.setField(repo, "dbSchema", schema);
            List<BaseTransactionDTO> rows = repo.stock(RequestContext.of(137L, "stock-test"),
                    Set.of("A"), Set.of("IGNORED"), Set.of("IGNORED"));
            assertThat(rows).hasSize(2).allSatisfy(row -> {
                assertThat(row.getItemCode()).isEqualTo("A");
                assertThat(row.getSiteCode()).isNull();
                assertThat(row.getWarehouseCode()).isNull();
            });
            Map<String, BigDecimal> quantities = rows.stream()
                    .collect(Collectors.toMap(BaseTransactionDTO::getUnit, BaseTransactionDTO::getQuantity));
            assertThat(quantities.get("EA")).isEqualByComparingTo("400");
            assertThat(quantities.get("BOX")).isEqualByComparingTo("2");
            Balance fresh = (Balance) rows.stream().filter(row -> "EA".equals(row.getUnit())).findFirst().orElseThrow();
            assertThat(fresh.getAllocated()).isEqualByComparingTo("60");
            assertThat(fresh.getOwnQuantity()).isZero();
            Balance own = (Balance) repo.stock(RequestContext.of(137L, "stock-test"), Set.of("A"),
                            Set.of(), Set.of(), 5L).stream().filter(row -> "EA".equals(row.getUnit())).findFirst()
                    .orElseThrow();
            assertThat(own.getQuantity()).isEqualByComparingTo("400");
            assertThat(own.getAllocated()).isEqualByComparingTo("60");
            assertThat(own.getOwnQuantity()).isEqualByComparingTo("30");
            jdbc.update("UPDATE " + schema + ".item_warehouse SET allocated=80 WHERE id=1");
            Balance changed = (Balance) repo.stock(RequestContext.of(137L, "stock-test"), Set.of("A"),
                    Set.of(), Set.of()).stream().filter(row -> "EA".equals(row.getUnit())).findFirst().orElseThrow();
            assertThat(changed.getAllocated()).isEqualByComparingTo("80");
        } finally {
            jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    private static String required(String name) {
        String value = System.getenv(name);
        assertThat(value).as(name).isNotBlank();
        return value;
    }
}
