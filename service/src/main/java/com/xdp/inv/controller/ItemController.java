package com.xdp.inv.controller;

import com.xdp.inv.dto.request.ItemCostRequest;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.dto.search.CostItemSearch;
import com.xdp.scm_inv.sdk.dto.search.ItemSearch;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/item")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemController {

    final ItemService itemService;

    final ItemClient itemClient;

    @PostMapping
    @Operation(summary = "Create new item")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @Valid @RequestBody ItemRequest request) {
        try {
            return ResponseUtils.handlerSuccess(itemService.create(RequestContext.of(companyId, requester), request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update existing item")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id,
            @Valid @RequestBody ItemRequest request) {
        try {
            return ResponseUtils.handlerSuccess(itemService.update(RequestContext.of(companyId, requester), id, request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}/enable")
    @Operation(summary = "Enable item")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> enable(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemService.enable(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Disable item")
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> disable(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemService.disable(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get item by ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findById(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getById(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("get-by-ids")
    @Operation(summary = "Get item by IDs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload IDs") @RequestBody Set<Long> ids
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getByIds(RequestContext.of(cid, uid), ids));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/integrate/by/{code}")
    @Operation(summary = "Get item by Code")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByCode(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Code") @PathVariable String code
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getByCode(RequestContext.of(cid, uid), code));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("get-by-codes")
    @Operation(summary = "Get item by Codes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Codes") @RequestBody Set<String> codes
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getByCodes(RequestContext.of(cid, uid), codes));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("find-by-codes")
    @Operation(summary = "Find item by Codes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Codes") @RequestBody Set<String> codes
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.findByCodes(RequestContext.of(cid, uid), codes));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/gi/{id}")
    @Operation(summary = "Get item by ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findItemGoodsIssues(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemService.findItemGoodsIssues(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/get-with-info-exchanges")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getItemWithInfoExchanges(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody ItemSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getItemWithInfoExchanges(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody ItemSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.search(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list/search")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getList(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Filter") @RequestBody ItemSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.findSearch(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list/suggest")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getSuggest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getSuggest(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list/warehouse/suggest/{siteId}")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getWarehouseSuggest(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId,
            @RequestBody BasicSearch search,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getSiteSuggest(RequestContext.of(companyId, requester), siteId, search, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }


    @PostMapping("/all")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getAll(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getAll(RequestContext.of(cid, uid), search));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/list/suggest/{warehouseId}")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getSuggestWarehouse(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable("warehouseId") Long warehouseId,
            @RequestBody BasicSearch search,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(itemService.searchItemWarehouse(RequestContext.of(companyId, requester), warehouseId, search, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/search/suggest/{warehouseId}")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getSuggestWarehouseNoPage(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable("warehouseId") Long warehouseId,
            @RequestBody BasicSearch search) {
        try {
            return ResponseUtils.handlerSuccess(itemService.searchItemWarehouseNoPage(RequestContext.of(companyId, requester), warehouseId, search));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }


    @PostMapping("/cost/{warehouseId}")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getStatisticItem(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable("warehouseId") Long warehouseId,
            @RequestBody CostItemSearch search,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getItemStatistic(RequestContext.of(companyId, requester), warehouseId, search, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/cost/by-location/{locationId}")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getCostByLocation(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable LocationID") @PathVariable("locationId") Long locationId,
            @Parameter(description = "Payload Search") @RequestBody CostItemSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getCostByLocation(RequestContext.of(cid, uid), locationId, search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/import")
    @Operation(summary = "Import data from list", description = "Import data from list of DTOs using optimized code generation")
    public ResponseEntity<?> importFromList(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestParam(value = "update", defaultValue = "0") boolean update,
            @RequestParam(value = "autoCode", defaultValue = "0") boolean autoCode,
            @RequestBody List<ItemRequest> raws) {
        try {
            Map<String, Object> result = itemService.importItems(RequestContext.of(companyId, requester), update, autoCode, raws);
            return ResponseUtils.handlerSuccess(result);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/import/cost")
    @Operation(summary = "Import data from list", description = "Import data from list of DTOs using optimized code generation")
    public ResponseEntity<?> importStandardCost(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody List<ItemCostRequest> raws) {
        try {
            itemService.updateItemCost(RequestContext.of(companyId, requester), raws);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/test-cache")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> testCache(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Request Payload") @RequestBody ItemRequest request
    ) {
        try {
            if (ObjectUtils.isNotEmpty(request.getIds())) {
                List<ItemDTO> itemDTOs = itemClient.getByIds(RequestContext.of(cid, uid), request.getIds());
                return ResponseUtils.handlerSuccess(itemDTOs);
            }
            if (ObjectUtils.isNotEmpty(request.getCodes())) {
                List<ItemDTO> itemDTOs = itemClient.getByCode(RequestContext.of(cid, uid), new HashSet<>(request.getCodes()));
                return ResponseUtils.handlerSuccess(itemDTOs);
            }
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/remove-cache")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> removeCache(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Request Payload") @RequestBody ItemRequest request
    ) {
        try {
            if (ObjectUtils.isNotEmpty(request.getIds())) {
                itemClient.removeCache(RequestContext.of(cid, uid), request.getIds());
            }
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/clear-cache")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> clearCache(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            itemClient.clearCompanyCache(RequestContext.of(cid, uid));
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list-base")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getListBase(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody Map<String, Object> payload) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getListBaseItem(RequestContext.of(companyId, requester), payload));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/sync-couchDB")
    @Operation(summary = "Get category cache statistics")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> syncCouchDB(@RequestHeader(name = "cid", defaultValue = "0") Long cid) {
        try {
            return ResponseUtils.handlerSuccess(itemService.syncCouchDB(cid));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/warehouse/list")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getItemWareHouse(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody List<Long> warehouseIdIn) {
        try {
            return ResponseUtils.handlerSuccess(itemService.findByWarehouseIdIn(RequestContext.of(companyId, requester), warehouseIdIn));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }
}