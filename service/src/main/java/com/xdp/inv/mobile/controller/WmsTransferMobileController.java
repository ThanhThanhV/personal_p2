package com.xdp.inv.mobile.controller;

import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.request.dto.WmsRequestSearch;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderRefDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineRefDTO;
import com.xdp.inv.wms.request.service.WmsRequestService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** API Mobile tối giản: chọn yêu cầu, xem task và quét lần thực hiện. */
@RestController
@RequestMapping("/mobile/wms/transfer")
@RequiredArgsConstructor
@Tag(name = "WmsTransferMobileController", description = "Mobile REQ-TRANSFER và quét TRANSFER")
public class WmsTransferMobileController {
    private final WmsRequestService requestService;
    private final WmsTaskService taskService;

    @PostMapping("/requests/search")
    @Operation(summary = "Danh sách REQ-TRANSFER đã duyệt còn số lượng",
            description = "Trả trang yêu cầu còn lượng chưa được TRANSFER claim; dùng ID để mở dòng nguồn/đích.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Page<WmsRequestHeaderRefDTO> trong response envelope",
                    content = @Content(schema = @Schema(implementation = WmsRequestHeaderRefDTO.class))),
            @ApiResponse(responseCode = "403", description = "Không có quyền xem")
    })
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> requests(@Parameter(description = "ID công ty", required = true, example = "1")
                                      @RequestHeader("cid") Long cid,
                                      @Parameter(description = "Người dùng Mobile", example = "picker")
                                      @RequestHeader(name = "uid", defaultValue = "system") String uid,
                                      @io.swagger.v3.oas.annotations.parameters.RequestBody(
                                              description = "Bộ lọc; để trống để lấy mọi yêu cầu còn lượng",
                                              content = @Content(schema = @Schema(implementation = WmsRequestSearch.class)))
                                      @RequestBody(required = false) WmsRequestSearch search,
                                      Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(requestService.searchAvailableTransferRequests(
                    RequestContext.of(cid, uid), search, pageable));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @GetMapping("/requests/{requestId}/lines")
    @Operation(summary = "Dòng nguồn và đích còn khả dụng của REQ-TRANSFER",
            description = "Mỗi dòng có request line ID để gắn refId cho TRANSFER V2, lượng còn lại, lotManaged và lotSelectionRequired.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Danh sách dòng còn lượng",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = WmsRequestLineRefDTO.class)))),
            @ApiResponse(responseCode = "403", description = "Không có quyền xem")
    })
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> requestLines(@Parameter(description = "ID công ty", required = true, example = "1")
                                          @RequestHeader("cid") Long cid,
                                          @Parameter(description = "Người dùng Mobile", example = "picker")
                                          @RequestHeader(name = "uid", defaultValue = "system") String uid,
                                          @Parameter(description = "ID đầu yêu cầu REQ-TRANSFER", required = true)
                                          @PathVariable Long requestId) {
        try {
            return ResponseUtils.handlerSuccess(requestService.getAvailableTransferLines(
                    RequestContext.of(cid, uid), requestId));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @GetMapping("/tasks/{taskId}")
    @Operation(summary = "Task TRANSFER và các dòng cần quét",
            description = "Chỉ nhận task loại TRANSFER; trả nguồn, đích, lot và số lượng còn phải thực hiện.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Task TRANSFER",
                    content = @Content(schema = @Schema(implementation = WmsTaskDTO.class))),
            @ApiResponse(responseCode = "400", description = "Task không thuộc TRANSFER"),
            @ApiResponse(responseCode = "403", description = "Không có quyền xem")
    })
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> task(@Parameter(description = "ID công ty", required = true, example = "1")
                                  @RequestHeader("cid") Long cid,
                                  @Parameter(description = "Người dùng Mobile", example = "picker")
                                  @RequestHeader(name = "uid", defaultValue = "system") String uid,
                                  @Parameter(description = "ID task TRANSFER", required = true)
                                  @PathVariable Long taskId) {
        try {
            requireTransferTask(RequestContext.of(cid, uid), taskId);
            return ResponseUtils.handlerSuccess(taskService.getTaskDetails(
                    RequestContext.of(cid, uid), taskId));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/tasks/{taskId}/execute")
    @Operation(summary = "Quét và xác nhận một phần TRANSFER",
            description = "Gửi taskLineId, actualLocationCode, actualLotCode, actualQuantity và idempotencyKey duy nhất cho mỗi lần quét. "
                    + "Backend chống retry trùng; khi đủ lượng sẽ thử ghi sổ TRANSFER V2.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Task sau khi ghi nhận lần quét",
                    content = @Content(schema = @Schema(implementation = WmsTaskDTO.class))),
            @ApiResponse(responseCode = "400", description = "Sai task, vị trí, lot, số lượng hoặc idempotencyKey"),
            @ApiResponse(responseCode = "403", description = "Không có quyền thực hiện")
    })
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> execute(@Parameter(description = "ID công ty", required = true, example = "1")
                                     @RequestHeader("cid") Long cid,
                                     @Parameter(description = "Người quét", example = "picker")
                                     @RequestHeader(name = "uid", defaultValue = "system") String uid,
                                     @Parameter(description = "ID task TRANSFER", required = true)
                                     @PathVariable Long taskId,
                                     @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                                             description = "Một hoặc nhiều dòng quét của task TRANSFER",
                                             content = @Content(array = @ArraySchema(
                                                     schema = @Schema(implementation = WmsTaskExecutionDTO.class)),
                                                     examples = @ExampleObject(value = """
                                                             [{"taskLineId":1001,"actualLocationCode":"A-01",
                                                               "actualLotCode":"LOT-001","toLocationCode":"B-01",
                                                               "actualQuantity":2,"idempotencyKey":"PDA-TRANSFER-001"}]
                                                             """)))
                                     @RequestBody List<WmsTaskExecutionDTO> executions) {
        try {
            requireTransferTask(RequestContext.of(cid, uid), taskId);
            return ResponseUtils.handlerSuccess(taskService.executeTask(
                    RequestContext.of(cid, uid), taskId, executions));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    private void requireTransferTask(RequestContext context, Long taskId) {
        validateTransferTask(taskService.getTaskHeader(context, taskId));
    }

    static void validateTransferTask(WmsTaskDTO task) {
        if (!ApplicationConstants.WmsTaskType.TRANSFER.getCode()
                .equals(task != null ? task.getTaskType() : null)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
    }
}
