package com.xdp.inv.wms.config.controller;

import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/wms/config")
@RequiredArgsConstructor
@Tag(name = "WmsConfigController", description = "WMS Dynamic Layer Configuration Controller")
public class WmsConfigController {

    private final WmsConfigService wmsConfigService;

    @GetMapping
    @Operation(summary = "Get dynamic WMS 3-layer configuration for tenant")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getWmsConfig(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsConfigService.getWmsConfig(RequestContext.of(cid, uid)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/profiles")
    @Operation(summary = "List published WMS configuration profiles and effective periods")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getWmsConfigProfiles(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    wmsConfigService.getWmsConfigProfiles(RequestContext.of(cid, uid))
            );
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping
    @Operation(summary = "Save or update dynamic WMS 3-layer configuration for tenant")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> saveWmsConfig(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody TenantWmsConfig config
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsConfigService.saveWmsConfig(RequestContext.of(cid, uid), config));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
