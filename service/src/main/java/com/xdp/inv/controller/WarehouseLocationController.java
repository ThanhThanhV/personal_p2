package com.xdp.inv.controller;

import com.xdp.inv.service.WarehouseLocationService;
import com.xdp.inv.warehouse_location.dto.*;
import com.xdp.inv.warehouse_location.service.WarehouseLocationOptionsService;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import org.springframework.validation.annotation.Validated;
import io.swagger.v3.oas.annotations.responses.*;
import io.swagger.v3.oas.annotations.media.*;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Set;

@Slf4j
@RestController
@Validated
@RequestMapping("/warehouse-location")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "WarehouseLocationController", description = "Warehouse Location Controller")
@Deprecated(forRemoval = true)
public class WarehouseLocationController {

    final WarehouseLocationService service;
    final WarehouseLocationOptionsService optionsService;

    @PostMapping
    @Operation(deprecated = true, summary = "Create new warehouse location")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload DTO") @Valid @RequestBody WarehouseLocationDTO dto
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.create(RequestContext.of(cid, uid), dto));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}")
    @Operation(deprecated = true, summary = "Update existing warehouse location")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id,
            @Parameter(description = "Payload DTO") @Valid @RequestBody WarehouseLocationDTO dto
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.update(RequestContext.of(cid, uid), id, dto));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}/enable")
    @Operation(deprecated = true, summary = "Enable warehouse location")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> enable(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.enable(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(deprecated = true, summary = "Disable warehouse location")
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> disable(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.disable(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @Operation(deprecated = true, summary = "Get warehouse location by ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findById(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.findById(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("get-by-ids")
    @Operation(deprecated = true, summary = "Get map of warehouse locations by IDs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload IDs") @RequestBody Set<Long> ids
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getMapByIds(RequestContext.of(cid, uid), ids));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/warehouse/{warehouseCode}")
    @Operation(deprecated = true, summary = "Get list of locations in a warehouse")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getListBy(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Warehouse Code") @PathVariable("warehouseCode") String warehouseCode,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getListBy(RequestContext.of(cid, uid), warehouseCode, search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/warehouse/{warehouseCode}/search")
    @Operation(deprecated = true, summary = "Search locations in a warehouse with paging")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getPageByWarehouse(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Warehouse ID") @PathVariable("warehouseCode") String warehouseCode,
            @Parameter(description = "Param Keyword") @RequestParam(name = "keyword", defaultValue = "#") String keyword,
            @Parameter(description = "Param Status") @RequestParam(name = "status", defaultValue = "-1") Integer status,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getPageByWarehouse(RequestContext.of(cid, uid), warehouseCode, keyword, status, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/children")
    @Operation(deprecated = true, summary = "Get child locations for lazy loading")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getChildren(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Warehouse Code (for root-level locations)") @RequestParam(name = "warehouseCode", required = false) String warehouseCode,
            @Parameter(description = "Parent location code") @RequestParam(name = "parentCode", required = false) String parentCode
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getChildren(RequestContext.of(cid, uid), warehouseCode, parentCode));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/resolve-hierarchy")
    @Operation(deprecated = true, summary = "Resolve warehouse and site hierarchy by location codes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> resolveHierarchy(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Location Codes") @RequestBody Set<String> locationCodes
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.resolveHierarchy(RequestContext.of(cid, uid), locationCodes));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search-tree")
    @Operation(deprecated = true, summary = "Search warehouse locations as a tree hierarchy")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchTree(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.searchTree(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/get-by-codes")
    @Operation(deprecated = true, summary = "Get warehouse locations by codes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Codes") @RequestBody Set<String> codes
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getByCodes(RequestContext.of(cid, uid), codes));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/options/{level}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Operation(deprecated = true, summary = "Chọn nhiều khu vực, kệ hoặc hàng vị trí",
            description = "ZONE: truyền warehouseIds/Codes; RACK: truyền zoneIds/Codes; CELL (hoặc ROW): truyền rackIds/Codes. "
                    + "Có thể kết hợp nhà máy/kho/khu/kệ; rỗng không lọc. Dữ liệu cùng công ty, phân trang từ 0.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Trang danh mục gồm content, page, pageSize và total",
                    content = @Content(schema = @Schema(implementation = com.xdp.lib.dto.PageResponse.class))),
            @ApiResponse(responseCode = "400", description = "Cấp vị trí hoặc phân trang không hợp lệ")
    })
    public ResponseEntity<?> locationOptions(
            @Parameter(description = "ID công ty", required = true) @RequestHeader("cid") Long companyId,
            @Parameter(description = "Người thực hiện") @RequestHeader(name = "uid", defaultValue = "system") String requester,
            @Parameter(description = "ZONE=khu vực, RACK=kệ, CELL=ô/hàng vị trí; ROW cùng cấp")
            @PathVariable("level") WarehouseLocationLevel level,
            @RequestParam(name = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(name = "size", defaultValue = "50") @Min(1) @Max(500) int size,
            @Valid @RequestBody WarehouseLocationOptionsRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(optionsService.locationOptions(
                    RequestContext.of(companyId, requester), level, request, page, size));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

}
