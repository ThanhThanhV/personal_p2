package com.xdp.inv.controller;

import com.xdp.inv.dto.filter.PricingConfigFilter;
import com.xdp.inv.dto.request.PricingConfigRequest;
import com.xdp.inv.service.PricingConfigService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/pricing-config")
@RequiredArgsConstructor
@Tag(name = "PricingConfigController", description = "Pricing Config Controller")
public class PricingConfigController {

    private final PricingConfigService pricingConfigService;

    @PostMapping
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload DTO") @RequestBody PricingConfigRequest dto
    ) {
        try {
            var response = pricingConfigService.create(RequestContext.of(cid, uid), dto);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/config-main")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> createMain(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam() String config,
            @RequestParam() String type
    ) {
        try {
            var response = pricingConfigService.createMain(RequestContext.of(cid, uid), config, type);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/config-main")
    @Operation(summary = "Get config by ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getMain(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester) {
        try {
            return ResponseUtils.handlerSuccess(pricingConfigService
                    .getMainDetails(RequestContext.of(companyId, requester)));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> update(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id,
            @Parameter(description = "Payload DTO") @RequestBody PricingConfigRequest dto
    ) {
        try {
            var response = pricingConfigService.update(RequestContext.of(cid, uid), id, dto);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search")
    @Operation(summary = "Get page config by filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getPage(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody PricingConfigFilter search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(pricingConfigService.getPricingConfigs(
                    RequestContext.of(cid, uid),
                    search,
                    pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get config by ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findById(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(pricingConfigService
                    .getDetails(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }
}
