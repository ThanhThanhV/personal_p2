package com.xdp.inv.wms.operation.controller;

import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskRequest;
import com.xdp.inv.wms.operation.dto.WmsTaskSearch;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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

    @PostMapping
    @Operation(summary = "Create WMS logistics task manually")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload detail task") @RequestBody WmsTaskRequest payload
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
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Task record") @PathVariable("id") Long id,
            @Parameter(description = "Payload detail task") @RequestBody WmsTaskRequest payload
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
    @Operation(summary = "Delete draft WMS logistics task (status 5)")
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> delete(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Task record") @PathVariable("id") Long id
    ) {
        try {
            wmsTaskService.deleteTask(RequestContext.of(cid, uid), id);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/generate-putaway/{grCode}")
    @Operation(summary = "Generate WMS Put-away task from Goods Receipt")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> generatePutAway(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Goods Receipt code") @PathVariable("grCode") String grCode
    ) {
        try {
            WmsTaskDTO task = wmsTaskService.generatePutAwayTask(RequestContext.of(cid, uid), grCode);
            return ResponseUtils.handlerSuccess(task);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/generate-picking/{giCode}")
    @Deprecated(since = "2026.07", forRemoval = false)
    @Operation(
            summary = "[Deprecated] Generate Picking from a direct GI",
            description = "Chỉ giữ tương thích cho GI trực tiếp không tham chiếu REQ-GI. Luồng chuẩn dùng /generate-picking/request/{requestCode}.",
            deprecated = true
    )
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> generatePicking(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Goods Issue code") @PathVariable("giCode") String giCode
    ) {
        try {
            WmsTaskDTO task = wmsTaskService.generatePickingTask(RequestContext.of(cid, uid), giCode);
            return ResponseUtils.handlerSuccess(task);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/generate-picking/request/{requestCode}")
    @Operation(
            summary = "Tạo phiếu lấy hàng từ REQ-GI đã duyệt",
            description = "REQ-GI giữ tồn chính thức; API phân bổ vị trí vật lý để lấy trước khi tạo GI."
    )
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> generatePickingFromRequest(
            @Parameter(description = "Id of Company")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Mã yêu cầu xuất kho REQ-GI")
            @PathVariable("requestCode") String requestCode
    ) {
        try {
            WmsTaskDTO task = wmsTaskService.generatePickingTaskFromRequest(
                    RequestContext.of(cid, uid),
                    requestCode
            );
            return ResponseUtils.handlerSuccess(task);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/generate-transfer/{trnCode}")
    @Operation(
            summary = "Tạo TRANSFER task từ chứng từ TRN đã release",
            description = """
                    Backend ghép từng cặp LotTransaction SOURCE/TARGET theo refCode,
                    giữ đầy đủ site/kho/vị trí/lô nguồn và đích. Hai vị trí phải là
                    location lá và lô đích phải tồn tại trước khi sinh task. Gọi lặp
                    lại cùng trnCode trả về task đã có, không tạo trùng.
                    """
    )
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> generateTransfer(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("trnCode") String trnCode
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    wmsTaskService.generateTransferTask(
                            RequestContext.of(cid, uid),
                            trnCode
                    )
            );
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}/assign")
    @Operation(summary = "Assign execution task to warehouse operator")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> assign(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Task record") @PathVariable("id") Long id,
            @Parameter(description = "Username of assigned warehouse operator") @RequestParam("operatorId") String operatorId
    ) {
        try {
            WmsTaskDTO task = wmsTaskService.assignTask(RequestContext.of(cid, uid), id, operatorId);
            return ResponseUtils.handlerSuccess(task);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @RequestMapping(
            value = "/{id}/execute",
            method = {RequestMethod.POST, RequestMethod.PUT}
    )
    @Operation(
            summary = "Xác nhận thực hiện tác vụ WMS",
            description = "Picking hỗ trợ lấy từng phần, actual lot/location, staging hoặc xác nhận tại chỗ"
    )
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> executeTask(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Task record") @PathVariable("id") Long id,
            @Parameter(description = "Số lượng, lot và vị trí thực tế theo từng dòng task")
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
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Task record") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.approveTask(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/{id}/reject")
    @Operation(summary = "Reject WMS logistics execution task")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> reject(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Task record") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.rejectTask(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/{id}/close")
    @Operation(summary = "Close WMS logistics execution task")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> close(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Task record") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.closeTask(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/start-request/{id}")
    @Operation(summary = "Start workflow request for WMS logistics execution task")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> startRequest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Locate") @RequestHeader(value = "Accept-Language", defaultValue = "vi") String locale,
            @Parameter(description = "Id of Task record") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.startRequest(RequestContext.of(cid, uid, locale), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/cancel-request")
    @Operation(summary = "Cancel workflow request for WMS logistics execution task")
    @ActionMapping(action = {Permission.CANCEL, Permission.ADMIN})
    public ResponseEntity<?> cancelRequest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Workflow status transition code") @RequestParam(value = "status", required = false) Integer status,
            @Parameter(description = "Workflow status transition parameters") @RequestBody WorkflowRequest request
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
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Workflow status transition code") @RequestParam(value = "status") Integer status,
            @Parameter(description = "Workflow status transition parameters") @RequestBody WorkflowRequest request
    ) {
        try {
            wmsTaskService.finishRequest(RequestContext.of(cid, uid), status, request);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search")
    @Operation(summary = "Search execution tasks")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Search payload DTO") @RequestBody(required = false) WmsTaskSearch search,
            @Parameter(description = "Pageable configuration") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.searchTasks(
                    RequestContext.of(cid, uid),
                    search != null ? search : new WmsTaskSearch(),
                    pageable
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/available-put-away/search")
    @Operation(summary = "Search approved Goods Receipts that still have quantity available for put-away")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchAvailablePutAwaySources(
            @Parameter(description = "Id of Company")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Search by GR code, document number or description")
            @RequestBody(required = false) WmsTaskSearch search,
            @Parameter(description = "Pageable configuration") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.searchAvailablePutAwaySources(
                    RequestContext.of(cid, uid),
                    search != null ? search : new WmsTaskSearch(),
                    pageable
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/available-put-away/{headerId}/lines")
    @Operation(summary = "Get remaining Goods Receipt transactions for put-away")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getAvailablePutAwaySourceLines(
            @Parameter(description = "Id of Company")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of approved Goods Receipt header")
            @PathVariable("headerId") Long headerId
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.getAvailablePutAwaySourceLines(
                    RequestContext.of(cid, uid),
                    headerId
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/available-picking/search")
    @Deprecated(since = "2026.07", forRemoval = false)
    @Operation(
            summary = "[Deprecated] Search direct GI available for Picking",
            description = "Chỉ dành cho luồng GI trực tiếp cũ. Luồng chuẩn dùng POST /wms/request/picking-sources/search.",
            deprecated = true
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchAvailablePickingSources(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody(required = false) WmsTaskSearch search,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.searchAvailablePickingSources(
                    RequestContext.of(cid, uid),
                    search != null ? search : new WmsTaskSearch(),
                    pageable
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/reconcile-transfer/{trnCode}")
    @Operation(
            summary = "Retry đồng bộ TRANSFER task với posting TRN",
            description = """
                    Dùng khi Mobile đã thực hiện đủ nhưng callback ghi sổ TRN lỗi tạm thời.
                    API idempotent: TRN đã POSTED chỉ đồng bộ lại trạng thái ledger.
                    """
    )
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> reconcileTransfer(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("trnCode") String trnCode
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    wmsTaskService.reconcileTransfer(
                            RequestContext.of(cid, uid),
                            trnCode
                    )
            );
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/available-picking/{headerId}/lines")
    @Deprecated(since = "2026.07", forRemoval = false)
    @Operation(
            summary = "[Deprecated] Get direct GI lines available for Picking",
            description = "Luồng chuẩn dùng GET /wms/request/picking-sources/{requestId}/lines.",
            deprecated = true
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getAvailablePickingSourceLines(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("headerId") Long headerId
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.getAvailablePickingSourceLines(
                    RequestContext.of(cid, uid), headerId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/count-task")
    @Operation(summary = "Count workflow tasks for logistics execution tasks by taskType")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> countTask(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Task type code (PUT_AWAY, PICKING, TRANSFER, AUDIT)") @RequestParam(name = "taskType", required = false) String taskType
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.countTaskSummary(RequestContext.of(cid, uid), taskType));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/export")
    @Operation(summary = "Export execution tasks data list for Excel download")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> export(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Search payload DTO") @RequestBody(required = false) WmsTaskSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.exportTasks(
                    RequestContext.of(cid, uid),
                    search != null ? search : new WmsTaskSearch()
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get execution task lines")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getDetails(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Task record") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsTaskService.getTaskDetails(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}/header")
    @Operation(summary = "Get execution task header")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getHeader(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Task record") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    wmsTaskService.getTaskHeader(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}/lines")
    @Operation(summary = "Get execution task transaction lines")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getLines(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Task record") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    wmsTaskService.getTaskLines(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
