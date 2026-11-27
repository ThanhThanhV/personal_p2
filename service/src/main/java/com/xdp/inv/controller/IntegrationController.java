package com.xdp.inv.controller;


import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.md.sdk.dto.ItemDTO;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.vertx.core.json.JsonObject;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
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
    MdInventoryCatalog mdCatalog;

    @Value("${nspace.service.erp.gl.sync.batch-key:}")
    String batchSecretKey;

    @PostMapping("/erp/gl/{headerId}")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestHeader(name = "X-Batch-Key", required = false) String batchKey,
            @Parameter(description = "headerId") @PathVariable("headerId") Long headerId) {
        if (!isBatchKeyValid(batchKey)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("Access denied");
        }
        try {
            return ResponseUtils.handlerSuccess(
                    integrationService.syncErpGL(RequestContext.of(cid, uid), headerId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/erp/gl/batch")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> createBatch(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestHeader(name = "X-Batch-Key", required = false) String batchKey,
            @RequestBody List<Long> headerIds) {
//        if (!isBatchKeyValid(batchKey)) {
//            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("Access denied");
//        }
        try {
            integrationService.syncErpGLBatch(RequestContext.of(cid, uid), headerIds);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    boolean isBatchKeyValid(String providedKey) {
        if (batchSecretKey == null || batchSecretKey.isBlank()
                || providedKey == null || providedKey.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                batchSecretKey.getBytes(StandardCharsets.UTF_8),
                providedKey.getBytes(StandardCharsets.UTF_8));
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
            List<ItemDTO> results = new ArrayList<>(mdCatalog.itemsWithExchangesByIds(
                    RequestContext.of(cid, uid), new HashSet<>(ids)).values());
            List<String> codes = (List<String>) search.getJsonArray("codes").getList();
            results.addAll(mdCatalog.itemsWithExchangesByCodes(RequestContext.of(cid, uid), new HashSet<>(codes)).values());
            return ResponseUtils.handlerSuccess(results);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
