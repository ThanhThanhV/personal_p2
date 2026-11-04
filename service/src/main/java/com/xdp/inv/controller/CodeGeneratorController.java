/*
package com.xdp.inv.controller;

import com.xdp.inv.dto.request.CodeGeneratorRequest;
import com.xdp.inv.service.CodeGeneratorService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/generator")
@RequiredArgsConstructor
public class CodeGeneratorController {

    @Autowired
    private CodeGeneratorService codeGeneratorService;

    @PostMapping
    @Operation(summary = "Create new code generator")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @Valid @RequestBody CodeGeneratorRequest request) {
        try {
            return ResponseUtils.handlerSuccess(codeGeneratorService.create(RequestContext.of(companyId, requester), request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update existing code generator")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id,
            @Valid @RequestBody CodeGeneratorRequest request) {
        try {
            return ResponseUtils.handlerSuccess(codeGeneratorService.update(RequestContext.of(companyId, requester), id, request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get code generator by id")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getById(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(codeGeneratorService.getById(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/list/search")
    @Operation(summary = "Search code generators")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @Parameter(hidden = true) Pageable pageable,
            @RequestParam(required = false) String entity,
            @RequestParam(required = false) String type) {
        try {
            return ResponseUtils.handlerSuccess(codeGeneratorService.search(RequestContext.of(companyId, requester), entity, type, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete code generator")
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> delete(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            codeGeneratorService.delete(RequestContext.of(companyId, requester), id);
            return ResponseUtils.handlerSuccess();
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}/reset")
    @Operation(summary = "Reset sequence")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> resetSequence(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            codeGeneratorService.resetSequence(RequestContext.of(companyId, requester), id);
            return ResponseUtils.handlerSuccess();
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/sync-sequences")
    @Operation(summary = "Manually sync all sequences from Redis to Database")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> syncSequences(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester) {
        try {
            codeGeneratorService.syncAllSequencesToDatabase();
            return ResponseUtils.handlerSuccess("All sequences synced successfully from Redis to Database");
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }
}
*/
