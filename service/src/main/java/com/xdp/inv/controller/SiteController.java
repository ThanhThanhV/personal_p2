package com.xdp.inv.controller;

import com.xdp.inv.service.SiteService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.vertx.core.json.JsonObject;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/site")
@RequiredArgsConstructor
public class SiteController {

    @Autowired
    private SiteService siteService;

    @Autowired
    private SiteClient siteClient;

    @PostMapping
    @Operation(summary = "Create new site")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload DTO") @Valid @RequestBody SiteDTO dto
    ) {
        try {
            return ResponseUtils.handlerSuccess(siteService.create(RequestContext.of(cid, uid), dto));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update existing site")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id,
            @Parameter(description = "Payload DTO") @Valid @RequestBody SiteDTO dto
    ) {
        try {
            return ResponseUtils.handlerSuccess(siteService.update(RequestContext.of(cid, uid), id, dto));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}/enable")
    @Operation(summary = "Enable site")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> enable(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(siteService.enable(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Disable site")
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> disable(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(siteService.disable(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get site by ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findById(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(siteService.findById(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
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
            return ResponseUtils.handlerSuccess(siteService.getListByIds(RequestContext.of(cid, uid), ids));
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
            return ResponseUtils.handlerSuccess(siteService.getByCodes(RequestContext.of(cid, uid), codes));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("find-by-codes")
    @Operation(summary = "Find site by Codes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Codes") @RequestBody Set<String> codes
    ) {
        try {
            return ResponseUtils.handlerSuccess(siteService.findByCodes(RequestContext.of(cid, uid), codes));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("find-map-by-codes")
    @Operation(summary = "Find map site by Codes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findMapByCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Codes") @RequestBody Set<String> codes
    ) {
        try {
            return ResponseUtils.handlerSuccess(siteService.findMapByCodes(RequestContext.of(cid, uid), codes));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("find-by-ids")
    @Operation(summary = "Find site by IDs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload IDs") @RequestBody Set<Long> ids
    ) {
        try {
            return ResponseUtils.handlerSuccess(siteService.findByIds(RequestContext.of(cid, uid), ids));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("find-map-by-ids")
    @Operation(summary = "Find map site by IDs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findMapByIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload IDs") @RequestBody Set<Long> ids
    ) {
        try {
            return ResponseUtils.handlerSuccess(siteService.findMapByIds(RequestContext.of(cid, uid), ids));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping({"/search-by-codes-or-ids"})
    @Operation(
            summary = "Search sites by codes or ids with paging",
            description = "Tìm kiếm phân trang nhà máy/chi nhánh theo mảng mã site codes hoặc mảng IDs. Nhận thông qua payload RequestBody. Tự động loại bỏ các giá trị sentinel (-1L, #, null, <=0) nếu bị trộn lẫn."
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchByCodesOrIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search (codes, ids)") @RequestBody(required = false) BasicSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(siteService.searchByCodesOrIds(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list/search")
    @Operation(summary = "Get all sites with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getList(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            search.setIsPermission(true);
            return ResponseUtils.handlerSuccess(siteService.search(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search-by")
    @Operation(summary = "Get all sites with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(siteService.search(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search")
    @Operation(summary = "Get all sites with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getSites(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(siteService.siteSearch(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/get-all")
    @Operation(summary = "Get all sites with current user role (admin/member/none)")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getAllWithRole(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(siteService.getAllSitesWithRole(RequestContext.of(cid, uid)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/check-role")
    @Operation(summary = "Check user role on given list of siteIds, throws exception if user has no role in any site")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> checkRole(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "List of Site IDs to check") @RequestBody Set<Long> siteIds
    ) {
        try {
            return ResponseUtils.handlerSuccess(siteService.checkSiteRole(RequestContext.of(cid, uid), siteIds));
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
            Map<String, SiteDTO> siteDTOMap = siteClient.getMapByCodes(RequestContext.of(cid, uid), new HashSet<>(codes));
            return ResponseUtils.handlerSuccess(siteDTOMap);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}