package com.xdp.inv.controller;

import com.xdp.inv.dto.request.ItemPackagingRequest;
import com.xdp.inv.dto.request.ItemPackagingImportRequest;
import com.xdp.inv.dto.request.PackagingBarcodeRequest;
import com.xdp.inv.dto.search.ItemPackagingSearch;
import com.xdp.inv.service.ItemPackagingService;
import com.xdp.inv.service.ItemPackagingImportService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Set;

/** REST API quản trị quy cách và nhận diện product barcode trong WMS. */
@RestController
@RequestMapping("/item-packaging")
@RequiredArgsConstructor
@Tag(name = "Item Packaging", description = "Quản lý quy cách đóng gói và resolve barcode")
@Deprecated(forRemoval = true)
public class ItemPackagingController {
    private final ItemPackagingService service;
    private final ItemPackagingImportService importService;

    @PostMapping
    @Operation(deprecated = true, summary = "Tạo quy cách đóng gói")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody ItemPackagingRequest request) {
        try {
            return ResponseUtils.handlerSuccess(service.create(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}")
    @Operation(deprecated = true, summary = "Cập nhật quy cách đóng gói")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable Long id,
            @Valid @RequestBody ItemPackagingRequest request) {
        try {
            return ResponseUtils.handlerSuccess(service.update(RequestContext.of(cid, uid), id, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}/status/{status}")
    @Operation(deprecated = true, summary = "Bật hoặc tắt quy cách đóng gói")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> changeStatus(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable Long id, @PathVariable Integer status) {
        try {
            return ResponseUtils.handlerSuccess(service.changeStatus(RequestContext.of(cid, uid), id, status));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @Operation(deprecated = true, summary = "Lấy quy cách theo ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findById(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(service.findById(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/get-by-ids")
    @Operation(deprecated = true, summary = "Lấy các quy cách theo danh sách ID cho cache client")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByIds(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody Set<Long> ids
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.getByIds(RequestContext.of(cid, uid), ids)
            );
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/find-active-by-barcodes")
    @Operation(deprecated = true, summary = "Lấy các quy cách hoạt động theo barcode cho cache client")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findActiveByBarcodes(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody Set<String> barcodes
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.findActiveByBarcodes(RequestContext.of(cid, uid), barcodes)
            );
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/item/{itemCode}")
    @Operation(deprecated = true, summary = "Lấy các quy cách đang hoạt động của item")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByItem(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable String itemCode) {
        try {
            return ResponseUtils.handlerSuccess(service.findActiveByItem(RequestContext.of(cid, uid), itemCode));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search")
    @Operation(deprecated = true, summary = "Tìm kiếm quy cách đóng gói")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody ItemPackagingSearch search, Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(service.search(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/resolve-barcode")
    @Operation(deprecated = true, summary = "Resolve barcode và quy đổi về đơn vị cơ sở")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> resolveBarcode(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody PackagingBarcodeRequest request) {
        try {
            return ResponseUtils.handlerSuccess(service.resolveBarcode(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/import")
    @Operation(deprecated = true, summary = "Import nhiều quy cách đóng gói",
            description = "Hỗ trợ CREATE_ONLY, UPDATE_ONLY, UPSERT, dryRun và atomic/partial")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> importData(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody ItemPackagingImportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(importService.importData(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
