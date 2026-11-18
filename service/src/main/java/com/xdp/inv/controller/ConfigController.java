package com.xdp.inv.controller;

import com.xdp.inv.dto.request.StockLimitConfigRequest;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/config")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "ConfigController", description = "Config Controller")
public class ConfigController {

    @Autowired
    private ConfigService configService;

    @GetMapping("/stock-limit")
    @Operation(summary = "Lấy cấu hình chế độ kiểm soát tồn kho Min/Max của doanh nghiệp",
            description = "Trả về chế độ kiểm soát hiện tại: WARN (mặc định - cho phép lưu kèm cảnh báo vi phạm) hoặc BLOCK (chặn nghiêm ngặt khi vi phạm).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Thành công - Trả về map chứa field 'mode'")
    })
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> stockLimit(
            @Parameter(description = "Id của doanh nghiệp (Tenant)", required = true) @RequestHeader("cid") Long cid,
            @Parameter(description = "Mã tài khoản người dùng thực hiện") @RequestHeader(value = "uid", defaultValue = "system") String uid) {
        try {
            return ResponseUtils.handlerSuccess(Map.of("mode", configService.stockLimitMode(RequestContext.of(cid, uid))));
        } catch (Exception error) {
            return ResponseUtils.handlerException(error);
        }
    }

    @PutMapping("/stock-limit")
    @Operation(summary = "Cập nhật cấu hình chế độ kiểm soát tồn kho Min/Max của doanh nghiệp",
            description = "Thiết lập chế độ kiểm soát cho doanh nghiệp: WARN (cảnh báo) hoặc BLOCK (chặn giao dịch khi vi phạm ngưỡng).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Thành công - Trả về map chứa mode sau khi cập nhật"),
            @ApiResponse(responseCode = "400", description = "Dữ liệu cấu hình không hợp lệ")
    })
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> stockLimit(
            @Parameter(description = "Id của doanh nghiệp (Tenant)", required = true) @RequestHeader("cid") Long cid,
            @Parameter(description = "Mã tài khoản người dùng thực hiện") @RequestHeader(value = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody StockLimitConfigRequest request) {
        try {
            return ResponseUtils.handlerSuccess(Map.of("mode",
                    configService.saveStockLimitMode(RequestContext.of(cid, uid), request.mode())));
        } catch (Exception error) {
            return ResponseUtils.handlerException(error);
        }
    }

    @GetMapping("is-company")
    @Operation(summary = "Check Config IsCompany")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> isCompany(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(configService.isCompany(RequestContext.of(cid, uid)));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

}