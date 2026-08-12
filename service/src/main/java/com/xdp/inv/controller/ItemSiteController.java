package com.xdp.inv.controller;

import com.xdp.inv.service.ItemSiteService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Slf4j
@RestController
@RequestMapping("item-site")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "ItemSiteController", description = "Item Site Controller")
public class ItemSiteController {

    final ItemSiteService service;

    @PostMapping("/get-by-context")
    @Operation(summary = "Get item site cost data by context (data: itemIds/siteIds)",
            description = "Used as a price data source (Source Code) for the Price Policy data-source config. companyId is taken from the 'cid' header.")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> getByContext(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Context payload: data{itemIds, siteIds, goodsGroupIds, goodsTypeIds}") @RequestBody ItemSiteContextRequest payload
    ) {
        try {
            Map<String, Object> data = payload == null ? null : payload.getData();
            return ResponseUtils.handlerSuccess(service.getItemSiteByContext(RequestContext.of(cid, uid), data));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list-all")
    @Operation(summary = "List all item site cost data for the company",
            description = "Returns every item_site row visible to the company (no itemIds/siteIds filter), applying the same COMPANY/SITE config branching as get-by-context. companyId is taken from the 'cid' header.")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> listAll(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.listAll(RequestContext.of(cid, uid)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list-site-codes")
    @Operation(summary = "List item site cost data, one row per distinct siteCode",
            description = "Returns full ItemSiteDTO data (same shape as get-by-context/list-all), deduplicated by siteCode (status = 1). companyId is taken from the 'cid' header.")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> listSiteCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.listSiteCodes(RequestContext.of(cid, uid)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list-item-codes")
    @Operation(summary = "List item site cost data, one row per distinct itemCode",
            description = "Returns full ItemSiteDTO data (same shape as get-by-context/list-all), deduplicated by itemCode (status = 1). companyId is taken from the 'cid' header.")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> listItemCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.listItemCodes(RequestContext.of(cid, uid)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
