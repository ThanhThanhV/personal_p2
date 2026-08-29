package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.dto.grpo.GrPoCheckRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoResyncRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoRetryBatchRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoRollbackRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoSyncAuditRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoSyncRequest;

import com.xdp.inv.migrate.dto.grpo.GrPoAdjustRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoCheckRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoResyncRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoRetryBatchRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoRollbackRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoSyncAuditRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoSyncRequest;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.gr.GrMigrationService;
import com.xdp.inv.migrate.service.grpo.GrPoRetryBatchService;
import com.xdp.inv.migrate.service.grpo.GrPoSyncAuditService;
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
import jakarta.annotation.PreDestroy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Slf4j
@RestController
@RequestMapping("/migrate-data")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "GR-PO Migration")
public class GrPoMigrationController {

    private static final Set<String> PERMITTED_KEYS = MigrationKeyPolicy.allowedKeys();

    final GrPoSyncAuditService grPoSyncAuditService;
    final GrPoRetryBatchService grPoRetryBatchService;
    final GrMigrationService grMigrationService;
    final ExecutorService asyncSyncExecutor = Executors.newSingleThreadExecutor();

    @PreDestroy
    public void shutdownExecutor() {
        asyncSyncExecutor.shutdown();
    }

    @PostMapping("/gr-po/sync-audit")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Tra soát GR từ PO chưa sang INV hoặc đồng bộ bị lỗi",
            description = "Đối chiếu trực tiếp hai schema PO/INV và ghép log_sync_data mới nhất. "
                    + "Mặc định chỉ trả NOT_IN_INV và SYNC_ERROR; truyền states=[SYNCED] khi cần xem dữ liệu đã sang thành công.")
    public ResponseEntity<?> auditGrPoSync(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody(required = false) GrPoSyncAuditRequest request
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
            @RequestBody GrPoRetryBatchRequest request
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
            @RequestBody(required = false) GrPoCheckRequest request
    ) {
        try {
            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(grMigrationService.check(context, request));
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
            @RequestBody(required = false) GrPoSyncRequest request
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
                final GrPoSyncRequest finalRequest = request;
                asyncSyncExecutor.submit(() -> {
                    try {
                        grMigrationService.sync(context, finalRequest);
                    } catch (Exception e) {
                        log.error("Async sync failed for company {} by user {}", cid, uid, e);
                    }
                });
                return ResponseUtils.handlerSuccess(Map.of(
                        "status", "processing",
                        "message", "Syncing task has been submitted to background execution"
                ));
            } else {
                return ResponseUtils.handlerSuccess(grMigrationService.sync(context, request));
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
            @RequestBody(required = false) GrPoResyncRequest request
    ) {
        try {
            String key = queryKey != null ? queryKey : request != null ? request.getKey() : null;
            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing resync key");
            }
            return ResponseUtils.handlerSuccess(
                    grMigrationService.resync(RequestContext.of(cid, uid), request));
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
    public ResponseEntity<?> adjust(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody GrPoAdjustRequest request
    ) {
        try {
            String key = queryKey != null ? queryKey : request != null ? request.getKey() : null;
            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing adjust key");
            }
            return ResponseUtils.handlerSuccess(
                    grMigrationService.adjust(RequestContext.of(cid, uid), request));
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
            @RequestBody GrPoRollbackRequest request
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
            return ResponseUtils.handlerSuccess(grMigrationService.rollback(context, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    // --- GR Adjustment Endpoints ---
}
