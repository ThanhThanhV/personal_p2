package com.xdp.inv.migrate;

import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TransferMigrationServiceTest {

    private NamedParameterJdbcTemplate jdbcTemplate;
    private RedisLockService redisLockService;
    private IntegrationService integrationService;
    private TransferMigrationService service;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
        redisLockService = mock(RedisLockService.class);
        integrationService = mock(IntegrationService.class);
        service = new TransferMigrationService(
                jdbcTemplate, redisLockService, integrationService);
    }

    @Test
    @DisplayName("Dry-run xác nhận đủ phạm vi nhưng tuyệt đối không ghi dữ liệu")
    void dryRunDoesNotWrite() {
        stubValidTransfer();

        Map<String, Object> result = service.rollbackTransfer(
                RequestContext.of(137L, "tester"), request(true, true));

        assertThat(result).containsEntry("checkOnly", true)
                .containsEntry("mode", "KEEP_FOR_REAPPROVAL")
                .containsEntry("glCancellationRequired", true);
        assertThat(new HashSet<>((Collection<?>) result.get("affectedLotIds")))
                .isEqualTo(Set.of(31L, 32L, 33L));
        assertThat(new ArrayList<>((Collection<?>) result.get("createdLotIdsToDelete")))
                .isEqualTo(List.of(33L));
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
        verify(jdbcTemplate, never()).batchUpdate(anyString(), any(SqlParameterSource[].class));
        verify(redisLockService, times(2))
                .acquireItemLocksUntilTransactionCompletion(anyList());
    }

    @Test
    @DisplayName("Giữ chứng từ: hoàn nguồn status=0, hoàn WAC đích, xóa master đích mới và reset lot TARGET")
    void keepDocumentRestoresExactSnapshots() {
        stubValidTransfer();

        Map<String, Object> result = service.rollbackTransfer(
                RequestContext.of(137L, "tester"), request(true, false));

        assertThat(result).containsEntry("checkOnly", false)
                .containsEntry("status", "success");
        verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.lot_master"),
                argThat((Map<String, ?> params) -> Objects.equals(params.get("companyId"), 137L)
                        && ((Collection<?>) params.get("ids")).contains(33L)));
        verify(jdbcTemplate).update(argThat(sql -> sql.contains("UPDATE scm_inv_service.lot_transaction")
                        && sql.contains("THEN 0 ELSE lot_id")), anyMap());
        verify(jdbcTemplate).update(argThat(sql -> sql.contains("UPDATE scm_inv_service.inv_header")
                        && sql.contains("status=5") && !sql.contains("data=")), anyMap());
        verify(jdbcTemplate).batchUpdate(contains("UPDATE scm_inv_service.lot_master"),
                argThat((SqlParameterSource[] rows) -> {
                    Map<Long, SqlParameterSource> byId = byId(rows);
                    SqlParameterSource source = byId.get(31L);
                    SqlParameterSource target = byId.get(32L);
                    return rows.length == 2
                            && new BigDecimal("10").compareTo(
                                    (BigDecimal) source.getValue("available")) == 0
                            && new BigDecimal("10").compareTo(
                                    (BigDecimal) source.getValue("reverseQuantity")) == 0
                            && Objects.equals(source.getValue("status"), 1)
                            && new BigDecimal("20").compareTo(
                                    (BigDecimal) target.getValue("available")) == 0
                            && new BigDecimal("-10").compareTo(
                                    (BigDecimal) target.getValue("reverseQuantity")) == 0
                            && new BigDecimal("400").compareTo(
                                    (BigDecimal) target.getValue("totalAmount")) == 0;
                }));
    }

    @Test
    @DisplayName("Chế độ xóa xóa chứng từ theo thứ tự FK sau khi đã xóa history")
    void deleteModeDeletesDocumentInSafeOrder() {
        stubValidTransfer();

        service.rollbackTransfer(RequestContext.of(137L, "tester"), request(false, false));

        InOrder order = inOrder(jdbcTemplate);
        order.verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.item_site_history"), anyMap());
        order.verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.item_warehouse_history"), anyMap());
        order.verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.lot_history"), anyMap());
        order.verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.inv_accounting"), anyMap());
        order.verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.lot_transaction"), anyMap());
        order.verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.inv_transaction"), anyMap());
        order.verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.inv_header"), anyMap());
    }

    @Test
    @DisplayName("Phiếu đã đẩy GL phát sự kiện hủy bằng đúng reference sau khi hoàn tồn")
    void postedGlIsCancelled() {
        stubValidTransfer();
        RequestContext context = RequestContext.of(137L, "tester");

        service.rollbackTransfer(context, request(true, false));

        verify(integrationService).syncCancelErpGL(eq(context), argThat(header ->
                Objects.equals(header.getId(), 100L)
                        && Objects.equals(header.getData().get("erpGLId"), 987)
                        && Objects.equals(header.getData().get("erpGLCode"), "GL-001")));
    }

    @Test
    @DisplayName("Cặp SOURCE/TARGET lệch bị chặn trước khi đọc hoặc cập nhật tồn")
    void unbalancedLotPairIsRejected() {
        stubValidTransfer();
        when(jdbcTemplate.queryForList(
                contains("GROUP BY inv_header_id, inv_transaction_id, ref_code"), anyMap()))
                .thenReturn(List.of(Map.of(
                        "inv_header_id", 100L,
                        "inv_transaction_id", 101L,
                        "ref_code", "PAIR-1",
                        "source_rows", 1,
                        "target_rows", 1,
                        "source_quantity", new BigDecimal("10"),
                        "target_quantity", new BigDecimal("9"))));

        assertThatThrownBy(() -> service.rollbackTransfer(
                RequestContext.of(137L, "tester"), request(true, false)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SOURCE/TARGET không hợp lệ");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    @DisplayName("TH2: đích đã xuất GI thì chặn rollback và trả đầy đủ phiếu, kho, vị trí, lô")
    void targetIssuedByGiIsRejectedWithDetails() {
        stubValidTransfer();
        stubDownstream("lot_history", downstreamMovement(
                "GI-001", "GI", "DECREASE", "8", "2"));

        assertThatThrownBy(() -> service.rollbackTransfer(
                RequestContext.of(137L, "tester"), request(true, false)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("dữ liệu nguồn/đích đã được giao dịch phía sau sử dụng")
                .hasMessageContaining("phiếu=GI-001")
                .hasMessageContaining("loại=GI")
                .hasMessageContaining("command=DECREASE")
                .hasMessageContaining("kho=WH-C/Kho C")
                .hasMessageContaining("vị trí=LOC-Y/Vị trí Y")
                .hasMessageContaining("lô=LOT-TARGET");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    @DisplayName("TH1: nguồn được nhập hoặc điều chỉnh tăng sau điều chuyển thì chặn rollback")
    void sourceReceivedOrAdjustedAfterTransferIsRejected() {
        stubValidTransfer();
        stubDownstream("item_warehouse_history", downstreamMovement(
                "GR-002", "GR", "INCREASE", "30", "30"));

        assertThatThrownBy(() -> service.rollbackTransfer(
                RequestContext.of(137L, "tester"), request(true, false)))
                .hasMessageContaining("Bảng=item_warehouse_history")
                .hasMessageContaining("phiếu=GR-002")
                .hasMessageContaining("command=INCREASE")
                .hasMessageContaining("item=ITEM-1/Hàng hóa 1");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    @DisplayName("TH3: đích có điều chỉnh tăng hoặc giảm sau điều chuyển thì chặn rollback")
    void targetAdjustedAfterTransferIsRejected() {
        stubValidTransfer();
        stubDownstream("item_site_history", downstreamMovement(
                "ADJ-003", "ADJ-OUT", "DECREASE", "5", "95"));

        assertThatThrownBy(() -> service.rollbackTransfer(
                RequestContext.of(137L, "tester"), request(true, false)))
                .hasMessageContaining("Bảng=item_site_history")
                .hasMessageContaining("phiếu=ADJ-003")
                .hasMessageContaining("loại=ADJ-OUT")
                .hasMessageContaining("số lượng=5")
                .hasMessageContaining("tồn sau movement=95");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    @DisplayName("GI/SO đang HOLD kho đích dù chưa xuất vẫn chặn rollback")
    void pendingAllocationOnTargetIsRejected() {
        stubValidTransfer();
        Map<String, Object> allocation = new HashMap<>();
        allocation.put("allocation_id", 7001L);
        allocation.put("type", "GI");
        allocation.put("header_id", 7002L);
        allocation.put("transaction_id", 7003L);
        allocation.put("state", "HOLD");
        allocation.put("reserved_quantity", new BigDecimal("20"));
        allocation.put("executed_quantity", BigDecimal.ZERO);
        allocation.put("remaining_quantity", new BigDecimal("20"));
        allocation.put("item_id", 1L);
        allocation.put("item_code", "ITEM-1");
        allocation.put("item_name", "Hàng hóa 1");
        allocation.put("site_id", 2L);
        allocation.put("site_code", "SITE-B");
        allocation.put("site_name", "Nhà máy B");
        allocation.put("warehouse_id", 3L);
        allocation.put("warehouse_code", "WH-C");
        allocation.put("warehouse_name", "Kho C");
        allocation.put("inv_header_code", "GI-PENDING-01");
        allocation.put("total_allocations", 1L);
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.item_warehouse_allocation allocation")),
                anyMap())).thenReturn(List.of(allocation));

        assertThatThrownBy(() -> service.rollbackTransfer(
                RequestContext.of(137L, "tester"), request(true, false)))
                .hasMessageContaining("đang được phiếu phía sau giữ chỗ")
                .hasMessageContaining("allocationId=7001")
                .hasMessageContaining("phiếu=GI-PENDING-01")
                .hasMessageContaining("state=HOLD")
                .hasMessageContaining("còn giữ=20");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    @DisplayName("Phiếu nháp/chờ đã chọn lô đích nhưng chưa xuất vẫn chặn rollback")
    void pendingDocumentReferencingTransferredLotIsRejected() {
        stubValidTransfer();
        Map<String, Object> reference = new HashMap<>();
        reference.put("lot_transaction_id", 8101L);
        reference.put("lot_id", 33L);
        reference.put("lot_code", "LOT-TARGET");
        reference.put("ref_type", "source");
        reference.put("ref_code", "PAIR-PENDING");
        reference.put("quantity", new BigDecimal("15"));
        reference.put("unit", "EA");
        reference.put("inv_header_id", 8102L);
        reference.put("inv_transaction_id", 8103L);
        reference.put("header_code", "GI-DRAFT-01");
        reference.put("header_transaction", "GI");
        reference.put("header_status", 5);
        reference.put("item_code", "ITEM-1");
        reference.put("item_name", "Hàng hóa 1");
        reference.put("site_code", "SITE-B");
        reference.put("site_name", "Nhà máy B");
        reference.put("warehouse_code", "WH-C");
        reference.put("warehouse_name", "Kho C");
        reference.put("total_references", 1L);
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.lot_transaction tx")
                        && sql.contains("JOIN rollback_boundary")), anyMap()))
                .thenReturn(List.of(reference));

        assertThatThrownBy(() -> service.rollbackTransfer(
                RequestContext.of(137L, "tester"), request(true, false)))
                .hasMessageContaining("lô nguồn/đích đã được phiếu phía sau chọn hoặc sử dụng")
                .hasMessageContaining("phiếu=GI-DRAFT-01")
                .hasMessageContaining("status=5")
                .hasMessageContaining("lotTransactionId=8101")
                .hasMessageContaining("lô=LOT-TARGET (id=33)");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    @DisplayName("Writer legacy sửa master nhưng không sinh history vẫn bị phát hiện và chặn")
    void directMasterDriftIsRejected() {
        stubValidTransfer();
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("WITH latest_transfer")
                        && sql.contains("FROM scm_inv_service.item_warehouse master")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "parent_id", 22L,
                        "current_available", new BigDecimal("80"),
                        "expected_available", new BigDecimal("100"),
                        "current_allocated", new BigDecimal("20"),
                        "expected_allocated", BigDecimal.ZERO)));

        assertThatThrownBy(() -> service.rollbackTransfer(
                RequestContext.of(137L, "tester"), request(true, false)))
                .hasMessageContaining("item_warehouse đã lệch history cuối")
                .hasMessageContaining("không ghi history")
                .hasMessageContaining("parent_id=22");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    @DisplayName("TRN legacy và phiếu chưa duyệt không được đi vào rollback TRANSFER V2")
    void wrongHeaderTypeOrStatusIsRejected() {
        when(jdbcTemplate.queryForList(contains("WHERE company_id=:companyId AND code IN"), anyMap()))
                .thenReturn(List.of(header("TRN", 1)));
        assertThatThrownBy(() -> service.rollbackTransfer(
                RequestContext.of(137L, "tester"), request(true, true)))
                .hasMessageContaining("Chỉ hỗ trợ rollback TRANSFER V2");

        reset(jdbcTemplate);
        service = new TransferMigrationService(
                jdbcTemplate, redisLockService, integrationService);
        when(jdbcTemplate.queryForList(contains("WHERE company_id=:companyId AND code IN"), anyMap()))
                .thenReturn(List.of(header("TRANSFER", 5)));
        assertThatThrownBy(() -> service.rollbackTransfer(
                RequestContext.of(137L, "tester"), request(true, true)))
                .hasMessageContaining("phải ở trạng thái đã duyệt");
    }

    @Test
    @DisplayName("Restore plan cộng lại nguồn, trừ khỏi đích và không suy đoán master cũ thiếu old_data")
    void restorePlanUsesHistoryDirectionAndFailsOnMissingSnapshot() {
        List<Map<String, Object>> histories = List.of(
                history(31L, "DECREASE", "4", oldLot("10", "100", "1000")),
                history(31L, "DECREASE", "6", oldLot("6", "100", "600")));
        TransferMigrationService.RestoreSnapshot plan = service
                .buildRestorePlans(histories, Set.of()).get(31L);
        assertThat(plan.reverseQuantity()).isEqualByComparingTo("10");
        assertThat(plan.oldData().get("available").toString()).isEqualTo("10");

        assertThatThrownBy(() -> service.buildRestorePlans(
                List.of(history(99L, "INCREASE", "1", Map.of())), Set.of(99L)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("thiếu old_data");
    }

    private void stubValidTransfer() {
        List<Map<String, Object>> headers = List.of(header("TRANSFER", 1));
        when(jdbcTemplate.queryForList(contains("WHERE company_id=:companyId AND code IN"), anyMap()))
                .thenReturn(headers);
        when(jdbcTemplate.queryForList(contains("WHERE company_id=:companyId AND id IN (:headerIds)"), anyMap()))
                .thenReturn(headers);
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_transaction"),
                anyMap(), eq(Long.class))).thenReturn(List.of(101L));
        when(jdbcTemplate.queryForList(contains("GROUP BY inv_header_id, inv_transaction_id, ref_code"), anyMap()))
                .thenReturn(List.of());
        when(jdbcTemplate.queryForObject(contains("lot_transaction\n                WHERE"),
                anyMap(), eq(Integer.class))).thenReturn(0);
        when(jdbcTemplate.queryForList(contains("UNION"), anyMap(), eq(String.class)))
                .thenReturn(List.of());
        when(jdbcTemplate.queryForList(contains("SELECT item.code AS item_code"), anyMap()))
                .thenReturn(List.of(Map.of(
                        "item_code", "ITEM-1",
                        "site_code", "SITE-1",
                        "warehouse_code", "WH-1",
                        "lot_code", "LOT-1")));

        when(jdbcTemplate.queryForList(argThat(sql -> historyLoad(sql, "item_site_history")), anyMap()))
                .thenReturn(List.of(
                        history(11L, "DECREASE", "10", oldSite("30", "100")),
                        history(12L, "INCREASE", "10", oldSite("20", "200"))));
        when(jdbcTemplate.queryForList(argThat(sql -> historyLoad(sql, "item_warehouse_history")), anyMap()))
                .thenReturn(List.of(
                        history(21L, "DECREASE", "10", oldWarehouse("30")),
                        history(22L, "INCREASE", "10", oldWarehouse("20"))));
        when(jdbcTemplate.queryForList(argThat(sql -> historyLoad(sql, "lot_history")), anyMap()))
                .thenReturn(List.of(
                        history(31L, "DECREASE", "10", oldLot("10", "100", "1000")),
                        history(32L, "INCREASE", "10", oldLot("20", "20", "400")),
                        history(33L, "INCREASE", "10", Map.of())));

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT DISTINCT")
                        && sql.contains("inv_header_id NOT IN")), anyMap(), eq(Long.class)))
                .thenReturn(List.of());
        when(jdbcTemplate.queryForList(argThat(sql -> masterLookup(sql, "item_site")),
                anyMap(), eq(Long.class))).thenReturn(List.of(11L, 12L));
        when(jdbcTemplate.queryForList(argThat(sql -> masterLookup(sql, "item_warehouse")),
                anyMap(), eq(Long.class))).thenReturn(List.of(21L, 22L));
        when(jdbcTemplate.queryForList(argThat(sql -> masterLookup(sql, "lot_master")),
                anyMap(), eq(Long.class))).thenReturn(List.of(31L, 32L, 33L));
    }

    private void stubDownstream(String table, Map<String, Object> movement) {
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("WITH rollback_boundary")
                        && sql.contains("FROM scm_inv_service." + table + " h")), anyMap()))
                .thenReturn(List.of(movement));
    }

    private Map<String, Object> downstreamMovement(
            String code, String transaction, String command,
            String quantity, String available
    ) {
        Map<String, Object> row = new HashMap<>();
        row.put("history_id", 9001L);
        row.put("inv_header_id", 8001L);
        row.put("header_code", code);
        row.put("header_transaction", transaction);
        row.put("header_status", 1);
        row.put("command", command);
        row.put("quantity", new BigDecimal(quantity));
        row.put("available", new BigDecimal(available));
        row.put("item_id", 1L);
        row.put("item_code", "ITEM-1");
        row.put("item_name", "Hàng hóa 1");
        row.put("site_id", 2L);
        row.put("site_code", "SITE-B");
        row.put("site_name", "Nhà máy B");
        row.put("warehouse_id", 3L);
        row.put("warehouse_code", "WH-C");
        row.put("warehouse_name", "Kho C");
        row.put("location_id", 4L);
        row.put("location_code", "LOC-Y");
        row.put("location_name", "Vị trí Y");
        row.put("lot_id", 5L);
        row.put("lot_code", "LOT-TARGET");
        row.put("total_later_movements", 1L);
        return row;
    }

    private MigrateRequest.RollbackTransferRequest request(boolean keep, boolean check) {
        return MigrateRequest.RollbackTransferRequest.builder()
                .codes(List.of("TRF-001"))
                .key("vip.hieuboy")
                .keepDocument(keep)
                .check(check)
                .build();
    }

    private Map<String, Object> header(String transaction, int status) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", 100L);
        row.put("code", "TRF-001");
        row.put("transaction", transaction);
        row.put("status", status);
        row.put("canceled", false);
        row.put("data_json", "{\"erpGLId\":987,\"erpGLCode\":\"GL-001\"}");
        return row;
    }

    private static Map<String, Object> history(
            long parentId, String command, String quantity, Map<String, Object> oldData
    ) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", parentId * 10);
        row.put("parent_id", parentId);
        row.put("quantity", new BigDecimal(quantity));
        row.put("command", command);
        row.put("old_data", oldData);
        row.put("create_date", Date.from(Instant.parse("2026-08-27T00:00:00Z")));
        return row;
    }

    private static Map<String, Object> oldSite(String available, String averageCost) {
        return Map.of("available", new BigDecimal(available),
                "lastCost", new BigDecimal(averageCost),
                "averageCost", new BigDecimal(averageCost),
                "standardCost", new BigDecimal(averageCost));
    }

    private static Map<String, Object> oldWarehouse(String available) {
        BigDecimal value = new BigDecimal(available);
        return Map.of("available", value, "onHand", value,
                "allocated", BigDecimal.ZERO, "allocatedSo", BigDecimal.ZERO,
                "allocatedGi", BigDecimal.ZERO);
    }

    private static Map<String, Object> oldLot(
            String available, String unitCost, String totalAmount
    ) {
        Map<String, Object> old = new HashMap<>();
        old.put("available", new BigDecimal(available));
        old.put("unitCost", new BigDecimal(unitCost));
        old.put("totalAmount", new BigDecimal(totalAmount));
        old.put("invHeaderId", 1L);
        old.put("invTransactionId", 2L);
        return old;
    }

    private static boolean historyLoad(String sql, String table) {
        return sql != null && sql.contains("FROM scm_inv_service." + table)
                && sql.contains("old_data") && !sql.contains("JOIN (");
    }

    private static boolean masterLookup(String sql, String table) {
        return sql != null && sql.startsWith("SELECT id FROM scm_inv_service." + table)
                && sql.contains("company_id=:companyId");
    }

    private static Map<Long, SqlParameterSource> byId(SqlParameterSource[] rows) {
        Map<Long, SqlParameterSource> result = new HashMap<>();
        for (SqlParameterSource row : rows) {
            result.put((Long) row.getValue("id"), row);
        }
        return result;
    }
}
