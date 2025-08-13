package com.xdp.inv.controller;

import com.xdp.inv.dto.RequestContext;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.inv.dto.request.WarehouseRequest;
import com.xdp.inv.service.WarehouseService;
import com.xdp.inv.utils.TaskPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/warehouse")
@RequiredArgsConstructor
public class WarehouseController {

    @Autowired
    private WarehouseService warehouseService;

    @PostMapping
    @Operation(summary = "Create new warehouse")
    @ActionMapping(action = TaskPermission.CREATE)
    public ResponseEntity<?> create(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @Valid @RequestBody WarehouseRequest request) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.create(RequestContext.of(companyId, requester), request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update existing warehouse")
    @ActionMapping(action = TaskPermission.UPDATE)
    public ResponseEntity<?> update(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id,
            @Valid @RequestBody WarehouseRequest request) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.update(RequestContext.of(companyId, requester), id, request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}/enable")
    @Operation(summary = "Enable warehouse")
    @ActionMapping(action = TaskPermission.UPDATE)
    public ResponseEntity<?> enable(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.enable(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Disable warehouse")
    @ActionMapping(action = TaskPermission.DELETE)
    public ResponseEntity<?> disable(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.disable(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get warehouse by ID")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> findById(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.findById(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/site/{siteId}")
    @Operation(summary = "Get all warehouses by site ID")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> findBySiteId(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.findBySiteId(RequestContext.of(companyId, requester), siteId));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/site/{siteId}/search")
    @Operation(summary = "Get all warehouses by site ID with paging and status filter")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> getAllBySiteId(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId,
            @Parameter(description = "Param Keyword") @RequestParam(value = "keyword", defaultValue = "#") String keyword,
            @Parameter(description = "Param Status") @RequestParam(name = "status", defaultValue = "-1") Integer status,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.getAllBySiteId(RequestContext.of(companyId, requester), siteId, keyword, status, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/list/search")
    @Operation(summary = "Get all warehouses with paging and status filter")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> getList(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @Parameter(description = "Param Keyword") @RequestParam(value = "keyword", defaultValue = "#") String keyword,
            @Parameter(description = "Param Status") @RequestParam(name = "status", defaultValue = "-1") Integer status,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.getAll(RequestContext.of(companyId, requester), keyword, status, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/{id}/children")
    @Operation(summary = "Get direct children of a warehouse")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> getChildren(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.findChildren(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/roots")
    @Operation(summary = "Get all root warehouses (warehouses without parent)")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> getRootWarehouses(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.findRootWarehouses(RequestContext.of(companyId, requester)));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/leaves")
    @Operation(summary = "Get all leaf warehouses (warehouses without children)")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> getLeafWarehouses(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.findLeafWarehouses(RequestContext.of(companyId, requester)));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/type/{type}")
    @Operation(summary = "Get warehouses by type")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> getByType(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable String type) {
        try {
            return ResponseUtils.handlerSuccess(warehouseService.findByType(RequestContext.of(companyId, requester), type));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }
//
//    @GetMapping("/path")
//    @Operation(summary = "Get warehouses by path prefix")
//    @ActionMapping(action = TaskPermission.VIEW)
//    public ResponseEntity<?> getByPath(
//            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
//            @RequestHeader("uid") String requester,
//            @Parameter(description = "Path prefix to search") @RequestParam String path) {
//        try {
//            return ResponseUtils.handlerSuccess(warehouseService.findByPath(RequestContext.of(companyId, requester), path));
//        } catch (Exception ex) {
//            return ResponseUtils.handlerException(ex);
//        }
//    }
//
//    @DeleteMapping("/{id}/with-children")
//    @Operation(summary = "Delete warehouse and all its children")
//    @ActionMapping(action = TaskPermission.DELETE)
//    public ResponseEntity<?> deleteWithChildren(
//            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
//            @RequestHeader("uid") String requester,
//            @PathVariable Long id) {
//        try {
//            warehouseService.deleteWithChildren(RequestContext.of(companyId, requester), id);
//            return ResponseUtils.handlerSuccess("Warehouse and its children deleted successfully");
//        } catch (Exception ex) {
//            return ResponseUtils.handlerException(ex);
//        }
//    }
}