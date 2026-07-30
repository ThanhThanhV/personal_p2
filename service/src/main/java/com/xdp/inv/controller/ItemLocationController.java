package com.xdp.inv.controller;

import com.xdp.inv.dto.response.ItemLocationHistoryViewDTO;
import com.xdp.inv.dto.response.ItemLocationViewDTO;
import com.xdp.inv.dto.search.ItemLocationHistorySearch;
import com.xdp.inv.dto.search.ItemLocationSearch;
import com.xdp.inv.service.ItemLocationService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/item-location")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Tag(name = "ItemLocationController", description = "Tra cứu tồn hiện tại và sổ chi tiết biến động tồn theo vị trí")
public class ItemLocationController {

    ItemLocationService service;

    @PostMapping("/search")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Tra cứu tồn kho hiện tại theo vị trí",
            description = "Trả một dòng cho mỗi tổ hợp site/kho/vị trí/vật tư/lô. Mã và tên master được join trực tiếp trong DB, không resolve qua cache.",
            responses = @ApiResponse(responseCode = "200", description = "Trang tồn theo vị trí",
                    content = @Content(schema = @Schema(implementation = ItemLocationViewDTO.class)))
    )
    public ResponseEntity<?> search(
            @Parameter(description = "ID công ty/tenant") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "ID người dùng") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody(required = false) ItemLocationSearch search,
            @Parameter(description = "Phân trang; mặc định page=0,size=20. Dữ liệu mặc định mới cập nhật trước.") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.search(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Xem chi tiết một dòng tồn vị trí", description = "Dùng cho màn hình chi tiết trước khi mở sổ biến động.")
    public ResponseEntity<?> getById(
            @Parameter(description = "ID công ty/tenant") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "ID người dùng") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "ID item_location") @PathVariable Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getById(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/history/search")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Tra cứu sổ chi tiết biến động tồn theo vị trí",
            description = "Phục vụ truy vết nhập, cất, giữ, lấy, xuất và điều chuyển. Kết quả có số lượng có dấu cùng số dư onHand/allocated/available sau từng biến động.",
            responses = @ApiResponse(responseCode = "200", description = "Trang lịch sử biến động",
                    content = @Content(schema = @Schema(implementation = ItemLocationHistoryViewDTO.class)))
    )
    public ResponseEntity<?> searchHistory(
            @Parameter(description = "ID công ty/tenant") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "ID người dùng") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody(required = false) ItemLocationHistorySearch search,
            @Parameter(description = "Phân trang; mặc định page=0,size=20. Dữ liệu mặc định theo transDate mới nhất.") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.searchHistory(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/history/{historyId}")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Xem chi tiết một biến động vị trí", description = "Trả cả chứng từ kho, dòng giao dịch, lô và dữ liệu master liên quan.")
    public ResponseEntity<?> getHistoryById(
            @Parameter(description = "ID công ty/tenant") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "ID người dùng") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "ID item_location_history") @PathVariable Long historyId
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getHistoryById(RequestContext.of(cid, uid), historyId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}/histories")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Mở sổ biến động từ một dòng tồn vị trí", description = "API drill-down cho nút Xem lịch sử trên màn hình tồn theo vị trí.")
    public ResponseEntity<?> getHistories(
            @Parameter(description = "ID công ty/tenant") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "ID người dùng") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "ID item_location") @PathVariable Long id,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getHistories(RequestContext.of(cid, uid), id, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
