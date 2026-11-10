package com.xdp.inv.report.shift_handover;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.inv.report.shift_handover.service.ShiftHandoverReportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.user.share.UserService;
import com.xdp.inv.report.shift_handover.dto.*;
import com.xdp.inv.warehouse_location.dto.*;
import com.xdp.inv.warehouse_location.repository.WarehouseLocationOptionsRepository;
import com.xdp.inv.report.shift_handover.repository.ShiftHandoverReportRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.yaml.snakeyaml.Yaml;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// Opt-in PostgreSQL: chỉ đọc kiểu bảng hiện có, dữ liệu fixture nằm trong CTE của từng SELECT.
// Không INSERT/DDL, không H2, không thay dữ liệu beta; mọi kết nối readOnly và rollback cuối test.
@EnabledIfEnvironmentVariable(named = "SCM_INV_REPORT_BETA_VERIFY", matches = "true")
class ShiftHandoverReportPostgresTest {
    @Test
    void hierarchyFiltersOptionsTenantAndAmountsUseProductionSql() throws Exception {
        Map<String, Object> config = new Yaml().load(Files.readString(
                Path.of("src/main/resources/application-beta.yml")));
        String url = "jdbc:postgresql://" + config.get("DB_HOST") + ":" + config.get("DB_PORT") + "/" + config.get("DB_NAME");
        try (var db = DriverManager.getConnection(url, String.valueOf(config.get("DB_USERNAME")),
                String.valueOf(config.get("DB_PASSWORD")))) {
            db.setReadOnly(true);
            db.setAutoCommit(false);
            try {
                try (var statement = db.createStatement()) {
                    statement.execute("SET LOCAL statement_timeout='30s'");
                }
                var jdbc = new FixtureJdbc(new SingleConnectionDataSource(db, true));
                var plain = new NamedParameterJdbcTemplate(new SingleConnectionDataSource(db, true));
                assertThat(plain.queryForObject(jdbc.fixtureSql(
                        "WITH RECURSIVE x AS (SELECT 1) SELECT count(*) FROM fixture_inv_header WHERE company_id=100 AND status=1"),
                        Map.of(), Long.class)).isEqualTo(3);
                var repository = new ShiftHandoverReportRepository(jdbc);
                ReflectionTestUtils.setField(repository, "schema", "scm_inv_service");
                ReportScalePolicy scale = mock(ReportScalePolicy.class);
                when(scale.resolve(any())).thenReturn(new ReportScalePolicy.Scale(2, 3));
                ShiftHandoverReportService service = new ShiftHandoverReportService(repository, scale,
                        mock(UnitSharedService.class), mock(UserService.class), jdbc.mdCatalog(), new ObjectMapper());
                var request = new ShiftHandoverReportRequest();
                request.setFromDate(Instant.parse("2026-10-07T00:00:00Z"));
                request.setToDate(Instant.parse("2026-10-08T00:00:00Z"));
                var all = service.search(RequestContext.of(100L, "tester"), request, 0, 50, ShiftHandoverReportSort.AMOUNT, "DESC");
                assertThat(all.totalElements()).isEqualTo(3);
                assertThat(all.totals().quantity()).isEqualByComparingTo("3");
                assertThat(all.totals().amount()).isEqualByComparingTo("26");
                // Query thật PostgreSQL phải parse đủ alias và sort, kể cả kỳ không có phát sinh.
                var byDate = service.search(RequestContext.of(100L, "tester"), request, 0, 50,
                        ShiftHandoverReportSort.TRANSACTION_DATE, "DESC");
                assertThat(byDate.totalElements()).isEqualTo(3);
                assertThat(byDate.content()).extracting(r -> r.getTransDate()).isSortedAccordingTo(java.util.Comparator.reverseOrder());
                var emptyPeriod = new ShiftHandoverReportRequest();
                emptyPeriod.setFromDate(Instant.parse("2026-10-07T17:00:00.000Z"));
                emptyPeriod.setToDate(Instant.parse("2026-10-08T16:59:59.999Z"));
                var empty = service.search(RequestContext.of(100L, "tester"), emptyPeriod, 0, 50,
                        ShiftHandoverReportSort.TRANSACTION_DATE, "DESC");
                assertThat(empty.content()).isEmpty();
                assertThat(empty.totalElements()).isZero();
                assertThat(empty.totals().amount()).isEqualByComparingTo("0");
                var row = all.content().stream().filter(r -> Long.valueOf(102).equals(r.getLocationId())).findFirst().orElseThrow();
                assertThat(row.getInvTransactionCode()).isEqualTo("T1");
                assertThat(row.getSiteCode()).isEqualTo("S1");
                assertThat(row.getSiteName()).isEqualTo("Nhà máy 1");
                assertThat(row.getItemCode()).isEqualTo("I1");
                assertThat(row.getItemName()).isEqualTo("Vật tư 1");
                assertThat(row.getWarehouseCode()).isEqualTo("W1");
                assertThat(row.getRackName()).isEqualTo("Kệ 1");
                assertThat(row.getCellId()).isEqualTo(102L);
                assertThat(row.getCellCode()).isEqualTo("R1");
                assertThat(row.getCellName()).isEqualTo("Hàng 1");
                assertThat(row.getRefHeaderCode()).isEqualTo("AUD-1");
                assertThat(row.getZoneCode()).isEqualTo("Z1");
                assertThat(row.getZoneName()).isEqualTo("Khu 1");
                assertThat(row.getRackCode()).isEqualTo("K1");
                assertThat(row.getRowCode()).isEqualTo("R1");
                assertThat(row.getWarehouseName()).isEqualTo("Kho 1");
                assertThat(row.getTotalUnitCost()).isEqualByComparingTo("14");

                request.setZoneIds(List.of(100L, 200L));
                request.setRackIds(List.of(101L, 201L));
                var filtered = service.search(RequestContext.of(100L, "tester"), request, 0, 50, ShiftHandoverReportSort.AMOUNT, "DESC");
                assertThat(filtered.totalElements()).isEqualTo(2);
                assertThat(filtered.totals().amount()).isEqualByComparingTo("-14");
                request.setRowCodes(List.of("r1"));
                assertThat(service.search(RequestContext.of(100L, "tester"), request, 0, 50, ShiftHandoverReportSort.AMOUNT, "DESC").totalElements()).isEqualTo(1);
                request.setCellIds(List.of(102L, 202L));
                request.setCellCodes(List.of("r1"));
                request.setRefHeaderCodes(List.of("AUD-1"));
                assertThat(service.search(RequestContext.of(100L, "tester"), request, 0, 50, ShiftHandoverReportSort.AMOUNT, "DESC").totalElements()).isEqualTo(1);
                request.setCellCodes(List.of("r2"));
                assertThat(service.search(RequestContext.of(100L, "tester"), request, 0, 50, ShiftHandoverReportSort.AMOUNT, "DESC").totalElements()).isZero();
                request.setCellCodes(List.of("r1"));
                request.setCreatorIds(List.of("other"));
                assertThat(service.search(RequestContext.of(100L, "tester"), request, 0, 50, ShiftHandoverReportSort.AMOUNT, "DESC").totalElements()).isZero();
                request.setCreatorIds(List.of("u1"));
                request.setTransactions(List.of("ADJ-IN"));
                request.setItemIds(List.of(1L));
                request.setStatuses(List.of(1));
                assertThat(service.search(RequestContext.of(100L, "tester"), request, 0, 50, ShiftHandoverReportSort.AMOUNT, "DESC").totalElements()).isEqualTo(1);
                request.setStatuses(List.of(0));
                assertThat(service.search(RequestContext.of(100L, "tester"), request, 0, 50, ShiftHandoverReportSort.AMOUNT, "DESC").totalElements()).isZero();

                var optionsRepository = new WarehouseLocationOptionsRepository(jdbc);
                ReflectionTestUtils.setField(optionsRepository, "schema", "scm_inv_service");
                var options = new WarehouseLocationOptionsRequest();
                options.setWarehouseIds(List.of(10L, 11L));
                assertThat(optionsRepository.locationOptions(100L, WarehouseLocationLevel.ZONE, options, 0, 50).getContent())
                        .extracting(WarehouseLocationOption::code).containsExactly("Z1", "Z2");
                options.setZoneIds(List.of(100L, 200L));
                assertThat(optionsRepository.locationOptions(100L, WarehouseLocationLevel.RACK, options, 0, 50).getContent())
                        .extracting(WarehouseLocationOption::code).containsExactly("K1", "K2");
                options.setRackIds(List.of(101L, 201L));
                assertThat(optionsRepository.locationOptions(100L, WarehouseLocationLevel.ROW, options, 0, 50).getContent())
                        .extracting(WarehouseLocationOption::code).containsExactly("R1", "R2");
                assertThat(optionsRepository.locationOptions(100L, WarehouseLocationLevel.CELL, options, 0, 50).getContent())
                        .extracting(WarehouseLocationOption::code).containsExactly("R1", "R2");
                var emptyPage = optionsRepository.locationOptions(100L, WarehouseLocationLevel.ROW, options, 99, 1);
                assertThat(emptyPage.getContent()).isEmpty();
                assertThat(emptyPage.getTotalElements()).isEqualTo(2);
                options.setWarehouseIds(List.of(10L));
                options.setZoneIds(List.of(200L));
                assertThat(optionsRepository.locationOptions(100L, WarehouseLocationLevel.ROW, options, 0, 50).getTotalElements()).isZero();
                assertThat(db.isReadOnly()).isTrue();
            } finally {
                db.rollback();
            }
        }
    }

