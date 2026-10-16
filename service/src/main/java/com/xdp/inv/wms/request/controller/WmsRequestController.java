package com.xdp.inv.wms.request.controller;

import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.inv.wms.request.dto.*;
import com.xdp.inv.wms.request.service.*;
import com.xdp.inv.wms.request.service.outbound.WmsOutboundAmendmentService;
import com.xdp.inv.wms.request.service.outbound.WmsOutboundLifecycleService;
import com.xdp.inv.wms.request.service.outbound.WmsOutboundVarianceService;
import com.xdp.inv.wms.request.service.inbound.WmsInboundLifecycleService;
import com.xdp.inv.wms.request.service.query.WmsRequestQueryService;
import com.xdp.inv.wms.request.service.workflow.WmsRequestWorkflowService;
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
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/wms/request")
@RequiredArgsConstructor
@Tag(name = "WmsRequestController", description = "WMS Planning Request Controller")
public class WmsRequestController {

    private final WmsRequestService wmsRequestService;
    private final WmsRequestQueryService wmsRequestQueryService;
    private final WmsRequestWorkflowService wmsRequestTransitionService;
    private final WmsOutboundAmendmentService outboundAmendmentService;
    private final WmsOutboundLifecycleService outboundLifecycleService;
    private final WmsOutboundVarianceService outboundVarianceService;
    private final WmsInboundLifecycleService inboundLifecycleService;

