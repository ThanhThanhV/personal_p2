package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.dto.gi.GiAdjustRequest;
import com.xdp.inv.migrate.dto.gi.GiDeleteRequest;
import com.xdp.inv.migrate.dto.gi.GiRegenerateRequest;
import com.xdp.inv.migrate.dto.gi.GiRollbackRequest;

import com.xdp.inv.migrate.dto.gi.GiAdjustRequest;
import com.xdp.inv.migrate.dto.gi.GiDeleteRequest;
import com.xdp.inv.migrate.dto.gi.GiRegenerateRequest;
import com.xdp.inv.migrate.dto.gi.GiRollbackRequest;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.gi.GiMigrationService;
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
@Tag(name = "GI Migration")
public class GiMigrationController {

    private static final Set<String> PERMITTED_KEYS = MigrationKeyPolicy.allowedKeys();

    final GiMigrationService giMigrationService;
    @PostMapping("/gi/rollback")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Rollback lịch sử kho của phiếu GI/GI-RET đã phê duyệt",
            description = "Chỉ rollback khi phiếu là movement cuối trên toàn bộ site, kho/vị trí và lô liên quan; chặn khi có history, lot reference hoặc allocation phía sau. GI-RET bị chặn nếu GR gốc đã có AP/credit note. keepDocument=true (mặc định) giữ inv_header/inv_transaction/lot_transaction/inv_accounting và đưa header về status=5; false hoàn tồn rồi xóa hẳn bộ chứng từ. Không can thiệp GL.")
    public ResponseEntity<?> rollback(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody GiRollbackRequest request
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
            return ResponseUtils.handlerSuccess(giMigrationService.rollback(context, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gi/regenerate")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Sinh lại dữ liệu (lô hàng, hạch toán) cho phiếu xuất kho GI mới/nháp",
            description = "Thực hiện tính toán lại và sinh mới dữ liệu lot_transaction (tìm/phân bổ các lô phù hợp từ lot_master) và inv_accounting (bút toán nợ/có) cho phiếu xuất kho GI đang ở trạng thái nháp (status = 5).")
    public ResponseEntity<?> regenerate(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody GiRegenerateRequest request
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
            return ResponseUtils.handlerSuccess(giMigrationService.regenerate(context, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gi/delete")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Xóa phiếu xuất kho GI ở trạng thái nháp, chờ duyệt, từ chối, hủy",
            description = "Xóa GI ở trạng thái 2,3,4,5; release chính xác mọi allocation HOLD/CONFIRMED còn lại và chặn nếu vẫn có history đã duyệt. Không cho phép xóa phiếu status = 1.")
    public ResponseEntity<?> delete(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody GiDeleteRequest request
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
            return ResponseUtils.handlerSuccess(giMigrationService.delete(context, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gi/adjust")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Điều chỉnh số lượng/đơn giá hoặc xóa dòng của phiếu GI/GI-RET",
            description = "Hỗ trợ trạng thái 1,2,3,5; không sửa phiếu đã hủy. Với phiếu đã duyệt chỉ điều chỉnh khi không có giao dịch phía sau chạm cùng site, kho/vị trí hoặc lô. Dòng tự phân bổ nhiều lô chỉ cho phép xóa cả dòng; muốn đổi số lượng/giá/lô phải rollback về nháp và regenerate. Kiểm tra allocation, tồn âm, AP của GI-RET và replay bằng WAC engine dùng chung.")
    public ResponseEntity<?> adjust(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody GiAdjustRequest request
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
            return ResponseUtils.handlerSuccess(giMigrationService.adjust(context, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
