package com.xdp.inv.controller;

import com.xdp.inv.service.backdate.BackdatedInventoryDispatcher;
import com.xdp.inv.service.backdate.BackdatedInventoryWorker;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import lombok.RequiredArgsConstructor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/inv-header/backdated-replay")
@Tag(name = "Tính lại lịch sử giao dịch lùi ngày")
public class BackdatedInventoryController {
    private final BackdatedInventoryWorker worker;
    private final BackdatedInventoryDispatcher dispatcher;

    @GetMapping
    @Operation(summary = "100 yêu cầu replay gần nhất của công ty", description = "INIT đang chờ, ERROR cần đối soát rồi retry, SUCCESS đã ghi dữ liệu. lastError giữ chẩn đoán lần lỗi gần nhất, result ghi các phiếu cần đồng bộ GL.")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> list(@RequestHeader("cid") Long companyId) {
        try {
            return ResponseUtils.handlerSuccess(worker.list(companyId));
        } catch (Exception failure) {
            return ResponseUtils.handlerException(failure);
        }
    }

    @PostMapping("/{id}/retry")
    @Operation(summary = "Xếp lại yêu cầu replay bị lỗi", description = "Chỉ ghi nhận hàng đợi rồi trả về, không chờ replay hoàn tất. Theo dõi state qua GET cùng đường dẫn; SUCCESS mới là đã commit. Bước ghi nhận giới hạn chờ khóa 1 giây; giữ trạng thái phê duyệt và phạm vi công ty.")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> retry(@RequestHeader("cid") Long companyId,
                                   @RequestHeader(value = "uid", defaultValue = "system") String requester,
                                   @PathVariable Long id) {
        try {
            worker.retry(RequestContext.of(companyId, requester), id);
            dispatcher.dispatch(companyId);
            return ResponseUtils.handlerSuccess();
        } catch (Exception failure) {
            return ResponseUtils.handlerException(failure);
        }
    }
}
