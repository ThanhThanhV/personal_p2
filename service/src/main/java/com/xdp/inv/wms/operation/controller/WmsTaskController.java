package com.xdp.inv.wms.operation.controller;

import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskSearchDTO;
import com.xdp.inv.wms.operation.service.WmsTaskService;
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
