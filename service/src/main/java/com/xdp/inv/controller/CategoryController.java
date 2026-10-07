package com.xdp.inv.controller;

import com.xdp.inv.dto.request.CategoryRequest;
import com.xdp.inv.dto.request.CategoryTreeRequest;
import com.xdp.inv.model.Category;
import com.xdp.inv.service.CategoryService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/category")
@RequiredArgsConstructor
public class CategoryController {

    @Autowired
    private CategoryService categoryService;

    @PostMapping
    @Operation(summary = "Create new category")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody CategoryRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.create(RequestContext.of(cid, uid), request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/import/{type}")
    @Operation(summary = "Create new category")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> importData(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("type") String type,
            @RequestParam(value = "force", defaultValue = "0") boolean forceUpdate,
            @Valid @RequestBody List<CategoryRequest> requests
    ) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.importList(RequestContext.of(cid, uid), forceUpdate, type, requests));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update existing category")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable Long id,
            @Valid @RequestBody CategoryRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.update(RequestContext.of(cid, uid), id, request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}/enable")
    @Operation(summary = "Enable category")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> enable(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.enable(RequestContext.of(cid, uid), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Disable category")
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> disable(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.disable(RequestContext.of(cid, uid), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get category by ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findById(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.findById(RequestContext.of(cid, uid), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("get-by-ids")
    @Operation(summary = "Get Categories by IDs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload IDs") @RequestBody Set<Long> ids
    ) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.getByIds(RequestContext.of(cid, uid), ids));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("get-by-codes")
    @Operation(summary = "Get Categories by Codes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Codes") @RequestBody Set<String> codes
    ) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.getByCodes(RequestContext.of(cid, uid), codes));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("get-by-composite-keys")
    @Operation(summary = "Get Categories by Composite Keys (code:type)")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByCompositeKeys(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Composite Keys") @RequestBody Set<String> compositeKeys
    ) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.getByCompositeKeys(RequestContext.of(cid, uid), compositeKeys));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/type/{type}")
    @Operation(summary = "Get all category by type with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getConfigsByType(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Type") @PathVariable String type,
            @Parameter(description = "Param Keyword") @RequestParam(value = "keyword", defaultValue = "#") String keyword,
            @Parameter(description = "Param Status") @RequestParam(name = "status", defaultValue = "-1") Integer status,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.findByType(RequestContext.of(cid, uid), type, keyword, status, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/list/type/{type}")
    @Operation(summary = "Get all category by type with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByType(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Type") @PathVariable String type,
            @Parameter(description = "Param Status") @RequestParam(name = "status", defaultValue = "-1") Integer status
    ) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.getByType(RequestContext.of(cid, uid), type, status));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/tree/{type}")
    @Operation(summary = "Lấy danh sách phẳng danh mục theo loại để dựng cây, không phân trang",
            description = "Trả đầy đủ trường Category, gồm parentId, dưới dạng danh sách phẳng. Không có keyword: lấy toàn bộ type. Có keyword: tìm theo mã hoặc tên, không phân biệt hoa thường; lấy nút khớp và toàn bộ tổ tiên. status mặc định -1 (mọi trạng thái); tổ tiên vẫn được giữ dù khác status.")
    @ApiResponse(responseCode = "200", description = "Danh sách phẳng các danh mục trong trường data của phản hồi",
            content = @Content(array = @ArraySchema(schema = @Schema(implementation = Category.class))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getTreeByType(
            @Parameter(description = "ID công ty") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "ID người dùng") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Loại danh mục cần dựng cây, ví dụ goods-group") @PathVariable String type,
            @Parameter(description = "Bộ lọc cây; bỏ body hoặc gửi {} để lấy toàn bộ danh mục của loại này")
            @Valid @RequestBody(required = false) CategoryTreeRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    categoryService.getTreeByType(RequestContext.of(cid, uid), type,
                            request == null ? null : request.getKeyword(),
                            request == null ? null : request.getStatus()));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/list/search/{type}")
    @Operation(summary = "Get all category by type with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchByType(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Type") @PathVariable String type,
            @Parameter(description = "Param Status") @RequestBody Map<String, Object> search,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.searchByType(RequestContext.of(cid, uid), type, search, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping({"/search-by-codes-or-ids/{type}"})
    @Operation(
            summary = "Search categories by type and keyWord (codes) or ids with paging",
            description = "Tìm kiếm phân trang theo loại danh mục (vd: goods-group, unit...) theo mảng mã danh mục (keyWord/codes) hoặc mảng IDs. Nhận thông qua payload RequestBody. Tự động loại bỏ các giá trị sentinel (-1L, #, null, <=0) nếu bị trộn lẫn."
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchByCodesOrIdsAndType(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Type (vd: goods-group, goods-type, ...)") @PathVariable("type") String type,
            @Parameter(description = "Payload Search (keyWord, ids)") @RequestBody(required = false) BasicSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.searchByCodesOrIdsAndType(RequestContext.of(cid, uid), type, search));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/list/search")
    @Operation(summary = "Get all category by type with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getList(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody BasicSearch searchRequest,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.getAll(RequestContext.of(cid, uid), searchRequest, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }


    // =============== Cache Management Endpoints ===============

    @PostMapping("/cache/by-ids")
    @Operation(summary = "Get BaseCategories by IDs with Redis cache")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getCategoriesByIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody Set<Long> categoryIds
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    categoryService.getByIds(RequestContext.of(cid, uid), categoryIds)
            );
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/cache/{id}")
    @Operation(summary = "Get BaseCategory by ID with Redis cache")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getCategoryById(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    categoryService.getById(RequestContext.of(cid, uid), id)
            );
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }


    @DeleteMapping("/cache/clear")
    @Operation(summary = "Clear category cache for company")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> clearCache(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            categoryService.clearCache(RequestContext.of(cid, uid));
            return ResponseUtils.handlerSuccess("Cache cleared successfully");
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/by-level/{type}")
    @Operation(summary = "Get BaseCategory by ID with Redis cache")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByLevel(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Type") @PathVariable String type,
            @Parameter(description = "Param Level") @RequestParam(value = "level", defaultValue = "3") Integer level
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    categoryService.getByLevel(RequestContext.of(cid, uid), type, level)
            );
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/list")
    public ResponseEntity<?> getList(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestParam(name = "status", defaultValue = "-1") Integer status) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.getList(RequestContext.of(companyId, requester), status));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }


}
