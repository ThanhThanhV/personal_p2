package com.xdp.inv.migrate.service.gr;

import com.xdp.inv.migrate.service.gr.GrMigrationService;
import com.xdp.inv.migrate.service.grpo.GrPoMigrationService;

import com.xdp.inv.migrate.dto.gr.GrAdjustRowRequest;
import com.xdp.inv.migrate.dto.gr.GrAdjustRequest;
import com.xdp.inv.migrate.dto.gr.GrRollbackRequest;
import com.xdp.inv.migrate.dto.gr.GrUsedLotScanRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoCheckRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoResyncRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoRollbackRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoSyncRequest;

import com.xdp.inv.service.PoReceivingBalanceService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GrMigrationServiceTest {

    private NamedParameterJdbcTemplate jdbcTemplate;
    private PoReceivingBalanceService poReceivingBalanceService;
    private GrMigrationService grMigrationService;
    private GrPoMigrationService grPoMigrationService;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
        poReceivingBalanceService = mock(PoReceivingBalanceService.class);
        grMigrationService = new GrMigrationService(jdbcTemplate, poReceivingBalanceService);
        grPoMigrationService = mock(GrPoMigrationService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<GrPoMigrationService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(grPoMigrationService);
        ReflectionTestUtils.setField(grMigrationService, "grPoMigrationServiceProvider", provider);
    }

    @Test
    void commonFacadeRoutesAllGrPoMigrationOperationsToPoAdapter() {
        RequestContext context = RequestContext.of(137L, "tester");
        GrPoCheckRequest check = GrPoCheckRequest.builder().build();
        GrPoSyncRequest sync = GrPoSyncRequest.builder().build();
        GrPoResyncRequest resync = GrPoResyncRequest.builder().build();
        GrAdjustRequest adjust = GrAdjustRequest.builder()
                .code("GR-PO-001").items(List.of()).build();
        GrPoRollbackRequest rollback = GrPoRollbackRequest.builder()
                .codes(List.of("GR-PO-001")).build();
        when(grPoMigrationService.check(context, check)).thenReturn(List.of());
        when(grPoMigrationService.sync(context, sync)).thenReturn(Map.of("operation", "sync"));
        when(grPoMigrationService.resync(context, resync)).thenReturn(Map.of("operation", "resync"));
        when(grPoMigrationService.adjust(context, adjust)).thenReturn(Map.of("operation", "adjust"));
        when(grPoMigrationService.rollback(context, rollback)).thenReturn(List.of());
        when(jdbcTemplate.queryForList(contains("SELECT code"), anyMap(), eq(String.class)))
                .thenReturn(List.of("GR-PO-001"));

        grMigrationService.check(context, check);
        assertThat(grMigrationService.sync(context, sync)).containsEntry("operation", "sync");
        assertThat(grMigrationService.resync(context, resync)).containsEntry("operation", "resync");
        assertThat(grMigrationService.adjust(context, adjust)).containsEntry("operation", "adjust");
        grMigrationService.rollback(context, rollback);

        verify(grPoMigrationService).check(context, check);
        verify(grPoMigrationService).sync(context, sync);
        verify(grPoMigrationService).resync(context, resync);
        verify(grPoMigrationService).adjust(context, adjust);
        verify(grPoMigrationService).rollback(context, rollback);
    }

    @Test
    @DisplayName("Điều chỉnh GR nội bộ chặn GR-PO trước mọi thao tác ghi")
    void adjustInternalGr_failsClosedForGrPo_beforeAnyWrite() {
        RequestContext context = RequestContext.of(137L, "tester");
        GrAdjustRequest request = GrAdjustRequest.builder()
                .code("GR-PO-001")
                .items(List.of(GrAdjustRowRequest.builder()
                        .transactionId(1001L)
                        .newQuantity(java.math.BigDecimal.valueOf(2))
                        .newUnitCost(java.math.BigDecimal.valueOf(50))
                        .build()))
                .build();
        Map<String, Object> header = new HashMap<>();
        header.put("id", 10L);
        header.put("code", "GR-PO-001");
        header.put("status", 1);
        header.put("application", "scm_po_service");
        header.put("transaction", "GR-PO");
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header ih"), anyMap()))
                .thenReturn(List.of(header));

        assertThatThrownBy(() -> grMigrationService.adjustInternalGr(context, request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("phải được điều chỉnh nguồn PO trước")
                .hasMessageContaining("không được điều chỉnh trực tiếp từ dữ liệu INV");

        verify(jdbcTemplate, never()).update(anyString(), anyMap());
        verify(jdbcTemplate, never()).batchUpdate(anyString(), any(SqlParameterSource[].class));
    }

    @Test
    void internalGrDownstreamBarrierAlsoBlocksIncreaseMovement() {
        Map<String, Object> movement = new HashMap<>();
        movement.put("source_transaction_id", 500L);
        movement.put("document_code", "TRANSFER-0002");
        movement.put("document_type", "TRANSFER");
        movement.put("movement_date", "2026-08-29");
        movement.put("command", "INCREASE");
        movement.put("quantity", new BigDecimal("4"));
        movement.put("item_id", 10L);
        movement.put("item_site_id", 20L);
        movement.put("warehouse_id", 30L);
        when(jdbcTemplate.queryForList(anyString(), anyMap())).thenReturn(List.of(movement));

        Map<Long, List<String>> errors = grMigrationService.findUnsafeDownstreamMovements(
                137L, Set.of(500L));

        assertThat(errors.get(500L).getFirst())
                .contains("TRANSFER-0002")
                .contains("biến động=INCREASE")
                .contains("số lượng=4");
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForList(sql.capture(), anyMap());
        assertThat(sql.getValue()).doesNotContain("UPPER(later_history.command) = 'DECREASE'");
    }

    @Test
    void scanUsedLotsIncludesTransferV2AndScopesEveryJoinByCompany() {
        when(jdbcTemplate.queryForList(anyString(), anyMap())).thenReturn(List.of());

        grMigrationService.scanUsedLots(RequestContext.of(10L, "test-user"),
                GrUsedLotScanRequest.builder().build());

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForList(sql.capture(), anyMap());
        assertThat(sql.getValue())
                .contains("'TRN', 'TRANSFER'")
                .contains("lt.company_id = ih.company_id")
                .contains("lt.inv_header_id = ih.id")
                .contains("LEFT JOIN scm_inv_service.inv_transaction it")
                .contains("it.company_id = lt.company_id")
                .contains("lm.company_id = lt.company_id")
                .contains("it.id IS NULL OR it.status <> 0")
                .contains("lt.status <> 0");
    }

    @Test
    @DisplayName("Rollback GR với cờ check = true (Dry Run) sẽ trả về trạng thái hợp lệ khi lô chưa bị sử dụng")
    void rollbackInternalGr_dryRun_success() {
        RequestContext context = RequestContext.of(10L, "test-user");
        GrRollbackRequest request = GrRollbackRequest.builder()
                .codes(List.of("GR-2026-0001"))
                .key("vip.hieuboy")
                .check(true)
                .build();

        // Mock 1. Tìm header
        Map<String, Object> headerMap = new HashMap<>();
        headerMap.put("id", 100L);
        headerMap.put("code", "GR-2026-0001");
        headerMap.put("status", 1);
        headerMap.put("trans_date", new Date());
        headerMap.put("application", "scm_inv_service");
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header"), anyMap()))
                .thenReturn(List.of(headerMap));

        // Mock 2. Tìm transaction -> lot_id = 500
        Map<String, Object> txMap = new HashMap<>();
        txMap.put("id", 2000L);
        txMap.put("lot_id", 500L);
        txMap.put("ref_header_code", "GR-2026-0001");
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_transaction"), anyMap()))
                .thenReturn(List.of(txMap));

        // Mock 3. Lô chưa bị tiêu thụ bởi phiếu xuất nào khác
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.lot_transaction lt"), anyMap()))
                .thenReturn(Collections.emptyList());

        List<Map<String, Object>> result = grMigrationService.rollbackInternalGr(context, request);

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().get("code")).isEqualTo("GR-2026-0001");
        assertThat(result.getFirst().get("status")).isEqualTo("success");
        assertThat(result.getFirst().get("message")).isEqualTo("Hợp lệ để rollback");

        // Đảm bảo không gọi bất kỳ câu lệnh DELETE hay UPDATE nào
        verify(jdbcTemplate, never()).update(contains("DELETE FROM"), anyMap());
    }

    @Test
    @DisplayName("Rollback GR bị chặn và throw Exception khi lô hàng đã bị xuất kho ở phiếu GI/TRN")
    void rollbackInternalGr_lotUsed_throwsException() {
        RequestContext context = RequestContext.of(10L, "test-user");
        GrRollbackRequest request = GrRollbackRequest.builder()
                .codes(List.of("GR-2026-0001"))
                .key("vip.hieuboy")
                .check(false)
                .build();

        // Mock 1. Tìm header
        Map<String, Object> headerMap = Map.of("id", 100L, "code", "GR-2026-0001", "status", 1);
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header"), anyMap()))
                .thenReturn(List.of(headerMap));

        // Mock 2. Tìm transaction -> lot_id = 500
        Map<String, Object> txMap = Map.of("id", 2000L, "lot_id", 500L, "ref_header_code", "GR-2026-0001");
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_transaction"), anyMap()))
                .thenReturn(List.of(txMap));

        // Mock 3. Lô 500 đang bị tiêu thụ ở phiếu GI-2026-9999
        Map<String, Object> lotUsage = new HashMap<>();
        lotUsage.put("lot_id", 500L);
        lotUsage.put("lot_code", "LOT-001");
        lotUsage.put("doc_code", "GI-2026-9999");
        lotUsage.put("doc_type", "GI");
        lotUsage.put("item_id", 10L);
        lotUsage.put("site_id", 1L);
        lotUsage.put("warehouse_id", 2L);
        lotUsage.put("location_id", 3L);
        lotUsage.put("quantity", 50.0);
        lotUsage.put("unit", "PCS");

        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.lot_transaction lt"), anyMap()))
                .thenReturn(List.of(lotUsage));

        assertThatThrownBy(() -> grMigrationService.rollbackInternalGr(context, request))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Rollback failed due to validation errors")
                .hasMessageContaining("GI-2026-9999");

        verify(jdbcTemplate).queryForList(argThat(sql -> sql != null
                && sql.contains("ih.id = lt.inv_header_id")
                && sql.contains("LEFT JOIN scm_inv_service.inv_transaction it")
                && sql.contains("'TRN', 'TRANSFER'")), anyMap());
        verify(jdbcTemplate, never()).update(contains("DELETE FROM"), anyMap());
    }

    @Test
    @DisplayName("Rollback GR bị chặn khi application không thuộc kho nội tại")
    void rollbackInternalGr_fails_when_application_not_internal() {
        RequestContext context = RequestContext.of(10L, "test-user");
        GrRollbackRequest request = GrRollbackRequest.builder()
                .codes(List.of("GR-EXT"))
                .key("vip.hieuboy")
                .build();

        Map<String, Object> headerMap = Map.of("id", 100L, "code", "GR-EXT", "status", 1, "application", "scm-po-service");
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header WHERE company_id = :companyId AND code IN (:codes)"), anyMap()))
                .thenReturn(List.of(headerMap));

        assertThatThrownBy(() -> grMigrationService.rollbackInternalGr(context, request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("không thuộc quản lý nội tại của hệ thống kho");
    }

    @Test
    @DisplayName("Rollback GR bị chặn khi trans_type là GR-PO")
    void rollbackInternalGr_fails_when_transaction_is_gr_po() {
        RequestContext context = RequestContext.of(10L, "test-user");
        GrRollbackRequest request = GrRollbackRequest.builder()
                .codes(List.of("GR-PO-001"))
                .key("vip.hieuboy")
                .build();

        Map<String, Object> headerMap = Map.of("id", 101L, "code", "GR-PO-001", "status", 1, "transaction", "GR-PO");
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header WHERE company_id = :companyId AND code IN (:codes)"), anyMap()))
                .thenReturn(List.of(headerMap));

        assertThatThrownBy(() -> grMigrationService.rollbackInternalGr(context, request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("không được phép rollback qua API kho nội tại");
    }

    @Test
    @DisplayName("Rollback GR bị chặn khi phiếu đã ở trạng thái hủy (canceled = true)")
    void rollbackInternalGr_fails_when_header_is_canceled() {
        RequestContext context = RequestContext.of(10L, "test-user");
        GrRollbackRequest request = GrRollbackRequest.builder()
                .codes(List.of("GR-CANCEL"))
                .key("vip.hieuboy")
                .build();

        Map<String, Object> headerMap = Map.of("id", 102L, "code", "GR-CANCEL", "status", 4, "canceled", true);
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header WHERE company_id = :companyId AND code IN (:codes)"), anyMap()))
                .thenReturn(List.of(headerMap));

        assertThatThrownBy(() -> grMigrationService.rollbackInternalGr(context, request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("đã ở trạng thái hủy");
    }

    @Test
    @DisplayName("Rollback GR thành công ở giữa dòng thời gian với keepDocument = true: Chuyển trạng thái phiếu về 5 (Nháp) và Recalculate lại toàn bộ lịch sử iw, lot, site còn lại")
    void rollbackInternalGr_middleVoucher_keepDocument_recalculatesSequentialHistory() {
        RequestContext context = RequestContext.of(10L, "test-user");
        GrRollbackRequest request = GrRollbackRequest.builder()
                .codes(List.of("GR-MIDDLE"))
                .key("vip.hieuboy")
                .keepDocument(true)
                .check(false)
                .build();

        // 1. Mock header GR-MIDDLE
        Map<String, Object> headerMap = Map.of("id", 102L, "code", "GR-MIDDLE", "status", 1);
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header WHERE company_id = :companyId AND code IN (:codes)"), anyMap()))
                .thenReturn(List.of(headerMap));

        // 2. Mock inv_transaction
        Map<String, Object> txMap = Map.of("id", 2002L, "lot_id", 500L, "ref_header_code", "GR-MIDDLE");
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.inv_transaction")
                        && sql.contains("inv_header_id IN (:rollbackHeaderIds)")), anyMap()))
                .thenReturn(List.of(txMap));

        // 3. Mock lot check -> Không bị dùng ở phiếu khác
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.lot_transaction lt"), anyMap()))
                .thenReturn(Collections.emptyList());

        // 4. Mock affected IDs
        when(jdbcTemplate.queryForList(contains("item_warehouse_history"), anyMap(), eq(Long.class)))
                .thenReturn(List.of(10L));
        when(jdbcTemplate.queryForList(contains("item_site_history"), anyMap(), eq(Long.class)))
                .thenReturn(List.of(20L));
        when(jdbcTemplate.queryForList(contains("SELECT DISTINCT lot_id FROM scm_inv_service.lot_history"), anyMap(), eq(Long.class)))
                .thenReturn(List.of(500L));

        // 5. Mock remaining history rows for ItemWarehouse
        Map<String, Object> whHistAfter = Map.of("id", 801L, "item_warehouse_id", 10L, "quantity", new BigDecimal("50.0"), "command", "INCREASE");
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.item_warehouse_history WHERE item_warehouse_id IN"), anyMap()))
                .thenReturn(List.of(whHistAfter));

        // Mock remaining lot_master & lot_history
        when(jdbcTemplate.queryForList(contains("scm_inv_service.lot_master"), anyMap(), eq(Long.class)))
                .thenReturn(List.of(500L));
        Map<String, Object> lotHistAfter = Map.of("id", 901L, "lot_id", 500L, "quantity", new BigDecimal("50.0"), "command", "INCREASE");
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.lot_history WHERE lot_id IN"), anyMap()))
                .thenReturn(List.of(lotHistAfter));

        // Mock remaining ItemSite & WAC summary
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("total_amount")), anyMap()))
                .thenReturn(List.of(Map.of("inv_header_id", 103L, "item_site_id", 20L, "total_qty", new BigDecimal("50.0"), "total_amount", new BigDecimal("500000.0"))));
        Map<String, Object> siteHistAfter = Map.of("id", 1001L, "item_site_id", 20L, "inv_header_id", 103L, "quantity", new BigDecimal("50.0"), "command", "INCREASE");
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("item_site_history")
                && sql.contains("COALESCE(ih.trans_date,h.trans_date,h.create_date)")), anyMap()))
                .thenReturn(List.of(siteHistAfter));

        // Thực thi rollback
        List<Map<String, Object>> result = grMigrationService.rollbackInternalGr(context, request);

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().get("status")).isEqualTo("success");

        // Kiểm tra status của inv_header được cập nhật về 5 (Nháp) do keepDocument = true
        verify(jdbcTemplate, times(1)).update(contains("UPDATE scm_inv_service.inv_header SET status = 5"), anyMap());

        // Kiểm tra lịch sử của phiếu bị xóa
        verify(jdbcTemplate, times(1)).update(contains("DELETE FROM scm_inv_service.item_warehouse_history"), anyMap());
        verify(jdbcTemplate, times(1)).update(contains("DELETE FROM scm_inv_service.item_site_history"), anyMap());
        verify(jdbcTemplate, times(1)).update(contains("DELETE FROM scm_inv_service.lot_history"), anyMap());

        // Kiểm tra batch update recalculate lại lịch sử tuần tự phía sau
        verify(jdbcTemplate, atLeastOnce()).batchUpdate(contains("UPDATE scm_inv_service.item_warehouse_history"), any(SqlParameterSource[].class));
        verify(jdbcTemplate, atLeastOnce()).batchUpdate(contains("UPDATE scm_inv_service.item_site_history"), any(SqlParameterSource[].class));
        verify(jdbcTemplate, atLeastOnce()).batchUpdate(contains("UPDATE scm_inv_service.lot_history"), any(SqlParameterSource[].class));
    }

    @Test
    @DisplayName("Rollback GR khi keepDocument = false: Xóa sạch bộ ba chứng từ (header, transaction, accounting) và cập nhật lại master (iw, lot, site)")
    void rollbackInternalGr_keepDocumentFalse_deletesHeadersAndUpdatesMasters() {
        RequestContext context = RequestContext.of(10L, "test-user");
        GrRollbackRequest request = GrRollbackRequest.builder()
                .codes(List.of("GR-DELETE"))
                .key("vip.hieuboy")
                .keepDocument(false)
                .check(false)
                .build();

        // 1. Mock header GR-DELETE
        Map<String, Object> headerMap = Map.of("id", 105L, "code", "GR-DELETE", "status", 1);
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header WHERE company_id = :companyId AND code IN (:codes)"), anyMap()))
                .thenReturn(List.of(headerMap));

        // 2. Mock inv_transaction
        Map<String, Object> txMap = Map.of("id", 2005L, "lot_id", 505L, "ref_header_code", "GR-DELETE");
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.inv_transaction")
                        && sql.contains("inv_header_id IN (:rollbackHeaderIds)")), anyMap()))
                .thenReturn(List.of(txMap));

        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.lot_transaction lt"), anyMap()))
                .thenReturn(Collections.emptyList());

        // 3. Mock affected IDs
        when(jdbcTemplate.queryForList(contains("item_warehouse_history"), anyMap(), eq(Long.class)))
                .thenReturn(List.of(10L));
        when(jdbcTemplate.queryForList(contains("item_site_history"), anyMap(), eq(Long.class)))
                .thenReturn(List.of(20L));
        when(jdbcTemplate.queryForList(contains("SELECT DISTINCT lot_id FROM scm_inv_service.lot_history"), anyMap(), eq(Long.class)))
                .thenReturn(List.of(505L));

        when(jdbcTemplate.queryForList(contains("scm_inv_service.lot_master"), anyMap(), eq(Long.class)))
                .thenReturn(List.of(505L));

        List<Map<String, Object>> result = grMigrationService.rollbackInternalGr(context, request);

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().get("status")).isEqualTo("success");

        // Kiểm tra lệnh DELETE xóa sạch inv_header, inv_transaction, inv_accounting
        verify(jdbcTemplate, times(1)).update(contains("DELETE FROM scm_inv_service.inv_accounting"), anyMap());
        verify(jdbcTemplate, times(1)).update(contains("DELETE FROM scm_inv_service.inv_transaction"), anyMap());
        verify(jdbcTemplate, times(1)).update(contains("DELETE FROM scm_inv_service.inv_header"), anyMap());

        // Kiểm tra vẫn cập nhật chuẩn xác lại các bảng master item_warehouse, lot_master, item_site
        verify(jdbcTemplate, atLeastOnce()).batchUpdate(contains("UPDATE scm_inv_service.item_warehouse SET"), any(SqlParameterSource[].class));
        verify(jdbcTemplate, atLeastOnce()).batchUpdate(contains("UPDATE scm_inv_service.item_site\nSET"), any(SqlParameterSource[].class));
    }
}
