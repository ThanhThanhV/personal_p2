package com.xdp.inv.controller;

import com.xdp.inv.dto.config.PricingConfigData;
import com.xdp.inv.dto.filter.PricingConfigFilter;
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

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/pricing-config")
@RequiredArgsConstructor
@Tag(name = "PricingConfigController", description = "Pricing Config Controller")
public class PricingConfigController {

    private final PricingConfigService pricingConfigService;


    @PostMapping("/config-main")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> createMain(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload DTO") @RequestBody List<PricingConfigData> dtos
    ) {
        try {
            var response = pricingConfigService.createMain(RequestContext.of(cid, uid), dtos);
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

    @PutMapping("/config-main/{id}")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> update(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id,
            @Parameter(description = "Payload DTO") @RequestBody List<PricingConfigData> dtos
    ) {
        try {
            var response = pricingConfigService.update(RequestContext.of(cid, uid), dtos);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
