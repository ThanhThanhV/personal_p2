package com.xdp.inv.migrate;

import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WacMigrationServiceTest {

    private NamedParameterJdbcTemplate jdbcTemplate;
    private WacMigrationService wacMigrationService;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
        wacMigrationService = new WacMigrationService(jdbcTemplate);
    }

    @Test
    @DisplayName("Recalculate WAC cho tất cả loại GR/GI, xử lý phiếu hủy DOCUMENT-CANCEL và đồng bộ giá vốn, total_amount")
    void recalculateWac_recalculatesAverageCost_and_syncsGiExport() {
        RequestContext context = RequestContext.of(10L, "test-user");
        MigrateRequest.RecalculateWacRequest request = MigrateRequest.RecalculateWacRequest.builder()
                .key("vip.hieuboy")
                .check(false)
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));

        // 1. Mock cost từ inv_transaction (GR%)
        Map<String, Object> txCostMap = Map.of(
                "inv_header_id", 100L,
                "site_id", 20L,
                "item_id", 30L,
                "total_qty", new BigDecimal("10.0"),
                "total_amount", new BigDecimal("100000.0")
        );
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("SUM(COALESCE(it.total_amount, 0)) AS total_amount")), anyMap()))
                .thenReturn(List.of(txCostMap));

        // 2. Mock tx list cho transaction_ids
        Map<String, Object> txListRow = Map.of(
                "id", 9001L,
                "inv_header_id", 100L,
                "site_id", 20L,
                "item_id", 30L
        );
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("SELECT it.id, it.inv_header_id, (COALESCE(it.site_id, 0)) AS site_id")), anyMap()))
                .thenReturn(List.of(txListRow));

        // 3. Mock history rows cho item_site
        Map<String, Object> histRow = new HashMap<>();
        histRow.put("id", 5001L);
        histRow.put("item_site_id", 20L);
        histRow.put("inv_header_id", 100L);
        histRow.put("quantity", new BigDecimal("10.0"));
        histRow.put("command", "INCREASE");
        histRow.put("ish_transaction_ids", null);
        histRow.put("ish_create_by", "user-creator");
        histRow.put("ish_create_date", new Date());
        histRow.put("ish_update_by", "user-updater");
        histRow.put("ish_modified_date", new Date());
        histRow.put("header_transaction", "GR-PO");
        histRow.put("header_status", 1L);
        histRow.put("header_canceled", false);
        histRow.put("header_ref_type", null);

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("FROM scm_inv_service.item_site_history_v2 ish")), anyMap()))
                .thenReturn(List.of(histRow));

        // 4. Mock site cost & GI% transactions cho Step 2
        Map<String, Object> siteCostRow = Map.of(
                "id", 20L,
                "site_id", 20L,
                "item_id", 30L,
                "average_cost", new BigDecimal("10000.0")
        );
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("FROM scm_inv_service.item_site_v2 WHERE company_id")), anyMap()))
                .thenReturn(List.of(siteCostRow));

        Map<String, Object> giTxRow = Map.of(
                "id", 9002L,
                "inv_header_id", 200L,
                "site_id", 20L,
                "item_id", 30L,
                "quantity", new BigDecimal("5.0"),
                "unit_cost", BigDecimal.ZERO
        );
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("ih.transaction LIKE 'GI%'")), anyMap()))
                .thenReturn(List.of(giTxRow));

        Map<String, Object> result = wacMigrationService.recalculateWac(context, request);

        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("checkOnly")).isEqualTo(false);
        assertThat(result.get("totalSitesProcessed")).isEqualTo(1);
        assertThat(result.get("totalHistoryRowsProcessed")).isEqualTo(1);
        assertThat(result.get("updatedGiTransactions")).isEqualTo(1);
        assertThat(result.get("updatedGiHeaders")).isEqualTo(1);

        verify(jdbcTemplate, atLeastOnce()).batchUpdate(contains("UPDATE scm_inv_service.item_site_v2"), any(SqlParameterSource[].class));
        verify(jdbcTemplate, atLeastOnce()).batchUpdate(contains("UPDATE scm_inv_service.item_site_history_v2"), any(SqlParameterSource[].class));
        verify(jdbcTemplate, atLeastOnce()).batchUpdate(contains("UPDATE scm_inv_service.inv_transaction"), any(SqlParameterSource[].class));
        verify(jdbcTemplate, atLeastOnce()).batchUpdate(contains("UPDATE scm_inv_service.lot_transaction"), any(SqlParameterSource[].class));
        verify(jdbcTemplate, atLeastOnce()).batchUpdate(contains("UPDATE scm_inv_service.inv_header"), any(SqlParameterSource[].class));
    }

    @Test
    @DisplayName("Kiểm tra API recalculateGrWac chạy độc lập tính lại WAC cho GR")
    void recalculateGrWac_standalone() {
        RequestContext context = RequestContext.of(10L, "test-user");
        MigrateRequest.RecalculateWacRequest request = MigrateRequest.RecalculateWacRequest.builder()
                .key("vip.hieuboy")
                .check(true)
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("SUM(COALESCE(it.total_amount, 0)) AS total_amount")), anyMap()))
                .thenReturn(Collections.emptyList());
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("SELECT it.id, it.inv_header_id")), anyMap()))
                .thenReturn(Collections.emptyList());
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("FROM scm_inv_service.item_site_history ish")), anyMap()))
                .thenReturn(Collections.emptyList());

        Map<String, Object> result = wacMigrationService.recalculateWacHistory(context, request);

        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("checkOnly")).isEqualTo(true);
        verify(jdbcTemplate, never()).batchUpdate(anyString(), any(SqlParameterSource[].class));
    }

    @Test
    @DisplayName("Kiểm tra API syncGiExportCost chạy độc lập đồng bộ giá vốn GI")
    void syncGiExportCost_standalone() {
        RequestContext context = RequestContext.of(10L, "test-user");
        MigrateRequest.RecalculateWacRequest request = MigrateRequest.RecalculateWacRequest.builder()
                .key("vip.hieuboy")
                .check(true)
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("FROM scm_inv_service.item_site WHERE company_id")), anyMap()))
                .thenReturn(Collections.emptyList());
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("ih.transaction LIKE 'GI%'")), anyMap()))
                .thenReturn(Collections.emptyList());

        Map<String, Object> result = wacMigrationService.syncGiExportCost(context, request);

        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("checkOnly")).isEqualTo(true);
        verify(jdbcTemplate, never()).batchUpdate(anyString(), any(SqlParameterSource[].class));
    }

    @Test
    @DisplayName("Kiểm tra khi chưa tạo bảng v2 thì API trả ra thông báo lỗi kèm câu lệnh SQL khởi tạo")
    void recalculateWac_returnsError_whenTableNotFound() {
        RequestContext context = RequestContext.of(10L, "test-user");
        MigrateRequest.RecalculateWacRequest request = MigrateRequest.RecalculateWacRequest.builder()
                .key("vip.hieuboy")
                .check(false)
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("LIMIT 1")), anyMap()))
                .thenThrow(new RuntimeException("Relation scm_inv_service.item_site_v2 does not exist"));

        Map<String, Object> result = wacMigrationService.recalculateWac(context, request);

        assertThat(result.get("status")).isEqualTo("error");
        assertThat(result.get("errorCode")).isEqualTo("TABLE_NOT_FOUND");
        assertThat(result.get("sqlInstructions")).isNotNull();
    }

    @Test
    @DisplayName("Kiểm tra API calculateGrAvgCost tính đơn giá nhập GR")
    void calculateGrAvgCost_standalone() {
        RequestContext context = RequestContext.of(10L, "test-user");
        MigrateRequest.RecalculateWacRequest request = MigrateRequest.RecalculateWacRequest.builder()
                .key("vip.hieuboy")
                .check(true)
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("SUM(COALESCE(it.total_amount, 0)) AS total_amount")), anyMap()))
                .thenReturn(Collections.emptyList());

        Map<String, Object> result = wacMigrationService.calculateGrAvgCost(context, request);

        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("step")).isEqualTo("1_CALCULATE_GR_AVG_COST");
    }
}
