package com.xdp.inv.controller;

import com.xdp.inv.dto.request.ItemMaterialSaveRequest;
import com.xdp.inv.service.ItemMaterialService;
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

@RestController
@RequestMapping("/item-material")
@RequiredArgsConstructor
@Tag(name = "Item Material", description = "Quản lý định mức nguyên vật liệu theo hàng hóa")
public class ItemMaterialController {

    private final ItemMaterialService service;

    /**
     * Bảng chính. Phân trang trực tiếp trên item_material, group sẵn theo hàng hóa (itemId).
     */
    @GetMapping("/search")
    @Operation(summary = "Danh sách hàng hóa có định mức nguyên vật liệu")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(service.search(RequestContext.of(cid, uid), pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Danh sách nguyên vật liệu hiện tại của 1 hàng hóa.
     */
    @GetMapping("/by-item/{itemId}")
    @Operation(summary = "Danh sách nguyên vật liệu của 1 hàng hóa")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> byItem(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable Long itemId) {
        try {
            return ResponseUtils.handlerSuccess(service.byItem(RequestContext.of(cid, uid), itemId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * FE gọi 1 lần khi bấm Lưu với toàn bộ danh sách nguyên vật liệu đang có trong bảng.
     * BE tính diff: INSERT mới, UPDATE số lượng/tỷ lệ, soft-delete (status = 0) dòng bị bỏ - trong 1 transaction.
     */
    @PostMapping("/save-by-item/{itemId}")
    @Operation(summary = "Lưu danh sách nguyên vật liệu của 1 hàng hóa")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> saveByItem(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable Long itemId,
            @Valid @RequestBody ItemMaterialSaveRequest request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.saveByItem(RequestContext.of(cid, uid), itemId, request.getMaterials()));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
