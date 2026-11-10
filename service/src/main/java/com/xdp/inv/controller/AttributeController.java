package com.xdp.inv.controller;

import com.xdp.inv.dto.request.AttributeRequest;
import com.xdp.inv.service.AttributeService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/attribute")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "AttributeController", description = "Attribute Controller")
@Deprecated(forRemoval = true)
public class AttributeController {

    final AttributeService service;

    @GetMapping("/category/{categoryId}")
    @Operation(summary = "Get List By CategoryID")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> getByCategory(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable CategoryID") @PathVariable Long categoryId
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getByCategory(RequestContext.of(cid, uid), categoryId));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/process-save/{categoryId}")
    @Operation(summary = "Create new Attribute By CategoryID")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> processSave(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable CategoryID") @PathVariable Long categoryId,
            @Parameter(description = "Payload Request") @Valid @RequestBody AttributeRequest request
    ) {
        try {
            service.processSave(RequestContext.of(cid, uid), categoryId, request);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}