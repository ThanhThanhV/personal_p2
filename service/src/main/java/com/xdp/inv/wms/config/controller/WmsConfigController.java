package com.xdp.inv.wms.config.controller;

import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/wms/config")
@RequiredArgsConstructor
@Tag(
        name = "WmsConfigController",
        description = "Quản lý profile cấu hình WMS theo tenant và khoảng thời gian hiệu lực"
)
public class WmsConfigController {

    private final WmsConfigService wmsConfigService;

    @GetMapping
    @Operation(
            summary = "Lấy cấu hình WMS đang có hiệu lực",
            description = """
                    Trả profile được áp dụng tại thời điểm request của tenant trong header cid.
                    Dùng để khởi tạo màn hình cấu hình hoặc để client biết luồng Request, Allocation,
                    Put-away và Picking hiện hành. Không dùng endpoint này để truy vết toàn bộ lịch sử
                    profile; lịch sử nằm tại GET /wms/config/profiles.
                    """
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getWmsConfig(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsConfigService.getWmsConfig(RequestContext.of(cid, uid)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/profiles")
    @Operation(
            summary = "Lấy danh sách profile cấu hình WMS",
            description = """
                    Trả các profile đã lưu cùng version, effectiveFrom và effectiveTo để màn hình quản
                    trị trình bày lịch sử/cấu hình tương lai. effectiveTo=null nghĩa là profile không
                    có ngày kết thúc. Các profile được sắp theo effectiveFrom.
                    """
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getWmsConfigProfiles(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    wmsConfigService.getWmsConfigProfiles(RequestContext.of(cid, uid))
            );
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping
    @Operation(
            summary = "Tạo hoặc cập nhật profile cấu hình WMS",
            description = """
                    Backend lấy tenant từ cid, chuẩn hóa các enum và kiểm tra khoảng hiệu lực không
                    chồng lấn. Nếu version đã tồn tại thì cập nhật profile đó; nếu chưa có thì tạo mới.
                    version và effectiveFrom phải được truyền cùng nhau. Thay đổi profile không làm đổi
                    snapshot của yêu cầu/chứng từ đã bắt đầu chạy.
                    """
    )
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> saveWmsConfig(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody TenantWmsConfig config
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsConfigService.saveWmsConfig(RequestContext.of(cid, uid), config));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/disable")
    @Operation(
            summary = "Tắt WMS cho tenant",
            description = """
                    Chỉ nhận tenant từ header cid, không cần request body. Nếu tenant chưa có cấu hình
                    thì backend tạo một profile tắt mặc định; nếu đã có thì tắt cả ba tầng Request,
                    Allocation và Warehouse Logistics trên toàn bộ profile đang hoạt động. Có thể gọi
                    lặp lại an toàn và không làm thay đổi snapshot của chứng từ đã bắt đầu chạy.
                    """
    )
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> disableWms(
            @RequestHeader(name = "cid") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    wmsConfigService.disableWms(RequestContext.of(cid, uid))
            );
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
