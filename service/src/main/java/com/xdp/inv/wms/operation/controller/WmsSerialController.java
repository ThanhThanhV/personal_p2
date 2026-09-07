/*
package com.xdp.inv.wms.operation.controller;

import com.xdp.inv.handler.import_data.dto.ImportRequest;
import com.xdp.inv.handler.import_data.dto.ImportSerials;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.inv.wms.operation.dto.WmsSerialFilter;
import com.xdp.inv.wms.operation.dto.WmsTaskSearch;
import com.xdp.inv.wms.operation.service.WmsSerialService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/wms/serial")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "WmsSerialController", description = "WmsSerialController")
public class WmsSerialController {

    private final WmsSerialService wmsSerialService;

    @PostMapping("/search-by-header")
    @Operation(summary = "Search serial by header")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchByHeader(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Search payload DTO") @RequestBody(required = false) WmsSerialFilter filter,
            @Parameter(description = "Pageable configuration") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsSerialService.searchByHeader(RequestContext.of(cid, uid), filter, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search")
    @Operation(summary = "Search serial")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Search payload DTO") @RequestBody(required = false) WmsSerialFilter filter,
            @Parameter(description = "Pageable configuration") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsSerialService.search(RequestContext.of(cid, uid), filter, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/details")
    @Operation(summary = "Search details")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> details(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Search payload DTO") @RequestParam(required = false) Long serialId
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsSerialService.serialDetails(RequestContext.of(cid, uid), serialId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/import")
    @ActionMapping(action = Permission.CREATE)
    public ResponseEntity<?> importData(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Request") @RequestBody ImportSerials request
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsSerialService.importData(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/test")
    @Operation(summary = "Search serial")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> test(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Search payload DTO") @RequestBody(required = false) Long invHeaderId
    ) {
        try {
            wmsSerialService.updateReceiptSerialDraft(RequestContext.of(cid, uid), invHeaderId);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
*/