    private static class FixtureJdbc extends NamedParameterJdbcTemplate {
        private final Map<String, String> fixtures = new LinkedHashMap<>();

        FixtureJdbc(SingleConnectionDataSource dataSource) {
            super(dataSource);
            fixtures.put("inv_header", """
                    [{"id":1,"company_id":100,"status":1,"transaction":"ADJ-IN","type":"DIRECT","code":"H1","trans_date":"2026-10-07 12:00:00","create_by":"u1"},
                     {"id":2,"company_id":100,"status":1,"transaction":"GI","code":"H2","trans_date":"2026-10-07 13:00:00","create_by":"u1"},
                     {"id":3,"company_id":100,"status":0,"transaction":"GR","code":"DRAFT","trans_date":"2026-10-07 13:00:00"},
                     {"id":4,"company_id":200,"status":1,"transaction":"GR","code":"OTHER","trans_date":"2026-10-07 13:00:00"},
                     {"id":5,"company_id":100,"status":1,"transaction":"GR","code":"WH-ONLY","trans_date":"2026-10-07 14:00:00","create_by":"u1"}]
                    """);
            fixtures.put("inv_transaction", """
                    [{"id":1,"inv_header_id":1,"code":"T1","ref_type":"AUDIT","ref_header_code":"AUD-1","company_id":100,"status":1,"item_id":1,"site_id":1,"warehouse_id":10,"location_id":102,"unit":"KG","quantity":2,"unit_cost":14,"total_amount":28},
                     {"id":2,"inv_header_id":2,"company_id":100,"status":1,"item_id":1,"site_id":2,"warehouse_id":11,"location_id":202,"unit":"KG","quantity":3,"unit_cost":14,"total_amount":42},
                     {"id":3,"inv_header_id":3,"company_id":100,"status":1,"item_id":1,"site_id":1,"warehouse_id":10,"unit":"KG","quantity":100,"total_amount":1000},
                     {"id":4,"inv_header_id":4,"company_id":200,"status":1,"item_id":1,"site_id":1,"warehouse_id":10,"unit":"KG","quantity":100,"total_amount":1000},
                     {"id":5,"inv_header_id":5,"company_id":100,"status":1,"item_id":1,"site_id":1,"warehouse_id":10,"unit":"KG","quantity":4,"unit_cost":10,"total_amount":40}]
                    """);
            fixtures.put("lot_transaction", "[]");
            fixtures.put("lot_history", "[]");
            fixtures.put("lot_master", "[]");
            fixtures.put("item", """
                    [{"id":1,"company_id":100,"code":"I1","name":"Vật tư 1","unit":"KG"}]
                    """);
            fixtures.put("site", """
                    [{"id":1,"company_id":100,"code":"S1","name":"Nhà máy 1"},{"id":2,"company_id":100,"code":"S2","name":"Nhà máy 2"}]
                    """);
            fixtures.put("warehouse", """
                    [{"id":10,"company_id":100,"site_id":1,"code":"W1","name":"Kho 1"},{"id":11,"company_id":100,"site_id":2,"code":"W2","name":"Kho 2"}]
                    """);
            fixtures.put("warehouse_location", """
                    [{"id":100,"company_id":100,"warehouse_id":10,"code":"Z1","name":"Khu 1","type":"zone","status":1},
                     {"id":101,"company_id":100,"warehouse_id":10,"parent_id":100,"code":"K1","name":"Kệ 1","type":"rack","status":1},
                     {"id":102,"company_id":100,"warehouse_id":10,"parent_id":101,"code":"R1","name":"Hàng 1","type":"row","status":1},
                     {"id":200,"company_id":100,"warehouse_id":11,"code":"Z2","name":"Khu 2","type":"ZONE","status":1},
                     {"id":201,"company_id":100,"warehouse_id":11,"parent_id":200,"code":"K2","name":"Kệ 2","type":"RACK","status":1},
                     {"id":202,"company_id":100,"warehouse_id":11,"parent_id":201,"code":"R2","name":"Hàng 2","type":"BIN","status":1},
                     {"id":300,"company_id":200,"warehouse_id":10,"code":"OTHER","name":"Khác tenant","type":"ZONE","status":1},
                     {"id":400,"company_id":100,"warehouse_id":10,"parent_id":400,"code":"LOOP","type":"UNKNOWN","status":1}]
                    """);
        }

