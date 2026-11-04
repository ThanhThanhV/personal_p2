/*
package com.xdp.inv.controller;

import com.xdp.inv.model.WorkflowConfig;
import com.xdp.inv.service.WorkflowConfigService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("workflow-config")
@RequiredArgsConstructor
@Deprecated
public class WorkflowConfigController {

    @Autowired
    private WorkflowConfigService service;

    @PostMapping()
    @ActionMapping(action = Permission.CREATE)
    public ResponseEntity<?> create(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "") String uid,
            @Valid @RequestBody WorkflowConfig request
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.create(RequestContext.of(cid, uid), request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}")
    @ActionMapping(action = Permission.UPDATE)
    public ResponseEntity<?> update(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id,
            @Valid @RequestBody WorkflowConfig request
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.update(RequestContext.of(companyId, requester), id, request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/{id}")
    @ActionMapping(action = Permission.VIEW)
    public ResponseEntity<?> getById(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.findById(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/list")
    @ActionMapping(action = Permission.VIEW)
    public ResponseEntity<?> list(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "") String uid,
            @RequestParam(name = "status", defaultValue = "-1") Integer status
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.list(RequestContext.of(cid, uid), status));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }
}
*/
