package com.xdp.inv.controller;

import com.xdp.inv.dto.request.CacheFlushRequest;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.client.CategoryClient;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.redisson.api.RedissonClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

@Slf4j
@RestController
@RequestMapping("/cache")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Tag(name = "CacheController", description = "Cache Management Controller")
public class CacheController {

    RedissonClient redissonClient;
    ItemClient itemClient;
    WarehouseClient warehouseClient;
    SiteClient siteClient;
    CategoryClient categoryClient;

    @PostMapping("/flush")
    @Operation(summary = "Flush cache of item, warehouse, site, and category (fully, by company, or by specific ids/codes)")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> flushCache(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Flush for all companies") @RequestParam(name = "allCompanies", defaultValue = "false") boolean allCompanies,
            @RequestBody(required = false) CacheFlushRequest request
    ) {
        try {
            RequestContext context = RequestContext.of(cid, uid);
            Map<String, Object> results = new HashMap<>();

            // 1. If specific IDs or codes are passed in the request, perform selective deletion
            boolean hasSpecificIdsOrCodes = request != null && (
                    ObjectUtils.isNotEmpty(request.getItemIds()) ||
                    ObjectUtils.isNotEmpty(request.getItemCodes()) ||
                    ObjectUtils.isNotEmpty(request.getWarehouseIds()) ||
                    ObjectUtils.isNotEmpty(request.getWarehouseCodes()) ||
                    ObjectUtils.isNotEmpty(request.getSiteIds()) ||
                    ObjectUtils.isNotEmpty(request.getSiteCodes()) ||
                    ObjectUtils.isNotEmpty(request.getCategoryIds())
            );

            if (hasSpecificIdsOrCodes) {
                log.info("Flushing specific cache keys for company: {}. Request: {}", cid, request);

                // Item IDs/Codes
                if (ObjectUtils.isNotEmpty(request.getItemIds())) {
                    itemClient.removeCache(context, request.getItemIds());
                    results.put("deletedItemIdsCount", request.getItemIds().size());
                }
                if (ObjectUtils.isNotEmpty(request.getItemCodes())) {
                    itemClient.removeCacheByIndex(context, "code", request.getItemCodes());
                    results.put("deletedItemCodesCount", request.getItemCodes().size());
                }

                // Warehouse IDs/Codes
                if (ObjectUtils.isNotEmpty(request.getWarehouseIds())) {
                    warehouseClient.removeCache(context, request.getWarehouseIds());
                    results.put("deletedWarehouseIdsCount", request.getWarehouseIds().size());
                }
                if (ObjectUtils.isNotEmpty(request.getWarehouseCodes())) {
                    warehouseClient.removeCacheByIndex(context, "code", request.getWarehouseCodes());
                    results.put("deletedWarehouseCodesCount", request.getWarehouseCodes().size());
                }

                // Site IDs/Codes
                if (ObjectUtils.isNotEmpty(request.getSiteIds())) {
                    siteClient.removeCache(context, request.getSiteIds());
                    results.put("deletedSiteIdsCount", request.getSiteIds().size());
                }
                if (ObjectUtils.isNotEmpty(request.getSiteCodes())) {
                    siteClient.removeCacheByIndex(context, "code", request.getSiteCodes());
                    results.put("deletedSiteCodesCount", request.getSiteCodes().size());
                }

                // Category IDs
                if (ObjectUtils.isNotEmpty(request.getCategoryIds())) {
                    categoryClient.removeCache(context, request.getCategoryIds());
                    results.put("deletedCategoryIdsCount", request.getCategoryIds().size());
                }

                return ResponseUtils.handlerSuccess(results);
            }

            // 2. Otherwise, perform a full flush for specified types, or default to all types [item, warehouse, site, category]
            Set<String> targetTypes = new HashSet<>();
            if (request != null && ObjectUtils.isNotEmpty(request.getTypes())) {
                for (String t : request.getTypes()) {
                    targetTypes.add(t.toLowerCase().trim());
                }
            } else {
                targetTypes.add("item");
                targetTypes.add("warehouse");
                targetTypes.add("site");
                targetTypes.add("category");
            }

            log.info("Flushing full cache for types: {}, allCompanies: {}, company: {}, user: {}", targetTypes, allCompanies, cid, uid);

            for (String type : targetTypes) {
                String prefix;
                switch (type) {
                    case "item":
                        prefix = "scm:inventory:item";
                        break;
                    case "warehouse":
                        prefix = "scm:inventory:warehouse";
                        break;
                    case "site":
                        prefix = "scm:inventory:site";
                        break;
                    case "category":
                        prefix = "scm:inventory:category";
                        break;
                    default:
                        log.warn("Unknown cache type: {}", type);
                        continue;
                }

                long deleted;
                if (allCompanies) {
                    // Flush keys of this type across all companies
                    deleted = redissonClient.getKeys().deleteByPattern(prefix + ":*");
                } else {
                    // Flush keys of this type only for the current company (using robust wildcard pattern)
                    deleted = redissonClient.getKeys().deleteByPattern(prefix + ":*:" + cid + ":*");
                }
                results.put(type, deleted);
            }

            log.info("Successfully flushed cache. Results: {}", results);
            return ResponseUtils.handlerSuccess(results);
        } catch (Exception ex) {
            log.error("Failed to flush cache", ex);
            return ResponseUtils.handlerException(ex);
        }
    }
}
