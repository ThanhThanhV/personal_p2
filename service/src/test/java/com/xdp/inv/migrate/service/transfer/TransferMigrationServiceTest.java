package com.xdp.inv.migrate.service.transfer;

import com.xdp.inv.migrate.service.transfer.TransferMigrationService;

import com.xdp.inv.migrate.dto.transfer.TransferRollbackRequest;
import com.xdp.inv.migrate.dto.transfer.TransferSyncRequest;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;

import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.inv.migrate.service.inventory.InventoryRollbackTrialService;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Savepoint;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;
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

    @Test
    void stockLocksResolveMdCodesInBatchesFromRawInventoryIdsAndFailClosedOnMissingMaster() throws Exception {
        RequestContext context = RequestContext.of(137L, "tester");
        ItemSharedService items = mock(ItemSharedService.class);
        SiteSharedService sites = mock(SiteSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), items, sites,
                warehouses, mock(WarehouseLocationSharedService.class));
        service = new TransferMigrationService(jdbcTemplate, redisLockService, accountUsageValidator,
                rollbackTrial(), catalog);
        when(jdbcTemplate.queryForList(anyString(), anyMap())).thenReturn(List.of(
                Map.of("item_id", 10L, "site_id", 20L, "warehouse_id", 30L, "lot_code", "LOT-1"),
                Map.of("item_id", 10L, "site_id", 20L, "warehouse_id", 30L, "lot_code", "LOT-2")));
        when(items.findMapByIds(137L, "tester", Set.of(10L))).thenReturn(Map.of(10L,
                ItemDTO.builder().id(10L).code("MD-ITEM").build()));
        when(sites.findMapByIds(137L, "tester", Set.of(20L))).thenReturn(Map.of(20L,
                SiteDTO.builder().id(20L).code("MD-SITE").build()));
        when(warehouses.findMapByIds(137L, "tester", Set.of(30L))).thenReturn(Map.of(30L,
                WarehouseDTO.builder().id(30L).code("MD-WH").build()));

        ReflectionTestUtils.invokeMethod(service, "acquireSharedStockLocks", context,
                Map.of("companyId", 137L, "headerIds", List.of(1L)));

        List<String> expected = new ArrayList<>(List.of(
                RedisLockService.LockKeyBuilder.itemSite(137L, "MD-ITEM", "MD-SITE"),
                RedisLockService.LockKeyBuilder.itemWarehouse(137L, "MD-ITEM", "MD-SITE", "MD-WH"),
                RedisLockService.LockKeyBuilder.lot(137L, "LOT-1"),
                RedisLockService.LockKeyBuilder.lot(137L, "LOT-2")));
        Collections.sort(expected);
        verify(redisLockService).acquireItemLocksUntilTransactionCompletion(expected);
        verify(items).findMapByIds(137L, "tester", Set.of(10L));
        verify(sites).findMapByIds(137L, "tester", Set.of(20L));
        verify(warehouses).findMapByIds(137L, "tester", Set.of(30L));
        verify(jdbcTemplate).queryForList(argThat(sql -> !sql.contains("scm_inv_service.item ")
                && !sql.contains("scm_inv_service.site ") && !sql.contains("scm_inv_service.warehouse ")), anyMap());

        clearInvocations(redisLockService);
        when(warehouses.findMapByIds(137L, "tester", Set.of(30L))).thenReturn(Map.of());
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(service, "acquireSharedStockLocks", context,
                Map.of("companyId", 137L, "headerIds", List.of(1L))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Thiếu danh mục MD");
        verifyNoInteractions(redisLockService);
    }

    private NamedParameterJdbcTemplate jdbcTemplate;
    private Connection rollbackConnection;
    private RedisLockService redisLockService;
    private AccountUsageValidator accountUsageValidator;
    private TransferMigrationService service;
    private MdInventoryCatalog mdCatalog;

    @BeforeEach
    void setUp() throws Exception {
        jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
        redisLockService = mock(RedisLockService.class);
        accountUsageValidator = mock(AccountUsageValidator.class);
        mdCatalog = mock(MdInventoryCatalog.class);
        when(mdCatalog.enrichCatalogMaps(any(), anyList())).thenAnswer(call -> call.getArgument(1));
        service = new TransferMigrationService(
                jdbcTemplate, redisLockService, accountUsageValidator, rollbackTrial(), mdCatalog);
    }

    @Test
    @DisplayName("Sync TRANSFER chỉ nhận trạng thái nháp 5 hoặc chờ duyệt 2")
    void syncOnlyAcceptsDraftOrPending() {
        service.validateSyncHeaders(List.of("TRF-001"), List.of(syncHeader(5)));
        service.validateSyncHeaders(List.of("TRF-001"), List.of(syncHeader(2)));

        assertThatThrownBy(() -> service.validateSyncHeaders(
                List.of("TRF-001"), List.of(syncHeader(1))))
                .hasMessageContaining("status=5 hoặc status=2");
    }

    @Test
    @DisplayName("Preflight sync bắt buộc tổng cặp lot bằng đúng lượng giao dịch")
    void syncPairQuantityMustMatchTransaction() {
        Map<String, Object> pair = validSyncPair();
        service.validateSyncPairs(List.of(syncHeader(5)), List.of(pair));

        pair.put("transaction_quantity", new BigDecimal("11"));
        assertThatThrownBy(() -> service.validateSyncPairs(
                List.of(syncHeader(5)), List.of(pair)))
                .hasMessageContaining("không bằng inv_transaction.quantity");
    }

    @Test
    @DisplayName("WAC đích dùng đúng giá trị các lớp lot và không làm tròn thủ công")
    void targetWacUsesExactIncomingLotAmount() {
        BigDecimal result = service.calculateIncomingAverageCost(
                new BigDecimal("3"), new BigDecimal("10"),
                new BigDecimal("2"), new BigDecimal("37"));

        assertThat(result).isEqualByComparingTo("13.4");
    }

    @Test
    @DisplayName("Dry-run sync độc lập dựng đủ hai vế lot/kho/site mà không ghi DB")
    void syncDryRunBuildsCompleteIndependentPlan() {
        stubValidSyncDryRun();
        TransferSyncRequest request = TransferSyncRequest.builder()
                .codes(List.of("TRF-001")).key("vip.hieuboy").check(true).build();

        Map<String, Object> result = service.sync(
                RequestContext.of(137L, "tester"), request);

        assertThat(result).containsEntry("checkOnly", true)
                .containsEntry("operation", "SYNC")
                .containsEntry("pairCount", 1)
                .containsEntry("lotHistoryRows", 2)
                .containsEntry("itemWarehouseHistoryRows", 2)
                .containsEntry("itemSiteHistoryRows", 2);
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
        verify(jdbcTemplate, never()).batchUpdate(anyString(), any(SqlParameterSource[].class));
        verify(redisLockService, times(2)).acquireItemLocksUntilTransactionCompletion(anyList());
    }

    @Test
    @DisplayName("Sync ghi đủ master/history, cập nhật cặp lot và đưa header về đã duyệt")
    void syncExecutesCompletePlanAndPostValidation() {
        stubValidSyncDryRun();
        when(jdbcTemplate.queryForMap(argThat(sql -> sql != null
                        && sql.contains("approved_headers")), anyMap()))
                .thenReturn(Map.of(
                        "approved_headers", 1L,
                        "active_transactions", 1L,
                        "posted_lot_rows", 2L,
                        "lot_history_count", 2L,
                        "warehouse_history_count", 2L,
                        "site_history_count", 2L,
                        "invalid_lot_rows", 0L));
        when(jdbcTemplate.queryForObject(argThat(sql -> sql != null
                        && sql.contains("id IN (:itemSiteIds)")), anyMap(), eq(Integer.class)))
                .thenReturn(0);
        when(jdbcTemplate.queryForObject(argThat(sql -> sql != null
                        && sql.contains("invalid_accounting")), anyMap(), eq(Integer.class)))
                .thenReturn(0);

        Map<String, Object> result = service.sync(
                RequestContext.of(137L, "tester"), TransferSyncRequest.builder()
                        .codes(List.of("TRF-001")).key("vip.hieuboy").check(false).build());

        assertThat(result).containsEntry("checkOnly", false)
                .containsEntry("status", "SUCCESS");
        verify(jdbcTemplate).batchUpdate(contains("INSERT INTO scm_inv_service.lot_history"),
                argThat((SqlParameterSource[] rows) -> rows.length == 2));
        verify(jdbcTemplate).batchUpdate(contains("INSERT INTO scm_inv_service.item_warehouse_history"),
                argThat((SqlParameterSource[] rows) -> rows.length == 2));
        verify(jdbcTemplate).batchUpdate(contains("INSERT INTO scm_inv_service.item_site_history"),
                argThat((SqlParameterSource[] rows) -> rows.length == 2));
        verify(jdbcTemplate).batchUpdate(argThat(sql -> sql != null
                        && sql.contains("UPDATE scm_inv_service.inv_header")
                        && sql.contains("status=1")), any(SqlParameterSource[].class));
    }

    @Test
    @DisplayName("Sync chặn lot đã bị các phiếu draft/pending khác giữ vượt tồn")
    void syncRejectsQuantityReservedByOtherDocuments() {
        stubValidSyncDryRun();
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("AS pending_quantity")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "lot_id", 301L,
                        "pending_quantity", new BigDecimal("95"))));

        assertThatThrownBy(() -> service.sync(
                RequestContext.of(137L, "tester"), TransferSyncRequest.builder()
                        .codes(List.of("TRF-001")).key("vip.hieuboy").check(true).build()))
                .hasMessageContaining("phiếu khác giữ")
                .hasMessageContaining("pending=95")
                .hasMessageContaining("requested=10");

        verify(jdbcTemplate, never()).update(anyString(), anyMap());
        verify(jdbcTemplate, never()).batchUpdate(anyString(), any(SqlParameterSource[].class));
    }

    @Test
    @DisplayName("Dry-run xác nhận đủ phạm vi nhưng tuyệt đối không ghi dữ liệu")
    void dryRunDoesNotWrite() throws Exception {
        stubValidTransfer();

        Map<String, Object> result = service.rollback(
                RequestContext.of(137L, "tester"), request(true, true));

        assertThat(result).containsEntry("checkOnly", true)
                .containsEntry("mode", "KEEP_FOR_REAPPROVAL");
        assertThat(new HashSet<>((Collection<?>) result.get("affectedLotIds")))
                .isEqualTo(Set.of(31L, 32L, 33L));
        assertThat(new ArrayList<>((Collection<?>) result.get("createdLotIdsToDelete")))
                .isEqualTo(List.of(33L));
        verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.lot_history"), anyMap());
        verify(rollbackConnection).rollback(any(Savepoint.class));
        verify(jdbcTemplate).batchUpdate(contains("UPDATE scm_inv_service.lot_master"), any(SqlParameterSource[].class));
        verify(redisLockService, times(2))
                .acquireItemLocksUntilTransactionCompletion(anyList());
    }

    @Test
    @DisplayName("Giữ chứng từ: hoàn nguồn status=0, hoàn WAC đích, xóa master đích mới và reset lot TARGET")
    void keepDocumentRestoresExactSnapshots() {
        stubValidTransfer();

        Map<String, Object> result = service.rollback(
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

        service.rollback(RequestContext.of(137L, "tester"), request(false, false));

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

        assertThatThrownBy(() -> service.rollback(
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

        assertThatThrownBy(() -> service.rollback(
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

        assertThatThrownBy(() -> service.rollback(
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

        assertThatThrownBy(() -> service.rollback(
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

        assertThatThrownBy(() -> service.rollback(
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

        assertThatThrownBy(() -> service.rollback(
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

        assertThatThrownBy(() -> service.rollback(
                RequestContext.of(137L, "tester"), request(true, false)))
                .hasMessageContaining("item_warehouse đã lệch history cuối")
                .hasMessageContaining("không ghi history")
                .hasMessageContaining("parent_id=22");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    @DisplayName("Lot drift so sánh giá trị tồn sau movement, không so với giá trị movement")
    void lotMasterSnapshotUsesAvailableValueInsteadOfMovementAmount() {
        stubValidTransfer();

        service.rollback(
                RequestContext.of(137L, "tester"), request(true, true));

        verify(jdbcTemplate).queryForList(argThat(sql -> sql != null
                && sql.contains("FROM scm_inv_service.lot_master master")
                && sql.contains("COALESCE(latest.available,0) * COALESCE(latest.unit_cost,0)")
                && !sql.contains("master.total_amount IS DISTINCT FROM latest.total_amount")), anyMap());
    }

    @Test
    @DisplayName("Loại giao dịch khác và phiếu chưa duyệt không được đi vào rollback TRANSFER")
    void wrongHeaderTypeOrStatusIsRejected() throws Exception {
        when(jdbcTemplate.queryForList(contains("WHERE company_id=:companyId AND code IN"), anyMap()))
                .thenReturn(List.of(header("GI", 1)));
        assertThatThrownBy(() -> service.rollback(
                RequestContext.of(137L, "tester"), request(true, true)))
                .hasMessageContaining("Chỉ hỗ trợ rollback TRANSFER V2");

        reset(jdbcTemplate);
        service = new TransferMigrationService(
                jdbcTemplate, redisLockService, accountUsageValidator, rollbackTrial(), mdCatalog);
        when(jdbcTemplate.queryForList(contains("WHERE company_id=:companyId AND code IN"), anyMap()))
                .thenReturn(List.of(header("TRANSFER", 5)));
        assertThatThrownBy(() -> service.rollback(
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

    private Map<String, Object> syncHeader(int status) {
        Map<String, Object> row = header("TRANSFER", status);
        row.put("trans_date", Date.from(Instant.parse("2026-08-29T00:00:00Z")));
        row.put("trans_code", "INV-21");
        return row;
    }

    private Map<String, Object> validSyncPair() {
        Map<String, Object> row = new HashMap<>();
        row.put("header_id", 100L);
        row.put("inv_transaction_id", 101L);
        row.put("item_id", 1L);
        row.put("ref_code", "PAIR-1");
        row.put("source_row_id", 201L);
        row.put("target_row_id", 202L);
        row.put("source_lot_id", 301L);
        row.put("target_lot_id", 0L);
        row.put("source_item_id", 1L);
        row.put("target_item_id", 1L);
        row.put("source_site_id", 10L);
        row.put("source_warehouse_id", 20L);
        row.put("source_location_id", null);
        row.put("target_site_id", 11L);
        row.put("target_warehouse_id", 21L);
        row.put("target_location_id", null);
        row.put("transaction_site_id", 10L);
        row.put("transaction_warehouse_id", 20L);
        row.put("transaction_location_id", null);
        row.put("transaction_to_site_id", 11L);
        row.put("transaction_to_warehouse_id", 21L);
        row.put("transaction_to_location_id", null);
        row.put("source_unit", "EA");
        row.put("target_unit", "EA");
        row.put("transaction_unit", "EA");
        row.put("source_quantity", new BigDecimal("10"));
        row.put("target_quantity", new BigDecimal("10"));
        row.put("transaction_quantity", new BigDecimal("10"));
        return row;
    }

    private void stubValidSyncDryRun() {
        Map<String, Object> header = syncHeader(5);
        header.put("document_date", Date.from(Instant.parse("2026-08-29T00:00:00Z")));
        header.put("create_date", Date.from(Instant.parse("2026-08-29T00:00:00Z")));
        header.put("trans_type", "INV-21");
        header.put("type", "INV-21");
        header.put("total_amount", new BigDecimal("100"));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.inv_header")
                        && sql.contains("SELECT id, code, transaction")), anyMap()))
                .thenReturn(List.of(header));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("site_history_count")
                        && sql.contains("warehouse_history_count")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "site_history_count", 0L,
                        "warehouse_history_count", 0L,
                        "lot_history_count", 0L)));

        Map<String, Object> pair = validSyncPair();
        pair.put("header_code", "TRF-001");
        pair.put("movement_date", Date.from(Instant.parse("2026-08-29T00:00:00Z")));
        pair.put("header_trans_code", "INV-21");
        pair.put("header_trans_type", "INV-21");
        pair.put("pricing_method", "FIFO");
        pair.put("standard_cost", new BigDecimal("10"));
        pair.put("transaction_amount", new BigDecimal("100"));
        pair.put("debit", "1561");
        pair.put("credit", "1562");
        pair.put("coa_id", 501L);
        pair.put("sob_id", 502L);
        pair.put("source_location_type", "warehouse");
        pair.put("target_location_type", "warehouse");
        pair.put("saved_source_unit_cost", new BigDecimal("10"));
        pair.put("saved_source_unit_cost_at_time", new BigDecimal("10"));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("JOIN scm_inv_service.lot_transaction source")), anyMap()))
                .thenReturn(List.of(pair));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("COUNT(lt.id) AS lot_row_count")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "inv_transaction_id", 101L,
                        "lot_row_count", 2L,
                        "source_count", 1L,
                        "target_count", 1L,
                        "pair_count", 1L,
                        "invalid_count", 0L)));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT tx.item_id,tx.site_id,tx.warehouse_id")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "item_code", "ITEM-1", "site_code", "SITE-A",
                        "warehouse_code", "WH-A", "lot_code", "LOT-A")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.lot_master")
                        && sql.contains("FOR UPDATE")), anyMap()))
                .thenReturn(List.of(syncLot()));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("AS pending_quantity")), anyMap()))
                .thenReturn(List.of());
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.item_warehouse")
                        && sql.contains("FOR UPDATE")), anyMap()))
                .thenReturn(List.of(
                        syncWarehouse(401L, 10L, 20L, "100", "100"),
                        syncWarehouse(402L, 11L, 21L, "20", "20")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.item_site")
                        && sql.contains("FOR UPDATE")), anyMap()))
                .thenReturn(List.of(
                        syncSite(501L, 10L, "100", "10"),
                        syncSite(502L, 11L, "20", "20")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.inv_accounting ia")
                        && sql.contains("FOR UPDATE")), anyMap()))
                .thenReturn(List.of(
                        accounting(601L, "DEBIT", "1561"),
                        accounting(602L, "CREDIT", "1562")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT config::text")), anyMap(), eq(String.class)))
                .thenReturn(List.of("{\"type\":\"SITE\"}"));
        when(jdbcTemplate.queryForObject(argThat(sql -> sql != null
                        && sql.contains("WHERE company_id=:companyId AND code=:code")),
                anyMap(), eq(Integer.class))).thenReturn(0);
    }

    private Map<String, Object> syncLot() {
        Map<String, Object> row = new HashMap<>();
        row.put("id", 301L);
        row.put("code", "LOT-A");
        row.put("status", 1);
        row.put("trans_code", "GR-01");
        row.put("trans_type", "GR");
        row.put("type", "available");
        row.put("inv_header_id", 1L);
        row.put("inv_transaction_id", 2L);
        row.put("index", 1L);
        row.put("item_id", 1L);
        row.put("site_id", 10L);
        row.put("warehouse_id", 20L);
        row.put("receiver_date", Date.from(Instant.parse("2026-08-01T00:00:00Z")));
        row.put("manufactured_at", Date.from(Instant.parse("2026-07-01T00:00:00Z")));
        row.put("expired_date", Date.from(Instant.parse("2027-08-01T00:00:00Z")));
        row.put("location_id", null);
        row.put("location_type", "warehouse");
        row.put("quantity", new BigDecimal("100"));
        row.put("available", new BigDecimal("100"));
        row.put("unit", "EA");
        row.put("unit_cost", new BigDecimal("10"));
        row.put("total_amount", new BigDecimal("1000"));
        row.put("description", "source");
        return row;
    }

    @Test
    void pendingTransferRejectsExpiredSourceBeforeBatchWrites() {
        stubValidSyncDryRun();
        Map<String, Object> lot = syncLot();
        lot.put("expired_date", Date.from(Instant.parse("2026-01-01T00:00:00Z")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                && sql.contains("FROM scm_inv_service.lot_master") && sql.contains("FOR UPDATE")), anyMap()))
                .thenReturn(List.of(lot));
        assertThatThrownBy(() -> service.sync(RequestContext.of(137L, "tester"),
                TransferSyncRequest.builder().codes(List.of("TRF-001"))
                        .key(MigrationKeyPolicy.allowedKeys().iterator().next()).check(false).build()))
                .isInstanceOf(BusinessException.class);
        verify(jdbcTemplate, never()).batchUpdate(anyString(), any(SqlParameterSource[].class));
    }

    @Test
    void transferCopiesNullableDatesAndChecksAllTargetCodesInOneQuery() {
        stubValidSyncDryRun();
        when(jdbcTemplate.queryForMap(contains("approved_headers"), anyMap())).thenReturn(Map.of(
                "approved_headers", 1L, "active_transactions", 1L, "posted_lot_rows", 2L,
                "lot_history_count", 2L, "warehouse_history_count", 2L, "site_history_count", 2L,
                "invalid_lot_rows", 0L));
        when(jdbcTemplate.queryForObject(contains("id IN (:itemSiteIds)"), anyMap(), eq(Integer.class)))
                .thenReturn(0);
        when(jdbcTemplate.queryForObject(contains("invalid_accounting"), anyMap(), eq(Integer.class)))
                .thenReturn(0);
        Map<String, Object> lot = syncLot();
        lot.put("expired_date", null);
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                && sql.contains("FROM scm_inv_service.lot_master") && sql.contains("FOR UPDATE")), anyMap()))
                .thenReturn(List.of(lot));
        service.sync(RequestContext.of(137L, "tester"),
                TransferSyncRequest.builder().codes(List.of("TRF-001"))
                        .key(MigrationKeyPolicy.allowedKeys().iterator().next()).check(false).build());
        verify(jdbcTemplate).queryForObject(contains("code IN (:codes)"), anyMap(), eq(Integer.class));
        verify(jdbcTemplate, never()).queryForObject(contains("code=:code"), anyMap(), eq(Integer.class));
        verify(jdbcTemplate).batchUpdate(contains("INSERT INTO scm_inv_service.lot_master"),
                argThat((SqlParameterSource[] rows) -> rows.length == 1
                        && rows[0].getValue("manufacturedAt").equals(lot.get("manufactured_at"))
                        && rows[0].getValue("expiredDate") == null));
    }

    private Map<String, Object> syncWarehouse(
            Long id, Long siteId, Long warehouseId, String available, String onHand
    ) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", id);
        row.put("status", 1);
        row.put("item_id", 1L);
        row.put("site_id", siteId);
        row.put("warehouse_id", warehouseId);
        row.put("location_id", null);
        row.put("location_type", "warehouse");
        row.put("unit", "EA");
        row.put("available", new BigDecimal(available));
        row.put("on_hand", new BigDecimal(onHand));
        row.put("allocated", BigDecimal.ZERO);
        row.put("allocated_so", BigDecimal.ZERO);
        row.put("allocated_gi", BigDecimal.ZERO);
        row.put("quantity_po", BigDecimal.ZERO);
        row.put("quantity_pp", BigDecimal.ZERO);
        return row;
    }

    private Map<String, Object> syncSite(
            Long id, Long siteId, String available, String averageCost
    ) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", id);
        row.put("status", 1);
        row.put("type", "available");
        row.put("site_id", siteId);
        row.put("item_id", 1L);
        row.put("unit", "EA");
        row.put("available", new BigDecimal(available));
        row.put("last_cost", new BigDecimal(averageCost));
        row.put("average_cost", new BigDecimal(averageCost));
        row.put("standard_cost", new BigDecimal(averageCost));
        row.put("description", "site");
        return row;
    }

    private Map<String, Object> accounting(Long id, String type, String code) {
        return Map.of(
                "id", id,
                "inv_transaction_id", 101L,
                "account_type", type,
                "accounting", code,
                "amount", new BigDecimal("100"),
                "coa_id", 501L,
                "sob_id", 502L);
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
        when(jdbcTemplate.queryForList(contains("SELECT tx.item_id,tx.site_id,tx.warehouse_id"), anyMap()))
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

    private TransferRollbackRequest request(boolean keep, boolean check) {
        return TransferRollbackRequest.builder()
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
    private InventoryRollbackTrialService rollbackTrial() throws Exception {
        DataSource source = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        rollbackConnection = connection;
        when(source.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(false);
        when(connection.setSavepoint()).thenReturn(mock(Savepoint.class));
        return new InventoryRollbackTrialService(source);
    }}
