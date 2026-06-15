package com.xdp.inv.controller;

import com.xdp.inv.service.ItemSiteService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import com.xdp.scm_inv.sdk.dto.request.ItemSiteContextRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("item-site")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "ItemSiteController", description = "Item Site Controller")
public class ItemSiteController {

    final ItemSiteService service;

    @PostMapping("/get-by-context")
    @Operation(summary = "Get item site cost data by context (companyId + data: itemIds/siteIds)",
            description = "Used as a price data source (Source Code) for the Price Policy data-source config")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> getByContext(
            @Parameter(description = "Context payload: companyId + data{itemIds, siteIds}") @RequestBody ItemSiteContextRequest payload
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getItemSiteByContext(payload));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list-all")
    @Operation(summary = "List all item site cost data for the company",
            description = "Returns every item_site row visible to the company (no itemId/siteId filter), applying the same COMPANY/SITE config branching as get-by-context")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> listAll(
            @Parameter(description = "Context payload: companyId") @RequestBody ItemSiteContextRequest payload
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.listAll(payload));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