    @PostMapping
    @Operation(summary = "Create WMS planning request manually")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload detail request") @RequestBody WmsRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.createRequest(
                    RequestContext.of(cid, uid), request
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update manual WMS planning request")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Request record") @PathVariable("id") Long id,
            @Parameter(description = "Payload detail request") @RequestBody WmsRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.updateRequest(
                    RequestContext.of(cid, uid), id, request
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}/lines")
    @Operation(summary = "Save/update only lines of an existing WMS planning request")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> updateLines(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Request record") @PathVariable("id") Long id,
            @Parameter(description = "Payload line DTOs") @RequestBody List<WmsRequestLineDTO> lineDTOs
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.updateRequestLinesOnly(
                    RequestContext.of(cid, uid), id, lineDTOs
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete draft WMS planning request (status 5)")
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> delete(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Request record") @PathVariable("id") Long id
    ) {
        try {
            wmsRequestService.deleteRequest(RequestContext.of(cid, uid), id);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get planning request details")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getDetail(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Request record") @PathVariable("id") Long id,
            @Parameter(description = "Flag only pending") @RequestParam(name = "pendingOnly", required = false, defaultValue = "false") Boolean pendingOnly
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.getRequestDetail(RequestContext.of(cid, uid), id, pendingOnly));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}/header")
    @Operation(summary = "Get planning request header")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getHeader(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Request record") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    wmsRequestService.getRequestHeader(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}/lines")
    @Operation(summary = "Get planning request transaction lines")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getLines(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Request record") @PathVariable("id") Long id,
            @Parameter(description = "Flag only pending") @RequestParam(name = "pendingOnly", required = false, defaultValue = "false") Boolean pendingOnly
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    wmsRequestService.getRequestLines(RequestContext.of(cid, uid), id, pendingOnly));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/code/{code}")
    @Operation(summary = "Get planning request details by code")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getDetailByCode(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Request code") @PathVariable("code") String code,
            @Parameter(description = "Flag only pending") @RequestParam(name = "pendingOnly", required = false, defaultValue = "false") Boolean pendingOnly
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.getRequestDetailByCode(RequestContext.of(cid, uid), code, pendingOnly));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/by-ref")
    @Operation(summary = "Page planning requests created by a source document of another service (refType required, refIds optional)")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchByRef(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Source document filter") @RequestBody WmsRequestRefSearch search,
            @Parameter(description = "Pageable configuration") @PageableDefault(sort = "createDate") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestQueryService.searchByRef(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/transactions")
    @Operation(summary = "List posted GI/GR transactions (with document code and cancel flag) executed for planning requests")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchTransactions(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Request ids") @RequestBody WmsRequestTransactionSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestQueryService.searchTransactions(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/available-inbound/search")
    @Operation(summary = "Search available inbound requests for GR screen")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchAvailableInbound(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Search available inbound requests; mode accepts 1=DIRECT or 2=PO")
            @RequestBody(required = false) WmsRequestSearch search,
            @Parameter(description = "Pageable configuration") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.searchAvailableInboundRequests(
                    RequestContext.of(cid, uid),
                    search != null ? search : new WmsRequestSearch(),
                    pageable
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/available-inbound/{id}/lines")
    @Operation(summary = "Get available inbound lines from a request header")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getAvailableInboundLines(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of inbound request header") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.getAvailableInboundLines(
                    RequestContext.of(cid, uid), id
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/available-picking/search")
    @Operation(
            summary = "Tìm REQ-GI còn số lượng để lập Picking",
            description = "Chỉ trả REQ-GI có dòng lô/vị trí lấy được; availableQuantity là tổng suggestedQuantity, remainingToPlan là nhu cầu chưa lập."
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchAvailablePicking(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody(required = false) WmsRequestSearch search,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    wmsRequestService.searchAvailablePickingRequests(
                            RequestContext.of(cid, uid),
                            search != null ? search : new WmsRequestSearch(),
                            pageable
                    )
            );
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/available-picking/{id}/lines")
    @Operation(
            summary = "Lấy dòng REQ-GI còn số lượng để lập Picking",
            description = "Mặc định expanded=true: từng dòng có lô, vị trí, stockSource và suggestedQuantity khả dụng; đã trừ kế hoạch và lượng đã lấy chưa xuất."
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getAvailablePickingLines(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id,
            @Parameter(
                    description = "true: BE bung thành từng dòng vị trí/lô để Web/Mobile thao tác; false: contract cũ, mỗi dòng REQ-GI chứa locationOptions",
                    example = "true"
            )
            @RequestParam(name = "expanded", defaultValue = "true") boolean expanded
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    expanded
                            ? wmsRequestService.getAvailablePickingLocationLines(
                            RequestContext.of(cid, uid), id)
                            : wmsRequestService.getAvailablePickingRequestLines(
                            RequestContext.of(cid, uid), id)
            );
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/available-outbound/search")
    @Operation(
            summary = "Tìm phiếu Picking còn số lượng để lập phiếu xuất kho thực tế",
            description = "Mỗi bản ghi là một Picking task; ID trả về dùng cho API available-outbound/{pickingTaskId}/lines."
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchAvailableOutbound(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody(required = false) WmsRequestSearch search,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    wmsRequestService.searchAvailableOutboundRequests(
                            RequestContext.of(cid, uid),
                            search != null ? search : new WmsRequestSearch(),
                            pageable
                    )
            );
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/available-outbound/{id}/lines")
    @Operation(
            summary = "Lấy các dòng execution của phiếu Picking để lập xuất kho thực tế",
            description = "Path ID là Picking task ID; mỗi vị trí/lô đã lấy là một dòng và vẫn chứa tham chiếu REQ-GI/allocation gốc."
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getAvailableOutboundLines(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    wmsRequestService.getAvailableOutboundLines(
                            RequestContext.of(cid, uid),
                            id
                    )
            );
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/available-transfer/search")
    @Operation(summary = "Tìm REQ-TRANSFER còn lượng để tạo TRANSFER V2",
            description = "Chỉ trả yêu cầu đã duyệt còn lượng chưa claim; mỗi header trả ID, mã và lượng khả dụng.")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchAvailableTransfer(
            @Parameter(description = "ID công ty", required = true, example = "1")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Bộ lọc REQ-TRANSFER; để trống để lấy mọi yêu cầu còn lượng")
            @RequestBody(required = false) WmsRequestSearch search,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    wmsRequestService.searchAvailableTransferRequests(
                            RequestContext.of(cid, uid),
                            search != null ? search : new WmsRequestSearch(),
                            pageable
                    )
            );
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/available-transfer/{id}/lines")
    @Operation(summary = "Lấy dòng REQ-TRANSFER còn lượng cho TRANSFER V2",
            description = "Dòng trả ID để lưu vào refId của TRANSFER, nguồn/đích, lượng còn lại và chính sách lotManaged.")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getAvailableTransferLines(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "ID đầu REQ-TRANSFER", required = true)
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    wmsRequestService.getAvailableTransferLines(
                            RequestContext.of(cid, uid),
                            id
                    )
            );
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/{id}/amendments")
    @Operation(summary = "Tạo phiên bản điều chỉnh cho REQ-GI đã duyệt")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> createOutboundAmendment(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id,
            @RequestBody WmsOutboundAmendmentRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(outboundAmendmentService.create(
                    RequestContext.of(cid, uid),
                    id,
                    request
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}/amendments")
    @Operation(summary = "Lấy lịch sử điều chỉnh của REQ-GI")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getOutboundAmendments(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(outboundAmendmentService.list(
                    RequestContext.of(cid, uid),
                    id
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/amendments/{amendmentId}/decision")
    @Operation(summary = "Duyệt hoặc từ chối phiên bản điều chỉnh REQ-GI")
    @ActionMapping(action = ApplicationPermission.APPROVE)
    public ResponseEntity<?> decideOutboundAmendment(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("amendmentId") Long amendmentId,
            @RequestBody WmsOutboundDecisionRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(outboundAmendmentService.decide(
                    RequestContext.of(cid, uid),
                    amendmentId,
                    request
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/{id}/close-partial")
    @Operation(summary = "Đóng và giải phóng phần giữ còn lại của REQ-GI")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> closeOutboundPartial(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id,
            @RequestBody WmsOutboundCloseRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(outboundLifecycleService.closePartial(
                    RequestContext.of(cid, uid),
                    id,
                    request
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/{id}/close-inbound-partial")
    @Operation(summary = "Đóng phần chưa nhận còn lại của REQ-GR")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> closeInboundPartial(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id,
            @RequestBody WmsInboundCloseRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(inboundLifecycleService.closePartial(
                    RequestContext.of(cid, uid),
                    id,
                    request
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/fulfillments/{fulfillmentId}/variances")
    @Operation(summary = "Tạo đề nghị xuất thiếu hoặc xuất vượt cho dòng GI")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> createOutboundVariance(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("fulfillmentId") Long fulfillmentId,
            @RequestBody WmsOutboundVarianceRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(outboundVarianceService.create(
                    RequestContext.of(cid, uid),
                    fulfillmentId,
                    request
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/variances/{varianceId}/decision")
    @Operation(summary = "Duyệt hoặc từ chối chênh lệch số lượng xuất")
    @ActionMapping(action = ApplicationPermission.APPROVE)
    public ResponseEntity<?> decideOutboundVariance(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("varianceId") Long varianceId,
            @RequestBody WmsOutboundDecisionRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(outboundVarianceService.decide(
                    RequestContext.of(cid, uid),
                    varianceId,
                    request
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}/variances")
    @Operation(summary = "Lấy lịch sử chênh lệch xuất của REQ-GI")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getOutboundVariances(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(outboundVarianceService.list(
                    RequestContext.of(cid, uid),
                    id
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}/outbound-summary")
    @Operation(summary = "Đối soát requested/reserved/claimed/picked/issued của REQ-GI")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getOutboundSummary(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(outboundLifecycleService.getSummary(
                    RequestContext.of(cid, uid),
                    id
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search")
    @Operation(summary = "Search planning requests")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Search payload DTO") @RequestBody(required = false) WmsRequestSearch payload,
            @Parameter(description = "Pageable configuration") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.searchRequests(
                    RequestContext.of(cid, uid),
                    payload != null ? payload : new WmsRequestSearch(),
                    pageable
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/count-task")
    @Operation(summary = "Count workflow tasks for planning requests by type")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> countTask(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Request type code (REQ-GR, REQ-GI, REQ-TRANSFER, REQ-ADJ)") @RequestParam(name = "type", required = false) String type
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.countTaskSummary(RequestContext.of(cid, uid), type));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/export")
    @Operation(summary = "Export planning requests data list for Excel download")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> export(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Search payload DTO") @RequestBody(required = false) WmsRequestSearch payload
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.exportRequests(
                    RequestContext.of(cid, uid),
                    payload != null ? payload : new WmsRequestSearch()
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/{id}/approve")
    @Operation(summary = "Approve WMS planning request")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> approve(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Request record") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestTransitionService.approve(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/{id}/reject")
    @Operation(summary = "Reject WMS planning request")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> reject(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Request record") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestTransitionService.reject(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/{id}/close")
    @Operation(summary = "Close WMS planning request")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> close(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Request record") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestTransitionService.close(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/start-request/{id}")
    @Operation(summary = "Start workflow request for WMS planning request")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> startRequest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Locate") @RequestHeader(value = "Accept-Language", defaultValue = "vi") String locale,
            @Parameter(description = "Id of Request record") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.startRequest(RequestContext.of(cid, uid, locale), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/cancel-request")
    @Operation(summary = "Cancel workflow request for WMS planning request")
    @ActionMapping(action = {Permission.CANCEL, Permission.ADMIN})
    public ResponseEntity<?> cancelRequest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Workflow status transition code") @RequestParam(value = "status", required = false) Integer status,
            @Parameter(description = "Workflow status transition parameters") @RequestBody WorkflowRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.cancelRequest(RequestContext.of(cid, uid), status, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/finish-request")
    @Operation(summary = "Finish workflow request for WMS planning request (Approve/Reject)")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> finishRequest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Workflow status transition code") @RequestParam(value = "status") Integer status,
            @Parameter(description = "Workflow status transition parameters") @RequestBody WorkflowRequest request
    ) {
        try {
            wmsRequestService.finishRequest(RequestContext.of(cid, uid), status, request);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
