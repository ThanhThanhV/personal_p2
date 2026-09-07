package com.xdp.inv.mobile.controller;

import com.xdp.inv.mobile.service.CommonMobileService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.dto.search.ItemSearch;
import com.xdp.scm_inv.sdk.dto.search.LotSearch;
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

@Slf4j
@RestController
@RequestMapping("/mobile")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "WarehouseController", description = "Warehouse Controller")
public class CommonMobileController {

    final CommonMobileService commonMobileService;

    @GetMapping("/warehouse/all/warehouse")
    @Operation(summary = "Get warehouses by type")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getAllWarehouse(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    commonMobileService.getAllWarehouse(RequestContext.of(cid, uid)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/site/search")
    @Operation(summary = "Get all sites with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getSites(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    commonMobileService.siteSearch(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/lot/search")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @Valid @RequestBody LotSearch search,
            @Parameter(description = "Pageable") Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(
                    commonMobileService.search(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/request-in/warehouses")
    @Operation(summary = "Get warehouses belonging to sites where current user is admin or member")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getWarehouseByUser(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    commonMobileService.getWarehouseByUser(RequestContext.of(cid, uid)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/request-in/products")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getList(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Filter") @RequestBody ItemSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    commonMobileService.findSearch(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/scan")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> scanQR(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Filter") @RequestBody String code,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(commonMobileService.scanQR(RequestContext.of(cid, uid), code, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/lot-by-item")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchLotByItem(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Filter") @RequestBody String code,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    commonMobileService.getItemLot(RequestContext.of(cid, uid), code, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }


//    @PostMapping("/serial")
//    @Operation(summary = "Get all items with paging and status filter")
//    @ActionMapping(action = ApplicationPermission.VIEW)
//    public ResponseEntity<?> serial(
//            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
//            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
//            @Parameter(description = "type") @RequestHeader(name = "type", defaultValue = "GR") String type,
//            @Parameter(description = "Payload Filter") @RequestBody Long invId
//    ) {
//        try {
//            commonMobileService.serial(RequestContext.of(cid, uid), invId, type);
//            return ResponseUtils.handlerSuccess();
//        } catch (Exception e) {
//            return ResponseUtils.handlerException(e);
//        }
//    }

}
