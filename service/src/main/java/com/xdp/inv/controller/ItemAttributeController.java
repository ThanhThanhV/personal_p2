package com.xdp.inv.controller;

import com.xdp.inv.dto.request.AttributeRequest;
import com.xdp.inv.service.ItemAttributeService;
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
@RequestMapping("/item-attribute")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "ItemAttributeController", description = "Item Attribute Controller")
public class ItemAttributeController {

    final ItemAttributeService service;

    @GetMapping("/get-values/{code}")
    @Operation(summary = "Get Values By Code")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getValuesByCode(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Code") @PathVariable String code
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getValuesByCode(RequestContext.of(cid, uid), code));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/get-by/{categoryId}/{itemId}")
    @Operation(summary = "Get List By CategoryID & ItemID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getItemAttributes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable CategoryID") @PathVariable Long categoryId,
            @Parameter(description = "Path Variable CategoryID") @PathVariable Long itemId
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getItemAttributes(RequestContext.of(cid, uid), categoryId, itemId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/process-save/{itemId}")
    @Operation(summary = "Create new Attribute By ItemID")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> processSave(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ItemID") @PathVariable Long itemId,
            @Parameter(description = "Payload Request") @Valid @RequestBody AttributeRequest request
    ) {
        try {
            service.processSave(RequestContext.of(cid, uid), itemId, request);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}