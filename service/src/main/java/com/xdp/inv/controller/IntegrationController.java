package com.xdp.inv.controller;


import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.vertx.core.json.JsonObject;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashSet;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/integration")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "InvAccountingController", description = "Inv Accounting Controller")
public class IntegrationController {

    @Autowired
    IntegrationService integrationService;

    @Autowired
    ItemClient itemClient;

    @PostMapping("/erp/gl/{headerId}")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "headerId") @PathVariable("headerId") Long headerId) {
        try {
            integrationService.syncErpGL(RequestContext.of(cid, uid), headerId);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/test")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> testCache(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody Map<String, Object> payload) {
        try {
            JsonObject search = new JsonObject(payload);
            List<Long> ids = (List<Long>) search.getJsonArray("ids").getList();
            List<ItemDTO> results = itemClient.getByIds(RequestContext.of(cid, uid), ids);
            List<String> codes = (List<String>) search.getJsonArray("codes").getList();
            results.addAll(itemClient.getByCode(RequestContext.of(cid, uid), new HashSet<>(codes)));
            results.addAll(itemClient.getBySku(RequestContext.of(cid, uid), new HashSet<>(codes)));
            return ResponseUtils.handlerSuccess(results);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
