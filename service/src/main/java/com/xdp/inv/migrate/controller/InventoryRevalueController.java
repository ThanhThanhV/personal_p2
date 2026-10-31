package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueResult;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.inv.migrate.service.revalue.InventoryRevalueService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/migrate-data/inventory")
@RequiredArgsConstructor
@Tag(name = "Định giá lại lịch sử Kho", description = "Check trước ghi, sửa giá nguồn và replay WAC xuyên kỳ theo chuỗi phụ thuộc")
public class InventoryRevalueController {

    private final InventoryRevalueService service;

    @PostMapping("/revalue")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(operationId = "revalueInventoryHistory", summary = "Kiểm tra/sửa giá và tính lại toàn chuỗi từ phiếu đã ghi sổ",
            description = "Mặc định check=true: tính, thử đủ SQL trong savepoint rồi rollback; không commit dữ liệu. "
                    + "Nếu chưa có schema audit, chỉ tính/đối soát và trả readyToApply=false; không tạo DDL ngầm. "
                    + "Đọc toàn lịch sử của tập hàng trên mọi kho/site, kể cả backdate; "
                    + "tính lại giá nguồn, WAC, layer, GI/ADJ/TRANSFER, history, tổng phiếu và Nợ/Có Kho. "
                    + "Giữ lượng, ngày, mã/ID lô, NSX/HSD, serial và reservation; không gọi lại approval hoặc GL. "
                    + "CORRECT_SOURCE_COST chỉ cho input độc lập hợp lệ; REPLAY_DERIVED_COST không nhận giá tay thay WAC. "
                    + "Nhập từ PO/MRP vẫn tính theo giá Kho, kể cả 0; khi sửa trực tiếp, "
                    + "trả trạng thái chờ đối soát nguồn, không sửa ngược nguồn. "
                    + "Apply check=false phải có expectedPlanDigest, requestId và version header/dòng từ check; "
                    + "nguồn thay đổi thì PLAN_STALE, retry requestId cùng nội dung không ghi lần hai. "
                    + "Thiếu source/history/quy đổi, âm tồn/tiền, kỳ đóng hoặc policy không đủ đều trả lỗi có phiếu/hàng/kho/lô. "
                    + "Tối đa 20 phiếu/200 dòng gốc, 200000 row snapshot và 300 chi tiết response; không cắt một chuỗi để commit từng phần.")
    @ApiResponse(responseCode = "200", description = "Envelope Inventory chứa CHECKED/APPLIED, digest, scope và chênh lệch",
            content = @Content(schema = @Schema(implementation = InventoryRevalueResult.class)))
    @ApiResponse(responseCode = "400", description = "Check/apply bị chặn: message tiếng Việt và data.issues "
            + "chỉ rõ rule/table/phiếu/dòng/bucket; không có partial commit")
    @ApiResponse(responseCode = "403", description = "Không có quyền CREATE/migration")
    public ResponseEntity<?> revalue(
            @Parameter(description = "Công ty/tenant đã xác thực", required = true) @RequestHeader("cid") Long cid,
            @Parameter(description = "Người thực hiện để audit") @RequestHeader(value = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Migration key, có thể truyền trong body; không lưu audit")
            @RequestParam(value = "key", required = false) String key,
            @RequestBody InventoryRevalueRequest request) {
        try {
            if (request != null && request.getKey() == null) {
                request.setKey(key);
            }
            return ResponseUtils.handlerSuccess(service.revalue(RequestContext.of(cid, uid), request));
        } catch (InventoryWorkspaceValidationException failure) {
            return InventoryMigrationResponses.invalidWorkspace(failure);
        } catch (Exception failure) {
            return ResponseUtils.handlerException(failure);
        }
    }
}
