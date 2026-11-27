package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.dto.inventory.InventoryV2MergeRequest;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.inventory.InventoryV2MergeService;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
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
@Tag(name = "Inventory Migration")
public class InventoryV2MigrationController {

    private static final Set<String> PERMITTED_KEYS = MigrationKeyPolicy.allowedKeys();

    final InventoryV2MergeService inventoryV2MergeService;
    @PostMapping("/wac/merge-v2")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Đồng bộ toàn phần các cặp bảng tồn kho migrate_* sang bảng gốc",
            description = "Upsert toàn bộ bản ghi migrate_* theo ID vào bảng gốc và xóa các bản ghi của cùng company_id "
                    + "không còn trong nguồn migrate. Hỗ trợ ITEM_SITE, ITEM_WAREHOUSE và LOT. Mặc định check=true; "
                    + "WAC rebuildFromHeader=true tính và lưu kế hoạch tồn/giá/kế toán/checkpoint. Merge chỉ đọc, "
                    + "kiểm digest nguồn/workspace và ghi kế hoạch đã chốt; không replay hoặc tính giá/tháng lần hai. "
                    + "Bản WAC cũ thiếu kế hoạch phải dựng lại. check=true ghi thử tiền/audit trong savepoint rồi rollback "
                    + "để bắt lỗi partition/constraint. check=false ghi một lần và rollback toàn bộ nếu lỗi. "
                    + "Cả check=true và check=false trả HTTP 400 inventory_migrate_validation_failed khi lỗi đối soát, "
                    + "giữ cùng rule cho lỗi nghiệp vụ; check chỉ thành công sau khi qua đủ điều kiện. "
                    + "Merge thật đồng bộ unitCost/totalAmount, tổng inv_header, Nợ/Có inv_accounting và checkpoint; "
                    + "GL để xử lý sau. "
                    + "AVERAGE_PERIOD giữ đơn giá/thành tiền phiếu và giá lô đã lưu; Nợ/Có được đồng bộ theo "
                    + "tiền phiếu, không chốt lại giá kỳ. Điều chuyển cùng nhà máy được phép không có Nợ/Có. "
                    + "Cặp COGS riêng bằng 0 được bảo toàn; COGS có tiền hoặc thiếu cặp vẫn chặn để đối soát. "
                    + "Nguồn đổi sau dựng WAC phải dựng/check lại; lỗi cuối rollback cả sáu bảng và toàn bộ tiền. "
                    + "tất cả cặp được chọn được ghi trong cùng một transaction.")
    public ResponseEntity<?> merge(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody InventoryV2MergeRequest request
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
        } catch (InventoryWorkspaceValidationException e) {
            return InventoryMigrationResponses.invalidWorkspace(e);
        } catch (Exception e) {
            log.error("Failed to execute mergeInventoryV2: {}", e.getMessage(), e);
            return ResponseUtils.handlerException(e);
        }
    }

    // --- GI Rollback Endpoints ---
}
