package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.dto.gr.GrAdjustRequest;
import com.xdp.inv.migrate.dto.gr.GrRollbackRequest;
import com.xdp.inv.migrate.dto.gr.GrUsedLotScanRequest;

import com.xdp.inv.migrate.dto.gr.GrAdjustRequest;
import com.xdp.inv.migrate.dto.gr.GrRollbackRequest;
import com.xdp.inv.migrate.dto.gr.GrUsedLotScanRequest;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.gr.GrMigrationService;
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
@Slf4j
@RestController
@RequestMapping("/migrate-data")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "GR Migration")
public class GrMigrationController {

    private static final Set<String> PERMITTED_KEYS = MigrationKeyPolicy.allowedKeys();

    final GrMigrationService grMigrationService;
    @PostMapping("/gr/scan-used-lots")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Quét các phiếu đang sử dụng lô (GI, ADJ, TRN, TRANSFER)",
            description = "Quét inv_header GI/ADJ/ADJ-IN/ADJ-OUT/TRN/TRANSFER có lot_transaction đang hiệu lực và phiếu ở trạng thái 1 hoặc 2. Cho phép lọc theo lotCode, itemCode, headerCode.")
    public ResponseEntity<?> scanUsedLots(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody(required = false) GrUsedLotScanRequest request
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
    public ResponseEntity<?> adjust(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody GrAdjustRequest request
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
            return ResponseUtils.handlerSuccess(grMigrationService.adjust(context, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gr/rollback")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Rollback (thu hồi) phiếu nhập kho (GR) đã duyệt",
            description = "Thực hiện thu hồi/rollback lịch sử kho của phiếu nhập GR. Nếu keepDocument=true thì giữ chứng từ và chuyển inv_header về trạng thái 5 (nháp); false sẽ xóa toàn bộ chứng từ. Tự động chặn khi có biến động tồn phía sau.")
    public ResponseEntity<?> rollback(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody GrRollbackRequest request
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
            return ResponseUtils.handlerSuccess(grMigrationService.rollback(context, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
