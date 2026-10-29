package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.dto.transfer.TransferRollbackRequest;
import com.xdp.inv.migrate.dto.transfer.TransferSyncRequest;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.inv.migrate.service.transfer.TransferMigrationService;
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
@Tag(name = "TRANSFER Migration")
public class TransferMigrationController {

    private static final Set<String> PERMITTED_KEYS = MigrationKeyPolicy.allowedKeys();

    final TransferMigrationService transferMigrationService;

    @PostMapping("/transfer/sync")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Đồng bộ lại phiếu TRANSFER V2 nháp/chờ duyệt",
            description = "Chỉ nhận status=5 hoặc status=2. Engine migration độc lập kiểm tra cặp SOURCE/TARGET, "
                    + "tồn lô, kho/vị trí, hạch toán rồi cập nhật lot_master, item_warehouse, item_site, "
                    + "WAC và toàn bộ history như một lần phê duyệt. check=true chỉ dry-run.")
    public ResponseEntity<?> sync(
            @Parameter(description = "Id of Company")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody TransferSyncRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException(
                        "Request body is required for sync-transfer operation.");
            }
            String key = queryKey != null ? queryKey : request.getKey();
            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }
            request.setKey(key);
            return ResponseUtils.handlerSuccess(transferMigrationService.sync(
                    RequestContext.of(cid, uid), request));
        } catch (InventoryWorkspaceValidationException e) {
            return InventoryMigrationResponses.invalidWorkspace(e);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/transfer/rollback")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Rollback phiếu điều chuyển TRANSFER V2 đã phê duyệt",
            description = "Hoàn nguyên chính xác item_site, item_warehouse, lot_master từ old_data và xóa "
                    + "các history của phiếu. keepDocument=true giữ chứng từ, đưa header về status=5 và "
                    + "đưa lot đích về lot_id=0 để phê duyệt lại; false xóa toàn bộ chứng từ. "
                    + "check=true chạy thử toàn bộ kế hoạch hoàn tồn rồi rollback dữ liệu thử; lỗi trả kèm chi tiết. "
                    + "Chỉ cho phép rollback khi phiếu là movement mới nhất trên toàn bộ master bị tác động.")
    public ResponseEntity<?> rollback(
            @Parameter(description = "Id of Company")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody TransferRollbackRequest request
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
            return ResponseUtils.handlerSuccess(transferMigrationService.rollback(
                    RequestContext.of(cid, uid), request));
        } catch (InventoryWorkspaceValidationException e) {
            return InventoryMigrationResponses.invalidWorkspace(e);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
