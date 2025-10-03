package com.xdp.inv.controller;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.CategoryRequest;
import com.xdp.inv.dto.search.BasicSearch;
import com.xdp.inv.service.CategoryService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import io.dapr.client.DaprClient;
import io.dapr.client.DaprClientBuilder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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

    private final DaprClient daprClient = new DaprClientBuilder().build();


    @Autowired
    private CategoryService categoryService;


    @PostMapping("/test")
    @Operation(summary = "Create new category")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> test(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @Valid @RequestBody Map<String,Object> request) {
        try {
            String dapr =request.get("dapr").toString();
            String topic= request.get("topic").toString();
            Map<String,Object> payload=(Map)request.get("payload");
            daprClient.publishEvent(dapr,topic,payload);
            System.out.println("send"+ topic+ " "+ payload );
            return ResponseUtils.handlerSuccess();
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }



    @PostMapping
    @Operation(summary = "Create new category")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @Valid @RequestBody CategoryRequest request) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.create(RequestContext.of(companyId, requester), request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/import/{type}")
    @Operation(summary = "Create new category")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> importData(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable("type") String type,
            @RequestParam(value = "force", defaultValue = "0") boolean forceUpdate,
            @Valid @RequestBody List<CategoryRequest> requests) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.importList(RequestContext.of(companyId, requester), forceUpdate, type, requests));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update existing category")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id,
            @Valid @RequestBody CategoryRequest request) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.update(RequestContext.of(companyId, requester), id, request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}/enable")
    @Operation(summary = "Enable category")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> enable(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.enable(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Disable category")
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> disable(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.disable(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get category by ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findById(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.findById(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/type/{type}")
    @Operation(summary = "Get all category by type with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getConfigsByType(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @Parameter(description = "Path Variable Type") @PathVariable String type,
            @Parameter(description = "Param Keyword") @RequestParam(value = "keyword", defaultValue = "#") String keyword,
            @Parameter(description = "Param Status") @RequestParam(name = "status", defaultValue = "-1") Integer status,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.findByType(RequestContext.of(companyId, requester), type, keyword, status, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/list/search")
    @Operation(summary = "Get all category by type with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getList(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody BasicSearch searchRequest,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(categoryService.getAll(RequestContext.of(companyId, requester), searchRequest, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    // =============== Cache Management Endpoints ===============

    @PostMapping("/cache/by-ids")
    @Operation(summary = "Get BaseCategories by IDs with Redis cache")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getCategoriesByIds(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody Set<Long> categoryIds) {
        try {
            return ResponseUtils.handlerSuccess(
                    categoryService.getCategoriesByIds(RequestContext.of(companyId, requester), categoryIds)
            );
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/cache/{id}")
    @Operation(summary = "Get BaseCategory by ID with Redis cache")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getCategoryById(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(
                    categoryService.getCategoryById(RequestContext.of(companyId, requester), id)
            );
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/cache/warm-up")
    @Operation(summary = "Warm up category cache")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> warmUpCache(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody Set<Long> categoryIds) {
        try {
            categoryService.warmUpCache(RequestContext.of(companyId, requester), categoryIds);
            return ResponseUtils.handlerSuccess("Cache warmed up successfully");
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @DeleteMapping("/cache/clear")
    @Operation(summary = "Clear category cache for company")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> clearCache(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester) {
        try {
            categoryService.clearCache(RequestContext.of(companyId, requester));
            return ResponseUtils.handlerSuccess("Cache cleared successfully");
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/cache/stats")
    @Operation(summary = "Get category cache statistics")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getCacheStats(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester) {
        try {
            return ResponseUtils.handlerSuccess(
                    categoryService.getCacheStats(RequestContext.of(companyId, requester))
            );
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }


}