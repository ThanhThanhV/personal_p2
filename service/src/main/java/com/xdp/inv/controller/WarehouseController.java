package com.xdp.inv.controller;

import com.xdp.inv.dto.search.WarehouseSearch;
import com.xdp.inv.service.WarehouseService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseReferenceDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.dto.search.WarehouseReferenceSearch;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.vertx.core.json.JsonObject;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@RestController
@RequestMapping("/warehouse")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "Kho", description = "Quản lý và tra cứu kho")
@Deprecated(forRemoval = true)
public class WarehouseController {

    final WarehouseService warehouseService;

    @PostMapping
    @Operation(deprecated = true, summary = "Create new warehouse")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload DTO") @Valid @RequestBody WarehouseDTO dto
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.create(RequestContext.of(cid, uid), dto));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}")
    @Operation(deprecated = true, summary = "Update existing warehouse")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id,
            @Parameter(description = "Payload DTO") @Valid @RequestBody WarehouseDTO dto
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.update(RequestContext.of(cid, uid), id, dto));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}/enable")
    @Operation(deprecated = true, summary = "Enable warehouse")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> enable(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.enable(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(deprecated = true, summary = "Disable warehouse")
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> disable(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.disable(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @Operation(deprecated = true, summary = "Get warehouse by ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findById(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.findById(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("get-by-ids")
    @Operation(deprecated = true, summary = "Get item by IDs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload IDs") @RequestBody Set<Long> ids
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.getListByIds(RequestContext.of(cid, uid), ids));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("get-by-codes")
    @Operation(deprecated = true, summary = "Get item by Codes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Codes") @RequestBody Set<String> codes
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.getByCodes(RequestContext.of(cid, uid), codes));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("find-by-codes")
    @Operation(deprecated = true, summary = "Find warehouse by Codes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Codes") @RequestBody Set<String> codes
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.findByCodes(RequestContext.of(cid, uid), codes));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @Deprecated(forRemoval = true)
    @PostMapping("find-map-by-codes")
    @Operation(deprecated = true, summary = "Find map warehouse by Codes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findMapByCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Codes") @RequestBody Set<String> codes
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.loadMdWarehousesByCodes(RequestContext.of(cid, uid), codes));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("find-by-ids")
    @Operation(deprecated = true, summary = "Find warehouse by IDs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload IDs") @RequestBody Set<Long> ids
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.findDTOByIds(RequestContext.of(cid, uid), ids));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @Deprecated(forRemoval = true)
    @PostMapping("find-map-by-ids")
    @Operation(deprecated = true, summary = "Find map warehouse by IDs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findMapByIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload IDs") @RequestBody Set<Long> ids
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.loadMdWarehousesByIds(RequestContext.of(cid, uid), ids));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("get-by-site-ids")
    @Operation(deprecated = true, summary = "Get item by SiteIds")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getBySiteIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload SiteIds") @RequestBody Set<Long> siteIds
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.getBySiteIds(RequestContext.of(cid, uid), siteIds));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/site/{siteCode}")
    @Operation(deprecated = true, summary = "Get all warehouses by site ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findBySiteCode(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable SiteCode") @PathVariable String siteCode,
            @Parameter(description = "Param Status") @RequestParam(name = "status", defaultValue = "-1") Integer status
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.findBySiteCode(RequestContext.of(cid, uid), siteCode, status));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/site/list")
    @Operation(deprecated = true, summary = "Get all warehouses by site ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findBySiteIdIn(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable SiteID") @RequestBody List<Long> siteId,
            @Parameter(description = "Param Status") @RequestParam(name = "status", defaultValue = "-1") Integer status
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.findBySiteIdIn(RequestContext.of(cid, uid), siteId, status));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/site/{siteCode}/search")
    @Operation(deprecated = true, summary = "Get all warehouses by site ID with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getAllBySiteId(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable SiteCode") @PathVariable String siteCode,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.searchBySiteCode(RequestContext.of(cid, uid), siteCode, search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping({"/search/by-codes-or-ids"})
    @Operation(deprecated = true,
            summary = "Search warehouses by keyWord (codes) or ids with paging",
            description = "Tìm kiếm phân trang theo mảng mã kho (keyWord/codes) hoặc mảng IDs. Nhận thông qua payload RequestBody. Tự động loại bỏ các giá trị sentinel (-1L, #, null, <=0) nếu bị trộn lẫn."
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchByCodesOrIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search (keyWord, ids)") @RequestBody(required = false) BasicSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.searchByCodesOrIds(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list/search")
    @Operation(deprecated = true, summary = "Get all warehouses with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getList(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody WarehouseSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.searchBySiteCode(RequestContext.of(cid, uid), search.getSiteCode(), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list-by")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getListBy(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody WarehouseSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.getListBy(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/all/warehouse")
    @Operation(deprecated = true, summary = "Get warehouses by type")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getAllWarehouse(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.getAllWarehouse(RequestContext.of(cid, uid)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/all")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getAll(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody WarehouseSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.getAll(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search-by-role")
    @Operation(deprecated = true, summary = "Search warehouses by site codes or IDs with role-based permission filter (paging)")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchBySiteCodesWithRole(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody WarehouseSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.searchBySiteCodesWithRole(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/by-user")
    @Operation(deprecated = true, summary = "Get warehouses belonging to sites where current user is admin or member")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getWarehouseByUser(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.getWarehouseByUser(RequestContext.of(cid, uid)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping({"/by-site-codes-with-role", "/by-sites-with-role"})
    @Operation(deprecated = true, summary = "Get warehouses by site codes or IDs with permission filtering (admin/member + READ_GROUP/READ_ONLY)")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getWarehouseBySiteCodesWithRole(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Site codes or IDs") @RequestBody WarehouseSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.getWarehouseBySiteCodesWithRole(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list-by-sites-and-locations")
    @Operation(deprecated = true, summary = "Danh sách kho theo site và ID hoặc mã vị trí",
            description = "Yêu cầu siteIds và ít nhất một trong locationIds hoặc locationCodes. Trả về danh sách gồm ID, mã, tên của site, kho và vị trí. isPermission mặc định false; khi true áp dụng quyền site của người dùng.")
    @ApiResponse(responseCode = "200", description = "Danh sách kho kèm ID, mã, tên site và vị trí trong trường data của phản hồi",
            content = @Content(array = @ArraySchema(schema = @Schema(implementation = WarehouseReferenceDTO.class))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> listBySitesAndLocations(
            @Parameter(description = "ID công ty") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "ID người dùng") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Bộ lọc danh sách kho")
            @Valid @RequestBody WarehouseReferenceSearch request
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    warehouseService.listBySitesAndLocations(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list-by-locations")
    @Operation(deprecated = true, summary = "Danh sách kho theo ID hoặc mã vị trí",
            description = "Yêu cầu ít nhất một trong locationIds hoặc locationCodes. Trả về danh sách gồm ID, mã, tên của site, kho và vị trí. isPermission mặc định false; khi true áp dụng quyền site của người dùng.")
    @ApiResponse(responseCode = "200", description = "Danh sách kho kèm ID, mã, tên site và vị trí trong trường data của phản hồi",
            content = @Content(array = @ArraySchema(schema = @Schema(implementation = WarehouseReferenceDTO.class))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> listByLocations(
            @Parameter(description = "ID công ty") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "ID người dùng") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Bộ lọc danh sách kho")
            @Valid @RequestBody WarehouseReferenceSearch request
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    warehouseService.listByLocations(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/test-cache")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> testCache(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Request Payload") @RequestBody Map<String, Object> payload
    ) {
        try {
            JsonObject search = new JsonObject(payload);
            List<String> codes = (List<String>) search.getJsonArray("codes").getList();
            Map<String, WarehouseDTO> warehouseDTOMap = warehouseService.getMapByCodes(RequestContext.of(cid, uid), new HashSet<>(codes));
            return ResponseUtils.handlerSuccess(warehouseDTOMap);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/tree")
    @Operation(deprecated = true, summary = "Get full warehouse and location tree structure grouped by site")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getWarehouseTree(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody WarehouseSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.getWarehouseTree(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
