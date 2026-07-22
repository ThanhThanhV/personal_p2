package com.xdp.inv.wms.operation.controller;

import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskRequest;
import com.xdp.inv.wms.operation.dto.WmsTaskSearchDTO;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.operation.service.WmsTaskTransitionService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/wms/task")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "WmsTaskController", description = "WMS Warehouse Execution Tasks (Put-away / Picking / Location Transfer)")
public class WmsTaskController {

    private final WmsTaskService wmsTaskService;
    private final WmsTaskTransitionService wmsTaskTransitionService;

    @PostMapping
    @Operation(summary = "Create WMS logistics task manually")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody WmsTaskRequest payload
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.createTask(
                    RequestContext.of(cid, uid), payload
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update WMS logistics task manually")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id,
            @RequestBody WmsTaskRequest payload
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.updateTask(
                    RequestContext.of(cid, uid), id, payload
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete WMS logistics task")
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> delete(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            wmsTaskService.deleteTask(RequestContext.of(cid, uid), id);
            return ResponseUtils.handlerSuccess("Deleted task successfully");
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/generate-putaway/{grCode}")
    @Operation(summary = "Generate WMS Put-away task from Goods Receipt")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> generatePutAway(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("grCode") String grCode
    ) {
        try {
            WmsTaskDTO task = wmsTaskService.generatePutAwayTask(RequestContext.of(cid, uid), grCode);
            return ResponseUtils.handlerSuccess(task);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/generate-picking/{giCode}")
    @Operation(summary = "Generate WMS Picking task for Goods Issue")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> generatePicking(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("giCode") String giCode
    ) {
        try {
            WmsTaskDTO task = wmsTaskService.generatePickingTask(RequestContext.of(cid, uid), giCode);
            return ResponseUtils.handlerSuccess(task);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}/assign")
    @Operation(summary = "Assign execution task to warehouse operator")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> assign(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id,
            @RequestParam("operatorId") String operatorId
    ) {
        try {
            WmsTaskDTO task = wmsTaskService.assignTask(RequestContext.of(cid, uid), id, operatorId);
            return ResponseUtils.handlerSuccess(task);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}/execute")
    @Operation(summary = "Confirm task execution and complete task (triggers Layer 1 physical balance movements)")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> executeTask(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id,
            @RequestBody List<WmsTaskExecutionDTO> executions
    ) {
        try {
            WmsTaskDTO task = wmsTaskService.executeTask(RequestContext.of(cid, uid), id, executions);
            return ResponseUtils.handlerSuccess(task);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/{id}/approve")
    @Operation(summary = "Approve WMS logistics execution task")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> approve(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskTransitionService.approve(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/{id}/reject")
    @Operation(summary = "Reject WMS logistics execution task")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> reject(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskTransitionService.reject(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/{id}/close")
    @Operation(summary = "Close WMS logistics execution task")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> close(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskTransitionService.close(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/start-request/{id}")
    @Operation(summary = "Start workflow request for WMS logistics execution task")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> startTask(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.startRequest(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/cancel-request")
    @Operation(summary = "Cancel workflow request for WMS logistics execution task")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> cancelRequest(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "status", required = false) Integer status,
            @RequestBody com.xdp.scm_inv.sdk.dto.request.WorkflowRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.cancelRequest(RequestContext.of(cid, uid), status, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/finish-request")
    @Operation(summary = "Finish workflow request for WMS logistics execution task (Approve/Reject)")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> finishRequest(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "status") Integer status,
            @RequestBody com.xdp.scm_inv.sdk.dto.request.WorkflowRequest request
    ) {
        try {
            wmsTaskService.finishRequest(RequestContext.of(cid, uid), status, request);
            return ResponseUtils.handlerSuccess("Workflow finished successfully");
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search")
    @Operation(summary = "Search execution tasks")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody WmsTaskSearchDTO payload,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.searchTasks(
                    RequestContext.of(cid, uid),
                    payload.getTaskType() != null ? payload.getTaskType() : "#",
                    payload.getState() != null ? payload.getState() : "#",
                    payload.getKeyword() != null ? payload.getKeyword() : "#",
                    pageable
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get execution task details")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getDetails(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.getTaskDetails(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
