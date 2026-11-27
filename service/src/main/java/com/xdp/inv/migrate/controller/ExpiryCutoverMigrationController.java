package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverIssue;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverRequest;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverResponse;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverSchemaIssue;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverSchemaRequest;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverSchemaResponse;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverMigrationService;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverSchemaService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/migrate-data/item-expiry")
@RequiredArgsConstructor
@RegisterReflectionForBinding({ExpiryCutoverRequest.class, ExpiryCutoverResponse.class, ExpiryCutoverSchemaRequest.class,
        ExpiryCutoverSchemaResponse.class, ExpiryCutoverSchemaIssue.class, ExpiryCutoverIssue.class})
@Tag(name = "Item Expiry Migration", description = "Chuẩn hóa cấu hình Item và snapshot GR cũ theo batch")
public class ExpiryCutoverMigrationController {

    private final ExpiryCutoverMigrationService service;
    private final ExpiryCutoverSchemaService schemaService;

    @PostMapping("/schema")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Kiểm tra/bổ sung schema HSD trước khi chuyển dữ liệu",
            description = "Schema dùng chung mọi company. Mặc định check=true chỉ đọc metadata. "
                    + "Ghi cần check=false và writesPausedConfirmed=true sau khi dừng writer mọi company. "
                    + "Chỉ bổ sung cột HSD giao dịch/lô và index Kho theo DDL cố định; không tự đổi kiểu cột "
                    + "hoặc tạo lại bảng gốc bị thiếu, không backfill, không rename bảng làm việc/Flyway history.")
    @ApiResponse(responseCode = "200", description = "Xem ready/blocked/issues trước khi chạy sync",
            content = @Content(schema = @Schema(implementation = ExpiryCutoverSchemaResponse.class)))
    public ResponseEntity<?> schema(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody ExpiryCutoverSchemaRequest request) {
        try {
            String key = request != null && request.getKey() != null ? request.getKey() : queryKey;
            if (!MigrationKeyPolicy.isAllowed(key)) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }
            return ResponseUtils.handlerSuccess(schemaService.prepare(RequestContext.of(cid, uid), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/sync")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Kiểm tra/chuyển đổi một batch HSD theo cid",
            description = "Mặc định check=true, chỉ đọc. Ghi cần check=false và writesPausedConfirmed=true. "
                    + "Mỗi request tối đa 5000 Item MD và 5000 transaction Kho; dùng hai nextAfterId "
                    + "và giữ nguyên hai throughId để tiếp tục. Metadata ghi MD trước, snapshot ghi Kho sau; lỗi retry đúng checkpoint. Batch có blockedRows không ghi gì. GR đã duyệt bỏ qua, "
                    + "nháp không freeze; lô thủ công/AUTO giữ ngày và lựa chọn lô. Schema thiếu/sai trả schemaIssues "
                    + "và chặn trước mọi truy vấn dữ liệu; dùng API /schema để chuẩn bị riêng.")
    @ApiResponse(responseCode = "200", description = "Kết quả batch; phải kiểm tra blockedRows/actions bên trong response",
            content = @Content(schema = @Schema(implementation = ExpiryCutoverResponse.class)))
    public ResponseEntity<?> sync(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody ExpiryCutoverRequest request) {
        try {
            String key = request != null && request.getKey() != null ? request.getKey() : queryKey;
            if (!MigrationKeyPolicy.isAllowed(key)) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }
            if (request != null) {
                request.setKey(key);
            }
            return ResponseUtils.handlerSuccess(service.sync(RequestContext.of(cid, uid), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
