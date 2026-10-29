package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;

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
    @Operation(summary = "Tra soat GR tu PO chua sang INV hoac dong bo bi loi",
            description = "Doc nguon va inventorySynced qua SDK PO, ghep phieu va log cuc bo INV. "
                    + "Mac dinh tra NOT_IN_INV va SYNC_ERROR; SYNCED chi co nghia da co phieu INV, "
                    + "khong co nghia da phe duyet hoac da keo het. inv_status cho biet trang thai kho.")
    public ResponseEntity<?> auditGrPoSync(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody(required = false) GrPoSyncAuditRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    grPoSyncAuditService.search(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            log.error("GR-PO sync-audit failed: companyId={}", cid, e);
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
            description = "Thực hiện kiểm tra tính hợp lệ nghiệp vụ của các chứng từ GR PO. "
                    + "Nếu truyền mã phiếu, kiểm tra cả phiếu đã đồng bộ; showUsed=true hiển thị usage. "
                    + "ignoreCodes bỏ qua các phiếu đặc thù. preserveHistoricalExpiry=true kiểm tra GR tự động "
                    + "đã duyệt theo NSX/HSD và snapshot lịch sử, tương ứng chế độ sync; mặc định true. "
                    + "Truyền false để kiểm tra cấu hình Item hiện tại.")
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
    @Operation(summary = "Dong bo GR tu PO sang Kho",
            description = "syncAuto=true hoac null di luong tu dong; false chi tao nhap rang buoc GR goc. "
                    + "Kiem tra nhap va usage de chan vuot. Nguon, usage va marker PO duoc xu ly qua SDK API. "
                    + "Loi tra inventorySynced=false; phieu da ton tai khong duoc tao trung. "
                    + "preserveHistoricalExpiry=true replay GR tu dong da duyet: giu ngay lich su ke ca null, "
                    + "dung snapshot nguon neu co; khong capture lai Item. Mac dinh true, ke ca khong truyen body; "
                    + "truyen false de kiem tra cau hinh Item hien tai. Nhanh tao nhap khong doi.")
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
    @Operation(summary = "Doi soat va sua phieu GR-PO tu dong da phe duyet",
            description = "Chi sua toan bo nguon cho phieu PO day syncAuto=true. Nhap, pending, phieu keo tay "
                    + "va syncAuto=false duoc bo qua trong skippedReceipts de giu luong nhap mot phan. "
                    + "Doc PO qua SDK, cap nhat usage qua API; phuc hoi du ba cap ton/history va replay toan ky "
                    + "cua cac hang lien quan, gom ca movement phia sau. check=true mo phong va rollback moi thay doi. "
                    + "Giu nguyen NSX/HSD va snapshot dang luu o Kho, khong tinh lai theo Item.")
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
        } catch (InventoryWorkspaceValidationException e) {
            return InventoryMigrationResponses.invalidWorkspace(e);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gr-po/adjust")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Dieu chinh GR-PO tu dong theo nguon PO da sua",
            description = "Chi ho tro phieu PO day syncAuto=true da phe duyet. Phieu thu cong/nhap mot phan "
                    + "phai xu ly theo workflow kho. Khoa theo cong ty, chan movement phia sau, kiem tra cap "
                    + "DEBIT/CREDIT. Go usage qua API PO va dua INV ve nhap; khong sua nguon PO hoac day GL.")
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
    @Operation(summary = "Rollback du lieu GR-PO tai Kho",
            description = "Hoan ton/history va go dung usage cua tung dong INV qua API PO. "
                    + "keepDocument=true giu phieu nhap va scope goc; false xoa phieu INV. "
                    + "Sau commit danh dau inventorySynced=false cho cac GR nguon, khong dung ma phieu kho. "
                    + "Bu lai usage neu transaction INV rollback. check=true tinh thu rollback, ton/WAC/gia xuat "
                    + "va history toan ky cua hang lien quan, sau do rollback du lieu thu. Loi tra chi tiet bang/phieu/hang/ngay/so du. "
                    + "Day la thao tac bao tri, khong phai cancel-document huy nghiep vu GR/FM; khong xu ly GL.")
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
        } catch (InventoryWorkspaceValidationException e) {
            return InventoryMigrationResponses.invalidWorkspace(e);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    // --- GR Adjustment Endpoints ---
}
