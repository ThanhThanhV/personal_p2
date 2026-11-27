package com.xdp.inv.controller;

import com.xdp.inv.dto.request.GoodsIssueTransactionSearch;
import com.xdp.inv.dto.request.InvRequest;
import com.xdp.inv.dto.request.TransferSourceAvailabilityRequest;
import com.xdp.inv.dto.request.TransferSourceBulkAvailabilityRequest;
import com.xdp.inv.dto.request.TransferSourceOptionsRequest;
import com.xdp.inv.dto.response.InvResponse;
import com.xdp.inv.dto.response.TransferSourceAvailabilityResponse;
import com.xdp.inv.dto.response.TransferSourceBulkAvailabilityResponse;
import com.xdp.inv.dto.response.TransferV2DetailResponse;
import com.xdp.inv.dto.search.InvHeaderSearch;
import com.xdp.inv.handler.export.ExportHandlerFactory;
import com.xdp.inv.handler.export.ExportRequest;
import com.xdp.inv.handler.import_data.dto.ImportRequest;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.handler.transaction.transfer.TransferSourceAvailabilityService;
import com.xdp.inv.service.GiProdIssueQueryService;
import com.xdp.inv.service.GrPoRefQueryService;
import com.xdp.inv.service.GrProdReceiptQueryService;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.SoldQuantityQueryService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.policy.utils.Permission;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.dto.search.GiProdIssueSearch;
import com.xdp.scm_inv.sdk.dto.search.GrProdReceiptSearch;
import com.xdp.scm_inv.sdk.dto.search.SoldQuantitySearch;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Parameters;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@RestController
@RequestMapping("/inv-header")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "InvHeaderController", description = "Inv Header Controller")
public class InvHeaderController {

    final InvHeaderService invHeaderService;
    final GrProdReceiptQueryService grProdReceiptQueryService;
    final GiProdIssueQueryService giProdIssueQueryService;
    final SoldQuantityQueryService soldQuantityQueryService;
    final TransferSourceAvailabilityService transferSourceAvailabilityService;

