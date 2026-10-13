package com.xdp.inv.controller;

import com.xdp.inv.dto.CfgQrTemplateDTO;
import com.xdp.inv.service.CfgQrTemplateService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/qr-template")
@RequiredArgsConstructor
@Tag(name = "QR Template Configuration", description = "Quản lý cấu hình mẫu QR Code và In Tem")
public class CfgQrTemplateController {

    private final CfgQrTemplateService service;

    @GetMapping("/available-fields")
    @Operation(summary = "Lấy danh sách trường thông tin khả dụng theo loại nghiệp vụ")
    public ResponseEntity<?> getAvailableFields(
            @RequestParam(name = "businessType", defaultValue = "ITEM") String businessType
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getAvailableFields(businessType));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/default")
    @Operation(summary = "Lấy cấu hình mẫu mặc định theo loại nghiệp vụ")
    public ResponseEntity<?> getDefaultTemplate(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(name = "businessType", defaultValue = "ITEM") String businessType
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getDefaultTemplate(RequestContext.of(cid, uid), businessType));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/list")
    @Operation(summary = "Lấy toàn bộ danh sách cấu hình mẫu của công ty")
    public ResponseEntity<?> listTemplates(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(name = "status", required = false) Integer status
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.listTemplates(RequestContext.of(cid, uid), status));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/search")
    @Operation(summary = "Tìm kiếm phân trang danh sách cấu hình mẫu")
    public ResponseEntity<?> searchTemplates(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(name = "businessType", required = false) String businessType,
            @RequestParam(name = "keyword", required = false) String keyword,
            @RequestParam(name = "status", required = false) Integer status,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.searchTemplates(RequestContext.of(cid, uid), businessType, keyword, status, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Lấy chi tiết cấu hình mẫu theo ID")
    public ResponseEntity<?> getById(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getById(RequestContext.of(cid, uid), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping
    @Operation(summary = "Tạo mới cấu hình mẫu QR")
    public ResponseEntity<?> create(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody CfgQrTemplateDTO request
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.create(RequestContext.of(cid, uid), request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Cập nhật cấu hình mẫu QR")
    public ResponseEntity<?> update(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id,
            @RequestBody CfgQrTemplateDTO request
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.update(RequestContext.of(cid, uid), id, request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Xóa cấu hình mẫu QR")
    public ResponseEntity<?> delete(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            service.delete(RequestContext.of(cid, uid), id);
            return ResponseUtils.handlerSuccess(true);
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/{id}/set-default")
    @Operation(summary = "Đặt cấu hình này làm mặc định cho nhóm nghiệp vụ")
    public ResponseEntity<?> setDefault(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.setDefault(RequestContext.of(cid, uid), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }
}