        private String fixtureSql(String sql) {
            // Runtime resource giữ SQL cũ trong comment; chỉ inject fixture vào câu SQL đang chạy.
            if (sql.contains("*/")) {
                sql = sql.substring(sql.indexOf("*/") + 2).stripLeading();
            }
            var prefix = new StringBuilder("WITH RECURSIVE ");
            fixtures.forEach((table, json) -> prefix.append("fixture_").append(table)
                    .append(" AS (SELECT * FROM json_populate_recordset(NULL::scm_inv_service.").append(table)
                    .append(", '").append(json.replace("'", "''")).append("')), "));
            for (var table : fixtures.keySet()) {
                sql = sql.replace("scm_inv_service." + table + " ", "fixture_" + table + " ");
            }
            if (sql.startsWith("WITH RECURSIVE ")) {
                return prefix + sql.substring("WITH RECURSIVE ".length());
            }
            if (sql.startsWith("WITH ")) {
                return prefix + sql.substring("WITH ".length());
            }
            return prefix.substring(0, prefix.length() - 2) + " " + sql;
        }

        private MdInventoryCatalog mdCatalog() throws JsonProcessingException {
            ObjectMapper mapper = new ObjectMapper().setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
            List<ItemDTO> itemRows = mapper.readerForListOf(ItemDTO.class).readValue(fixtures.get("item"));
            List<SiteDTO> siteRows = mapper.readerForListOf(SiteDTO.class).readValue(fixtures.get("site"));
            List<WarehouseDTO> warehouseRows = mapper.readerForListOf(WarehouseDTO.class).readValue(fixtures.get("warehouse"));
            List<WarehouseLocationDTO> locationRows = mapper.readerForListOf(WarehouseLocationDTO.class).readValue(fixtures.get("warehouse_location"));
            ItemSharedService items = mock(ItemSharedService.class);
            SiteSharedService sites = mock(SiteSharedService.class);
            WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
            WarehouseLocationSharedService locations = mock(WarehouseLocationSharedService.class);
            when(items.findMapByIds(anyLong(), anyString(), any())).thenReturn(itemRows.stream()
                    .filter(row -> Long.valueOf(100).equals(row.getCompanyId())).collect(Collectors.toMap(ItemDTO::getId, row -> row)));
            when(sites.findMapByIds(anyLong(), anyString(), any())).thenReturn(siteRows.stream()
                    .filter(row -> Long.valueOf(100).equals(row.getCompanyId())).collect(Collectors.toMap(SiteDTO::getId, row -> row)));
            when(warehouses.findMapByIds(anyLong(), anyString(), any())).thenReturn(warehouseRows.stream()
                    .filter(row -> Long.valueOf(100).equals(row.getCompanyId())).collect(Collectors.toMap(WarehouseDTO::getId, row -> row)));
            when(locations.resolveHierarchy(anyLong(), anyString(), any())).thenReturn(locationRows.stream()
                    .filter(row -> Long.valueOf(100).equals(row.getCompanyId())).toList());
            return new MdInventoryCatalog(mock(CategorySharedService.class), items, sites, warehouses, locations);
        }

        @Override
        public <T> List<T> query(String sql, SqlParameterSource parameters, RowMapper<T> mapper) {
            return super.query(fixtureSql(sql), parameters, mapper);
        }

        @Override
        public List<Map<String, Object>> queryForList(String sql, SqlParameterSource parameters) {
            // Không gọi override query thêm lần nữa.
            return super.query(fixtureSql(sql), parameters, new org.springframework.jdbc.core.ColumnMapRowMapper());
        }
    }
}

