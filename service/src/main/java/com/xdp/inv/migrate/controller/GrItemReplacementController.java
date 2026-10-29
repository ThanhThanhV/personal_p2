package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.dto.gr.GrReplaceItemsRequest;
import com.xdp.inv.migrate.service.gr.GrItemReplacementService;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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
@RequestMapping("/migrate-data/gr")
@RequiredArgsConstructor
@Tag(name = "GR Migration")
public class GrItemReplacementController {
    private final GrItemReplacementService service;

    @PostMapping("/replace-items")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Kiểm tra/đổi hàng hóa của phiếu nhập đã duyệt",
            description = "Mặc định check=true: chạy thử toàn bộ đổi hàng, tồn/WAC/giá xuất/history rồi rollback. "
                    + "check=false yêu cầu expectedVersion của đầu phiếu và từng dòng nhận từ check. "
                    + "Giữ ngày, lượng, đơn vị nhập và tổng tiền; tự sinh lô AUTO mới, cập nhật tài khoản tồn theo hàng mới. "
                    + "Chặn lô có phiếu khác tham chiếu, giữ chỗ, serial, catalog thủ công hoặc WMS chưa xử lý. "
                    + "GR-PO chỉ nhận khi nguồn PO đã sửa đúng hàng/lượng/đơn vị/tổng tiền. Không sửa ngược PO hoặc GL.")
    public ResponseEntity<?> replace(
            @Parameter(description = "Công ty/tenant", required = true) @RequestHeader("cid") Long cid,
            @RequestHeader(value = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String key,
            @RequestBody GrReplaceItemsRequest request) {
        try {
            if (request != null && request.getKey() == null) {
                request.setKey(key);
            }
            return ResponseUtils.handlerSuccess(service.replace(RequestContext.of(cid, uid), request));
        } catch (InventoryWorkspaceValidationException exception) {
            return InventoryMigrationResponses.invalidWorkspace(exception);
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