    /**
     * Kiểm mã qua repository theo company; dùng cơ chế tenant hiện có như các API Kho khác.
     */
    @PostMapping("/codes/existing")
    @Parameters(@Parameter(name = "Accept-Language", in = ParameterIn.HEADER,
            description = "Ngôn ngữ thông báo: en, vi hoặc lo",
            schema = @Schema(type = "string", allowableValues = {"en", "vi", "lo"}, defaultValue = "en")))
    @ActionMapping(action = Permission.VIEW)
    @Operation(operationId = "findExistingInventoryGrSources", summary = "Kiểm tra danh sách mã phiếu đã có trong Kho",
            description = "Từ 1 đến 200 mã trong company hiện tại. Phiếu đồng bộ từ GR giữ nguyên mã GR. "
                    + "Dùng cơ chế repository hiện có theo company. "
                    + "Kiểm tra code bằng repository hiện có, không lọc trạng thái phiếu. "
                    + "Lỗi DB/tenant không được coi là danh sách rỗng; PO phải dừng migration.")
    @ApiResponses({
            @ApiResponse(responseCode = "200",
                    description = "BaseResponse<Set<String>>: data là mã GR nguồn đã tồn tại; [] khi không có",
                    useReturnTypeSchema = true),
            @ApiResponse(responseCode = "400",
                    description = "CID hoặc danh sách mã không hợp lệ"),
            @ApiResponse(responseCode = "403", description = "Không có quyền VIEW")
    })
    @SuppressWarnings("unchecked")
    public ResponseEntity<BaseResponse<Set<String>>> existingGrSources(
            @Parameter(description = "CID dùng giới hạn dữ liệu khi kiểm danh sách mã", required = true,
                    example = "137")
            @RequestHeader("cid") Long companyId,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    description = "Mảng 1..200 mã GR, mỗi mã dài tối đa 50 ký tự",
                    content = @Content(array = @ArraySchema(minItems = 1, maxItems = 200,
                            schema = @Schema(type = "string", minLength = 1, maxLength = 50)),
                            examples = @ExampleObject(value = "[\"GR-PO-20261126-000001\"]")))
            @RequestBody Set<String> codes) {
        try {
            return ResponseUtils.handlerSuccess(migrationGrPoQueries().existingSources(companyId, codes));
        } catch (Exception failure) {
            return ResponseUtils.handlerException(failure);
        }
    }

    protected GrPoRefQueryService migrationGrPoQueries() {
        return StaticContextAccessor.getBean(GrPoRefQueryService.class);
    }

    private ExportHandlerFactory getExportHandlerFactory() {
        return StaticContextAccessor.getBean(ExportHandlerFactory.class);
    }

    @PostMapping
    @Operation(summary = "Create new invoice header")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload DTO") @Valid @RequestBody InvHeaderDTO dto
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.create(RequestContext.of(cid, uid), dto));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("create")
    @Operation(summary = "Tạo chứng từ kho V2, gồm TRANSFER",
            description =
                    "TRANSFER từ REQ-TRANSFER truyền header.refCode là mã request và mỗi dòng item.refId là ID dòng yêu cầu. "
                            + "Backend kế thừa nguồn WMS, refHeaderCode và kiểm tra lại allocation khi gửi duyệt. "
                            + "Điều chỉnh kiểm kê: header.type=AUDIT, header.transType=ADJ-IN hoặc ADJ-OUT; "
                            + "không chọn auditId/refCode ở header. Mỗi dòng item.transactions truyền refType=AUDIT, "
                            + "refHeaderCode là mã kiểm kê đã duyệt, refId là ID dòng kiểm kê, quantity dương và unit. "
                            +
                            "Hỗ trợ nhiều phiếu kiểm kê cùng chiều tăng/giảm; backend kế thừa hàng/lô/kho, giá và tài khoản Nợ/Có. "
                            + "item.showError=true trả lỗi theo checkId từng dòng; "
                            + "tổng lượng cùng refId không vượt phần còn lại. "
                            + "Mỗi hàng/site/kho/vị trí chỉ một dòng, khác lô/đơn vị/tham chiếu vẫn bị chặn (8423); "
                            +
                            "cấp kho trống vị trí tách khỏi từng vị trí cụ thể. Thiếu/đổi cấu hình giá bị chặn (5004/5005), "
                            + "thiếu tồn cấp giá bị chặn (5006), dữ liệu tồn/đơn vị không hợp lệ bị chặn (5007). "
                            +
                            "data.item.error=true nghĩa là rollback toàn bộ, không có dòng hoặc header được lưu riêng.")
    @ApiResponse(responseCode = "200", useReturnTypeSchema = true,
            description = "BaseResponse<InvResponse>; đọc data.item.error và infoMessages, không chỉ trạng thái HTTP")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<BaseResponse<InvResponse>> createV2(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Request") @Valid @RequestBody InvRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.createV2(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("validate")
    @Operation(summary = "Chạy thử tạo chứng từ kho V2 - không lưu",
            description = "Cùng payload và bộ validate với POST /inv-header/create nhưng không sinh mã, không lưu "
                    + "(rollback toàn bộ). Dùng cho hệ thống khác kiểm tra trước khi đẩy chứng từ, vd phiếu yêu cầu "
                    +
                    "nhập/xuất kho của mrp-service. Truyền item.showError=true để nhận lỗi theo checkId của từng dòng; "
                    + "lỗi header trả về như create.")
    @ApiResponse(responseCode = "200", useReturnTypeSchema = true,
            description = "BaseResponse<InvResponse>; chạy đủ kiểm tra rồi rollback, không trả ID/mã chứng từ đã lưu")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<BaseResponse<InvResponse>> validateV2(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Request") @Valid @RequestBody InvRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.validateV2(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update existing invoice header")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id,
            @Parameter(description = "Payload DTO") @Valid @RequestBody InvHeaderDTO dto
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.update(RequestContext.of(cid, uid), id, dto));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("update/{id}")
    @Operation(summary = "Cập nhật chứng từ kho V2, gồm TRANSFER",
            description = "Với TRANSFER tham chiếu REQ-TRANSFER, giữ header.refCode và refId của từng dòng; "
                    + "lotManaged=true phải chọn lot nguồn đích danh, lotManaged=false dùng AUTO. "
                    + "Điều chỉnh kiểm kê dùng tham chiếu ở từng dòng như API create; dòng sửa truyền id đã lưu, "
                    + "item.deleteIds chỉ định dòng xóa. Backend tính cả dòng cũ giữ lại khi kiểm tra hạn mức "
                    + "và loại trừ chính phiếu đang sửa để tránh tính hai lần. Kiểm trùng hàng/site/kho/vị trí "
                    + "trong payload và với dòng DB còn giữ; loại dòng đang sửa/xóa khỏi khóa cũ. Có lỗi theo dòng "
                    + "thì rollback toàn bộ và dừng trước chốt header/serial; "
                    + "sửa riêng header vẫn kiểm lại chi tiết DB.")
    @ApiResponse(responseCode = "200", useReturnTypeSchema = true,
            description = "BaseResponse<InvResponse>; data.item.error=true trả lỗi theo checkId và rollback toàn bộ")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<BaseResponse<InvResponse>> updateV2(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id,
            @Parameter(description = "Payload Request") @Valid @RequestBody InvRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.updateV2(RequestContext.of(cid, uid), id, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/create/cancel-document")
    @Operation(summary = "Create Cancel Document")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> createCancelDocument(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload IDs") @RequestBody Set<Long> ids
    ) {
        try {
            invHeaderService.createCancelDocument(RequestContext.of(cid, uid), ids, "cancel");
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}/enable")
    @Operation(summary = "Enable invoice header")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> enable(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.enable(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Disable invoice header")
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> disable(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.disable(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get invoice header by ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getById(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.getById(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/v2/{id}")
    @Operation(summary = "Get invoice header by ID V2")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByIdV2(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.findByIdV2(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/transfer/{id}")
    @Operation(
            summary = "Get TRANSFER detail by header ID",
            description = "Returns the TRANSFER header and transaction lines with source/target storage, accounting and lot pairs",
            responses = @ApiResponse(
                    responseCode = "200",
                    description = "TRANSFER detail",
                    content = @Content(schema = @Schema(implementation = TransferV2DetailResponse.class)))
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findTransferDetail(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "InvHeader ID of a TRANSFER document") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    invHeaderService.findTransferDetail(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/transfer/source-availability")
    @Operation(
            summary = "Get TRANSFER source availability for UI",
            description = "Supports progressive selection. With warehouse/location it returns one exact snapshot; "
                    + "with only item/site it returns the matching source list. Both forms include warehouse and lot "
                    + "availability, transferable quantity and unit conversions.",
            responses = @ApiResponse(
                    responseCode = "200",
                    description = "Exact TRANSFER source snapshot or progressive source list")
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getTransferSourceAvailability(
            @Parameter(description = "Id of Company")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody TransferSourceAvailabilityRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(transferSourceAvailabilityService.getAvailabilityForUi(
                    RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/transfer/source-availabilities")
    @Operation(
            summary = "Get multiple TRANSFER source availabilities for UI",
            description = "Accepts up to 200 source rows, preserves input order and returns detailed lots for every row",
            responses = @ApiResponse(
                    responseCode = "200",
                    description = "TRANSFER source availability list",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = TransferSourceAvailabilityResponse.class))))
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getTransferSourceAvailabilities(
            @Parameter(description = "Id of Company")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody List<@Valid TransferSourceAvailabilityRequest> requests
    ) {
        try {
            return ResponseUtils.handlerSuccess(transferSourceAvailabilityService.getAvailabilities(
                    RequestContext.of(cid, uid), requests));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/transfer/source-availabilities/bulk")
    @Operation(
            summary = "Get TRANSFER source availability summaries for a large document",
            description = "Accepts up to 10,000 exact source rows, resolves references in bulk, "
                    + "deduplicates storage sources and returns summary values without detailed lots. "
                    + "Invalid references are reported per row in infoMessages.",
            responses = @ApiResponse(
                    responseCode = "200",
                    description = "TRANSFER bulk source availability",
                    content = @Content(schema = @Schema(
                            implementation = TransferSourceBulkAvailabilityResponse.class)))
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getTransferSourceAvailabilitiesBulk(
            @Parameter(description = "Id of Company")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody TransferSourceBulkAvailabilityRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(transferSourceAvailabilityService.getBulkAvailabilities(
                    RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/transfer/source-options")
    @Operation(
            summary = "Find TRANSFER source options while UI selects item/warehouse/location",
            description = "Supports item only, warehouse only, item and warehouse without location, or location only. "
                    + "Returns exact storage combinations with warehouse balance, conversions and detailed lots.",
            responses = @ApiResponse(
                    responseCode = "200",
                    description = "TRANSFER source options",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = TransferSourceAvailabilityResponse.class))))
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getTransferSourceOptions(
            @Parameter(description = "Id of Company")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody TransferSourceOptionsRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(transferSourceAvailabilityService.getSourceOptions(
                    RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list/search")
    @Operation(summary = "Get all invoice headers with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getList(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody InvHeaderSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.search(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gr-prod-receipts")
    @Operation(
            summary = "Danh sach dong phieu nhap kho thanh pham/BTP tu san xuat (GR-PROD) trong ky - dung cho cum Gia thanh mrp-service")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Deprecated(since = "2026-09", forRemoval = true)
    public ResponseEntity<?> getGrProdReceipts(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @Valid @RequestBody GrProdReceiptSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(grProdReceiptQueryService.search(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gi-prod-issues")
    @Operation(
            summary = "Danh sach dong xuat kho NVL cho san xuat (GI-PROD) trong ky - dung cho cum Gia thanh mrp-service (RPT-04)")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Deprecated(since = "2026-09", forRemoval = true)
    public ResponseEntity<?> getGiProdIssues(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @Valid @RequestBody GiProdIssueSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(giProdIssueQueryService.search(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/sold-quantities")
    @Operation(summary = "SL da xuat ban (GI-SO) trong ky, gom theo item - dung cho cum Gia thanh mrp-service (B11a)")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getSoldQuantities(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @Valid @RequestBody SoldQuantitySearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(soldQuantityQueryService.search(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/goods-issues/transactions")
    @Operation(summary = "Danh sách phiếu xuất kho (GI) kèm dòng giao dịch",
            description = "Lọc theo ngày chứng từ trong khoảng [fromDate, toDate] và danh sách itemIds. "
                    + "Mỗi header chỉ trả các dòng transaction chứa item cần lọc; itemIds rỗng = lấy mọi item. "
                    + "Không bao gồm chứng từ hủy (refType = DOCUMENT-CANCEL); statuses rỗng = mọi trạng thái.")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getGoodsIssuesWithTransactions(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @Valid @RequestBody GoodsIssueTransactionSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    invHeaderService.findGoodsIssuesWithTransactions(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/count-task")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> countTask(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Param Transaction") @RequestParam(value = "transaction") String transaction
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.countTask(RequestContext.of(cid, uid), transaction));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/start-request/{id}")
    @Operation(summary = "Gửi duyệt chứng từ kho",
            description =
                    "Với điều chỉnh kiểm kê, kiểm tra lại nguồn đã duyệt, snapshot và hạn mức của toàn bộ dòng đã lưu. "
                            + "Hạn mức trừ lượng nháp/mở lại, đã duyệt và chờ duyệt của các phiếu khác; "
                            + "lỗi vượt có tham chiếu. "
                            +
                            "Mọi nghiệp vụ đều đọc lại cấu hình giá, trùng hàng/site/kho/vị trí và tồn cấp giá từ DB. "
                            + "Có lỗi thì chặn trước serial/giữ tồn/workflow, rollback toàn thao tác.")
    @ActionMapping(action = Permission.UPDATE)
    public ResponseEntity<?> startRequest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Locate") @RequestHeader(value = "Accept-Language",
                    defaultValue = "vi") String locale,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.startRequest(RequestContext.of(cid, uid, locale), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/cancel-request")
    @Operation(summary = "Hủy yêu cầu duyệt chứng từ kho",
            description =
                    "Xử lý theo trạng thái workflow hiện hành. Với điều chỉnh kiểm kê, khóa nguồn Redis đến khi kết thúc transaction "
                            + "để cập nhật trạng thái và giải phóng phần hạn mức chờ duyệt nhất quán.")
    @ActionMapping(action = {Permission.CANCEL, Permission.ADMIN})
    ResponseEntity<?> cancelRequest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Param Status") @RequestParam(value = "status", required = false) Integer status,
            @Parameter(description = "Payload Request") @RequestBody WorkflowRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    invHeaderService.cancelRequest(RequestContext.of(cid, uid), status, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/finish-request")
    @Operation(summary = "Hoàn tất workflow duyệt hoặc từ chối chứng từ kho",
            description =
                    "Với điều chỉnh kiểm kê, khi phê duyệt phải kiểm tra lại tham chiếu, snapshot, hạn mức và tồn kho "
                            +
                            "trước khi chạy tính toán kho/kế toán chung; khi từ chối, phần chờ duyệt không còn được tính vào hạn mức. "
                            + "AUDIT chỉ nhận trạng thái kết thúc 1 (phê duyệt), 3 (từ chối) hoặc 4 (hủy) "
                            + "từ phiếu đang chờ duyệt. "
                            + "Phê duyệt kiểm lại cấu hình, trùng dòng và tồn cấp giá trước callback/tính toán; "
                            + "kết quả item_site sai cấp bị chặn trước ghi batch, một lỗi rollback toàn thao tác.")
    @ActionMapping(action = Permission.UPDATE)
    public ResponseEntity<?> finishRequest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Param Status") @RequestParam(value = "status") Integer status,
            @Parameter(description = "Payload Request") @RequestBody WorkflowRequest request
    ) {
        try {
            invHeaderService.finishRequest(RequestContext.of(cid, uid), status, request);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/{id}/post-goods-issue")
    @Operation(summary = "Retry posting a released GI after its Picking executions are complete")
    @ActionMapping(action = Permission.UPDATE)
    public ResponseEntity<?> postGoodsIssue(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    invHeaderService.postReleasedGoodsIssueIfReady(
                            RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/import-data")
    @ActionMapping(action = Permission.CREATE)
    @Operation(
            operationId = "importInventoryDocuments",
            summary = "Import phiếu kho",
            description = "Hỗ trợ GR, GI, TRANSFER, GI-MATERIAL, GR-MATERIAL và GR-PROD. "
                    + "Min/Max tính tổng tồn toàn công ty ở cấp kho: GI kiểm tồn sau xuất < Min, GR kiểm tồn sau nhập > Max. "
                    + "Bằng ngưỡng được phép; TRANSFER nội bộ không làm giảm tổng tồn công ty. "
                    + "BLOCK trả lỗi quantity theo checkId, WARN cho phép lưu kèm data.stockLimit. "
                    + "Các luồng sản xuất được khóa theo lệnh sản xuất, đối soát MRP và kiểm tra "
                    + "số lượng khả dụng trước khi ghi dữ liệu. Mỗi phiếu kiểm trùng hàng/site/kho/vị trí riêng; "
                    + "dòng trùng nhận errors.transactions theo checkId gốc, field=item. success=false không ghi "
                    + "toàn batch; successCount khi đó chỉ là số đối tượng đã kiểm hợp lệ. Kiểm lại cấu hình giá, "
                    + "tồn item_site và ảnh DB trước ghi header. Hiện không có handler import ADJ/kiểm kê."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", useReturnTypeSchema = true,
                    description = "BaseResponse<ImportResult>; đọc data.success/data.errors để biết batch được lưu "
                            + "hay bị từ chối"),
            @ApiResponse(responseCode = "400", description = "Payload hoặc loại import không hợp lệ"),
            @ApiResponse(responseCode = "500", description = "Lỗi hệ thống hoặc dịch vụ tham chiếu")
    })
    public ResponseEntity<BaseResponse<ImportResult>> importData(
            @Parameter(description = "ID công ty", example = "137", required = true)
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "ID người gọi", example = "system")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Loại import và danh sách phiếu kho",
                    required = true,
                    content = @Content(schema = @Schema(implementation = ImportRequest.class)))
            @Valid @RequestBody ImportRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.importData(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/export")
    @Operation(
            summary = "Xuất danh sách chứng từ kho",
            description = "Xuất dữ liệu Header/Transaction theo bộ lọc. Danh sách Serial không được nhúng vào kết quả này; dùng POST /serial/export hoặc POST /serial/export-by-header để xuất Serial.")
    public ResponseEntity<?> importFromList(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody InvHeaderSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.export(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/export-data")
    @Operation(
            summary = "Kết xuất chứng từ kho theo mẫu",
            description = "Tạo file chứng từ từ Header/Transaction/Lot theo mẫu GR, GI hoặc TRANSFER. Serial được kết xuất riêng qua POST /serial/export-by-header.")
    @ActionMapping(action = Permission.CREATE)
    public ResponseEntity<?> exportData(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Request") @RequestBody ExportRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    getExportHandlerFactory().exportData(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/action/attachment")
    @ActionMapping(action = Permission.UPDATE)
    protected ResponseEntity<?> actionAttachmentGR(@RequestHeader Long cid
            , @RequestHeader String uid
            , @RequestBody Map<String, Object> data) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.actionAttachment(cid, uid, data));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

}
