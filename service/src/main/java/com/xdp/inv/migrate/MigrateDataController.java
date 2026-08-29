
package com.xdp.inv.migrate;

import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import jakarta.annotation.PreDestroy;

@Slf4j
@RestController
@RequestMapping("/migrate-data")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "MigrateDataController", description = "Bộ điều phối đồng bộ và xác thực chứng từ GR từ PO sang Kho")
public class MigrateDataController {

    private static final Set<String> PERMITTED_KEYS = MigrationKeyPolicy.allowedKeys();

    final GrPoSyncAuditService grPoSyncAuditService;
    final GrPoRetryBatchService grPoRetryBatchService;
    final GrMigrationService grMigrationService;
    final GiMigrationService giMigrationService;
    final TransferMigrationService transferMigrationService;
    final WacMigrationService wacMigrationService;
    final InventoryV2MergeService inventoryV2MergeService;
    final ExecutorService asyncSyncExecutor = Executors.newSingleThreadExecutor();

    @PreDestroy
    public void shutdownExecutor() {
        asyncSyncExecutor.shutdown();
    }

    // --- GR-PO Migration Endpoints ---
    @PostMapping("/gr-po/sync-audit")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Tra soát GR từ PO chưa sang INV hoặc đồng bộ bị lỗi",
            description = "Đối chiếu trực tiếp hai schema PO/INV và ghép log_sync_data mới nhất. "
                    + "Mặc định chỉ trả NOT_IN_INV và SYNC_ERROR; truyền states=[SYNCED] khi cần xem dữ liệu đã sang thành công.")
    public ResponseEntity<?> auditGrPoSync(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody(required = false) MigrateRequest.GrPoSyncAuditRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    grPoSyncAuditService.search(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gr-po/retry-batch")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Đồng bộ lại độc lập các GR được chọn từ màn hình tra soát",
            description = "Mỗi mã GR chạy trong transaction riêng. Một phiếu lỗi không rollback các phiếu thành công; "
                    + "response luôn trả kết quả theo từng mã.")
    public ResponseEntity<?> retryGrPoBatch(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody MigrateRequest.RetryBatchRequest request
    ) {
        try {
            String key = queryKey != null ? queryKey : request != null ? request.getKey() : null;
            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing retry key");
            }
            return ResponseUtils.handlerSuccess(
                    grPoRetryBatchService.retry(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gr-po/check")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Kiểm tra dữ liệu chứng từ trước khi đồng bộ (Dry Run)",
            description = "Thực hiện kiểm tra tính hợp lệ nghiệp vụ của các chứng từ GR PO. Nếu truyền danh sách mã phiếu, hệ thống sẽ kiểm tra danh sách đó (kể cả đã đồng bộ) và trả về trạng thái warning kèm thông tin sử dụng chi tiết nếu showUsed = true. Cấu hình ignoreCodes để bỏ qua các phiếu đặc thù.")
    public ResponseEntity<?> check(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody(required = false) MigrateRequest.CheckRequest request
    ) {
        try {
            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(grMigrationService.checkData(context, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gr-po/sync")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Đồng bộ dữ liệu chứng từ GR từ PO sang Kho",
            description = "Thực hiện đồng bộ các chứng từ GR PO chưa đồng bộ sang Kho. Đầu vào có thể cấu hình danh sách mã phiếu cụ thể, danh sách mã phiếu bỏ qua (ignoreCodes) và khóa bảo mật key.")
    public ResponseEntity<?> sync(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody(required = false) MigrateRequest.SyncRequest request
    ) {
        try {
            String key = queryKey;
            boolean async = false;

            if (request != null) {
                if (request.getKey() != null) key = request.getKey();

                if (request.getAsync() != null) async = request.getAsync();
            }

            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing sync key");
            }

            RequestContext context = RequestContext.of(cid, uid);
            if (async) {
                final MigrateRequest.SyncRequest finalRequest = request;
                asyncSyncExecutor.submit(() -> {
                    try {
                        grMigrationService.syncData(context, finalRequest);
                    } catch (Exception e) {
                        log.error("Async sync failed for company {} by user {}", cid, uid, e);
                    }
                });
                return ResponseUtils.handlerSuccess(Map.of(
                        "status", "processing",
                        "message", "Syncing task has been submitted to background execution"
                ));
            } else {
                return ResponseUtils.handlerSuccess(grMigrationService.syncData(context, request));
            }
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gr-po/resync")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Quét và đồng bộ lại các phiếu GR-PO đã chuyển sang Kho",
            description = "Đối chiếu gr_transaction với inv_transaction theo ref_id/ref_header_code; "
                    + "chỉ cập nhật số lượng, đơn giá, tổng tiền khi chưa có bất kỳ movement tồn phía sau. "
                    + "Hỗ trợ check=true để chỉ xem chênh lệch.")
    public ResponseEntity<?> resync(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody(required = false) MigrateRequest.ResyncRequest request
    ) {
        try {
            String key = queryKey != null ? queryKey : request != null ? request.getKey() : null;
            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing resync key");
            }
            return ResponseUtils.handlerSuccess(
                    grMigrationService.resyncData(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gr-po/adjust")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Điều chỉnh số lượng/đơn giá hoặc xóa dòng GR-PO đã đồng bộ",
            description = "Chỉ xử lý GR sinh từ scm-po-service và PO phải được sửa trước. Hệ thống khóa "
                    + "theo công ty, đối chiếu toàn bộ row PO/INV, chặn mọi movement tồn phía sau và kiểm tra "
                    + "đúng một cặp DEBIT/CREDIT. API không sửa PO, không đẩy GL; phiếu INV được đưa về nháp để duyệt lại.")
    public ResponseEntity<?> adjustGrPo(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody MigrateRequest.AdjustGrRequest request
    ) {
        try {
            String key = queryKey != null ? queryKey : request != null ? request.getKey() : null;
            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing adjust key");
            }
            return ResponseUtils.handlerSuccess(
                    grMigrationService.adjustData(RequestContext.of(cid, uid), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/gr-po/rollback")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Rollback (thu hồi) dữ liệu chứng từ đã đồng bộ",
            description = "Thu hồi GR-PO và hoàn lại tồn/history. keepDocument=false xóa hẳn chứng từ INV; "
                    + "keepDocument=true giữ inv_header/inv_transaction/inv_accounting, đưa header về status=5, "
                    + "xóa lot cũ để lần phê duyệt lại sinh lot mới và gán lại lot_id theo từng dòng. "
                    + "Cả hai chế độ đều xóa ref_usage cũ và đặt PO gr_header.is_synced=false. "
                    + "Có thể dry-run bằng check=true. API không xử lý GL.")
    public ResponseEntity<?> rollback(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody MigrateRequest.RollbackRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for rollback operation.");
            }

            String key = queryKey;
            if (request.getKey() != null) {
                key = request.getKey();
            }

            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing rollback key");
            }

            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(grMigrationService.rollbackData(context, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    // --- GR Adjustment Endpoints ---
    @PostMapping("/gr/scan-used-lots")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Quét các phiếu đang sử dụng lô (GI, ADJ, TRN, TRANSFER)",
            description = "Quét inv_header GI/ADJ/ADJ-IN/ADJ-OUT/TRN/TRANSFER có lot_transaction đang hiệu lực và phiếu ở trạng thái 1 hoặc 2. Cho phép lọc theo lotCode, itemCode, headerCode.")
    public ResponseEntity<?> scanUsedLots(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody(required = false) MigrateRequest.ScanUsedLotsRequest request
    ) {
        try {
            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(grMigrationService.scanUsedLots(context, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gr/adjust")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Điều chỉnh số lượng/đơn giá hoặc xóa dòng của phiếu nhập kho (GR) đã phê duyệt",
            description = "Thực hiện điều chỉnh số lượng/giá hoặc xóa dòng của phiếu nhập GR (inv_header) đã được duyệt. Hệ thống tự động kiểm tra xem lô hàng đã được sử dụng chưa và tiến hành tính toán lại giá trung bình, cập nhật toàn bộ lịch sử kho liên quan.")
    public ResponseEntity<?> adjustGr(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody MigrateRequest.AdjustGrRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for adjust-gr operation.");
            }

            String key = queryKey;
            if (request.getKey() != null) {
                key = request.getKey();
            }

            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }

            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(grMigrationService.adjustData(context, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gr/rollback")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Rollback (thu hồi) phiếu nhập kho (GR) đã duyệt",
            description = "Thực hiện thu hồi/rollback lịch sử kho của phiếu nhập GR. Nếu keepDocument=true thì giữ chứng từ và chuyển inv_header về trạng thái 5 (nháp); false sẽ xóa toàn bộ chứng từ. Tự động chặn khi có biến động tồn phía sau.")
    public ResponseEntity<?> rollbackGr(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody MigrateRequest.RollbackGrRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for rollback-gr operation.");
            }

            String key = queryKey;
            if (request.getKey() != null) {
                key = request.getKey();
            }

            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }

            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(grMigrationService.rollbackData(context, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gr/calculate-avg-cost")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Tính giá GR và dựng đầy đủ các cặp tồn kho V2",
            description = "Tính giá nhập GR, dựng/replay ITEM_SITE, ITEM_WAREHOUSE và LOT sang V2, "
                    + "ưu tiên kế thừa ID nguồn. check=true chỉ kiểm tra; chỉ useProd=true mới chọn production.")
    public ResponseEntity<?> calculateGrAvgCost(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody MigrateRequest.RecalculateWacRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for calculate-gr-avg-cost operation.");
            }

            String key = queryKey != null ? queryKey : request.getKey();
            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }

            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(wacMigrationService.calculateGrAvgCost(context, request));
        } catch (Exception e) {
            log.error("Failed to execute calculateGrAvgCost: {}", e.getMessage(), e);
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping({"/wac/recalculate-history", "/gr/recalculate-wac"})
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Bước 1: Tính toán lại giá vốn WAC cho toàn bộ lịch sử Nhập GR & Xuất GI (Chỉ ghi item_site & item_site_history)",
            description = "Thực hiện quét lại toàn bộ dữ liệu lịch sử Nhập GR và Xuất GI đã duyệt (status = 1), tính lại giá vốn trung bình lũy tiến (WAC) di động và tồn khả dụng cho item_site và item_site_history. HOÀN TOÀN KHÔNG ghi đè giá lên các bảng giao dịch GI (lot_transaction, inv_transaction, inv_header), giúp bạn kiểm tra đối soát giá vốn WAC trước.")
    public ResponseEntity<?> recalculateWacHistory(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody MigrateRequest.RecalculateWacRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for recalculate-wac-history operation.");
            }

            String key = queryKey != null ? queryKey : request.getKey();
            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }

            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(wacMigrationService.recalculateWacHistory(context, request));
        } catch (Exception e) {
            log.error("Failed to execute recalculateWacHistory: {}", e.getMessage(), e);
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/wac/check-differences")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Quét item/site đang lệch giá WAC mà không cập nhật dữ liệu",
            description = "Replay lịch sử WAC bằng cùng thuật toán recalculate-history và trả về giá cũ/mới, "
                    + "mức chênh lệch cùng history, phiếu và transaction đầu tiên/toàn bộ gây lệch. API luôn chạy read-only.")
    public ResponseEntity<?> checkWacDifferences(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody MigrateRequest.RecalculateWacRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for check-wac-differences operation.");
            }

            String key = queryKey != null ? queryKey : request.getKey();
            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }

            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(wacMigrationService.checkWacDifferences(context, request));
        } catch (Exception e) {
            log.error("Failed to execute checkWacDifferences: {}", e.getMessage(), e);
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gi/recalculate-cost")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Bước 2: Tính lại giá vốn và tiền cho toàn bộ chuỗi giao dịch GI",
            description = "Dùng chung engine với /wac/recalculate-all. Item AVERAGE lấy WAC đúng thời điểm phiếu GI "
                    + "để cập nhật unit_cost và unit_cost_at_time của từng lot_transaction; các phương pháp còn lại "
                    + "giữ giá thực tế từng lô. Tổng SUM(lot.quantity * lot.unit_cost) cập nhật inv_transaction, "
                    + "sau đó đồng bộ tất cả inv_accounting của transaction và SUM lên inv_header. check=true chỉ "
                    + "tính và kiểm tra; các bảng giao dịch nguồn chỉ được ghi khi useProd=true.")
    public ResponseEntity<?> recalculateGiCost(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody MigrateRequest.RecalculateWacRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for recalculate-cost operation.");
            }

            String key = queryKey;
            if (request.getKey() != null) {
                key = request.getKey();
            }

            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }

            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(wacMigrationService.syncGiExportCost(context, request));
        } catch (Exception e) {
            log.error("Failed to execute recalculateGiCost: {}", e.getMessage(), e);
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/wac/recalculate-all")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Tính lại toàn bộ tồn kho và WAC sang các bảng V2",
            description = "Replay theo thời gian các luồng GR, GI, hủy GR, hủy GI và các movement kho khác. "
                    + "Có thể chọn ITEM_SITE, ITEM_WAREHOUSE, LOT qua rebuildPairs; để trống chạy cả ba cặp.")
    public ResponseEntity<?> recalculateWacAll(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody MigrateRequest.RecalculateWacRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for recalculate-all operation.");
            }

            String key = queryKey;
            if (request.getKey() != null) {
                key = request.getKey();
            }

            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }

            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(wacMigrationService.recalculateWac(context, request));
        } catch (Exception e) {
            log.error("Failed to execute recalculateWacAll: {}", e.getMessage(), e);
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/wac/merge-v2")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Đồng bộ toàn phần các cặp bảng tồn kho V2 sang bảng gốc",
            description = "Upsert toàn bộ bản ghi V2 theo ID vào bảng gốc và xóa các bản ghi của cùng company_id "
                    + "không còn trong V2. Hỗ trợ ITEM_SITE, ITEM_WAREHOUSE và LOT. Mặc định check=true; "
                    + "tất cả cặp được chọn được ghi trong cùng một transaction.")
    public ResponseEntity<?> mergeInventoryV2(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody MigrateRequest.MergeInventoryV2Request request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for merge-v2 operation.");
            }
            String key = queryKey != null ? queryKey : request.getKey();
            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }
            return ResponseUtils.handlerSuccess(
                    inventoryV2MergeService.merge(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            log.error("Failed to execute mergeInventoryV2: {}", e.getMessage(), e);
            return ResponseUtils.handlerException(e);
        }
    }

    // --- GI Rollback Endpoints ---

    @PostMapping("/transfer/rollback")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Rollback phiếu điều chuyển TRANSFER V2 đã phê duyệt",
            description = "Hoàn nguyên chính xác item_site, item_warehouse, lot_master từ old_data và xóa "
                    + "các history của phiếu. keepDocument=true giữ chứng từ, đưa header về status=5 và "
                    + "đưa lot đích về lot_id=0 để phê duyệt lại; false xóa toàn bộ chứng từ. "
                    + "check=true chỉ kiểm tra phạm vi và ràng buộc, không thay đổi dữ liệu. "
                    + "Chỉ cho phép rollback khi phiếu là movement mới nhất trên toàn bộ master bị tác động.")
    public ResponseEntity<?> rollbackTransfer(
            @Parameter(description = "Id of Company")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody MigrateRequest.RollbackTransferRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException(
                        "Request body is required for rollback-transfer operation.");
            }
            String key = queryKey != null ? queryKey : request.getKey();
            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }
            request.setKey(key);
            return ResponseUtils.handlerSuccess(transferMigrationService.rollbackTransfer(
                    RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gi/rollback")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Rollback lịch sử kho của phiếu GI/GI-RET đã phê duyệt",
            description = "Chỉ rollback khi phiếu là movement cuối trên toàn bộ site, kho/vị trí và lô liên quan; chặn khi có history, lot reference hoặc allocation phía sau. GI-RET bị chặn nếu GR gốc đã có AP/credit note. keepDocument=true (mặc định) giữ inv_header/inv_transaction/lot_transaction/inv_accounting và đưa header về status=5; false hoàn tồn rồi xóa hẳn bộ chứng từ. Không can thiệp GL.")
    public ResponseEntity<?> rollbackGi(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody MigrateRequest.RollbackGiRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for rollback-gi operation.");
            }

            String key = queryKey;
            if (request.getKey() != null) {
                key = request.getKey();
            }

            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }

            request.setKey(key);
            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(giMigrationService.rollbackGi(context, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gi/regenerate")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Sinh lại dữ liệu (lô hàng, hạch toán) cho phiếu xuất kho GI mới/nháp",
            description = "Thực hiện tính toán lại và sinh mới dữ liệu lot_transaction (tìm/phân bổ các lô phù hợp từ lot_master) và inv_accounting (bút toán nợ/có) cho phiếu xuất kho GI đang ở trạng thái nháp (status = 5).")
    public ResponseEntity<?> regenerateGi(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody MigrateRequest.RegenerateGiRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for regenerate-gi operation.");
            }

            String key = queryKey;
            if (request.getKey() != null) {
                key = request.getKey();
            }

            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }

            request.setKey(key);
            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(giMigrationService.regenerateGiData(context, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gi/delete")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Xóa phiếu xuất kho GI ở trạng thái nháp, chờ duyệt, từ chối, hủy",
            description = "Xóa GI ở trạng thái 2,3,4,5; release chính xác mọi allocation HOLD/CONFIRMED còn lại và chặn nếu vẫn có history đã duyệt. Không cho phép xóa phiếu status = 1.")
    public ResponseEntity<?> deleteGi(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody MigrateRequest.DeleteGiRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for delete-gi operation.");
            }

            String key = queryKey;
            if (request.getKey() != null) {
                key = request.getKey();
            }

            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }

            request.setKey(key);
            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(giMigrationService.deleteGi(context, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gi/adjust")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Điều chỉnh số lượng/đơn giá hoặc xóa dòng của phiếu GI/GI-RET",
            description = "Hỗ trợ trạng thái 1,2,3,5; không sửa phiếu đã hủy. Với phiếu đã duyệt chỉ điều chỉnh khi không có giao dịch phía sau chạm cùng site, kho/vị trí hoặc lô. Dòng tự phân bổ nhiều lô chỉ cho phép xóa cả dòng; muốn đổi số lượng/giá/lô phải rollback về nháp và regenerate. Kiểm tra allocation, tồn âm, AP của GI-RET và replay bằng WAC engine dùng chung.")
    public ResponseEntity<?> adjustGi(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody MigrateRequest.AdjustGiRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for adjust-gi operation.");
            }

            String key = queryKey;
            if (request.getKey() != null) {
                key = request.getKey();
            }

            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }

            request.setKey(key);
            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(giMigrationService.adjustGiData(context, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
