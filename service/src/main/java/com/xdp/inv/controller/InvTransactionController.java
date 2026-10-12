package com.xdp.inv.controller;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.xdp.inv.service.InvTransactionService;
import com.xdp.inv.service.PrdMatIssueQueryService;
import com.xdp.inv.service.PrdMatCommitmentQueryService;
import com.xdp.inv.service.PrdProdCommitmentQueryService;
import com.xdp.inv.service.PrdProdReceiptQueryService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.dto.AdjustTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.dto.search.PrdMatCommitmentSearch;
import com.xdp.scm_inv.sdk.dto.search.PrdMatIssueSearch;
import com.xdp.scm_inv.sdk.dto.search.PrdProdCommitmentSearch;
import com.xdp.scm_inv.sdk.dto.search.PrdProdReceiptSearch;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/inv-transaction")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "InvTransactionController", description = "Inv Transaction Controller")
public class InvTransactionController {

    final InvTransactionService invTransactionService;
    final PrdMatIssueQueryService prdMatIssueQueryService;
    final PrdMatCommitmentQueryService prdMatCommitmentQueryService;
    final PrdProdCommitmentQueryService prdProdCommitmentQueryService;
    final PrdProdReceiptQueryService prdProdReceiptQueryService;

    @PostMapping("/production-product-receipts")
    @Operation(
            operationId = "getProductionProductReceipts",
            summary = "Tra cứu dòng nhập thành phẩm theo lệnh sản xuất",
            description = "Đọc các dòng GR-PROD đã ghi sổ từ prd_inv_ref, trả số lượng theo "
                    + "đơn vị cơ sở để MRP đối soát và tính giá thành; dòng đảo DOCUMENT-CANCEL "
                    + "được dùng để xác định chứng từ đã hủy.")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getProductionProductReceipts(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody PrdProdReceiptSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    prdProdReceiptQueryService.search(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/production-product-commitments")
    @Operation(
            operationId = "getProductionProductCommitments",
            summary = "Tổng hợp cam kết nhập thành phẩm sản xuất",
            description = "MRP dùng kết quả để tính số lượng còn được nhập của GR-PROD. "
                    + "NEW/PENDING được tổng hợp từ inv_transaction; APPROVED và dòng đảo "
                    + "DOCUMENT-CANCEL được tổng hợp từ prd_inv_ref.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Tổng hợp cam kết thành công"),
            @ApiResponse(responseCode = "400", description = "Danh sách lệnh sản xuất không hợp lệ"),
            @ApiResponse(responseCode = "500", description = "Lỗi hệ thống hoặc cơ sở dữ liệu")
    })
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getProductionProductCommitments(
            @Parameter(name = "cid", in = ParameterIn.HEADER, required = true,
                    description = "ID công ty", example = "137")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(name = "uid", in = ParameterIn.HEADER,
                    description = "ID người gọi", example = "system")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Danh sách lệnh sản xuất và phiếu kho cần loại khỏi phép tổng hợp",
                    required = true,
                    content = @Content(schema = @Schema(implementation = PrdProdCommitmentSearch.class)))
            @Valid @RequestBody PrdProdCommitmentSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    prdProdCommitmentQueryService.summarize(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/production-material-commitments")
    @Operation(
            operationId = "getProductionMaterialCommitments",
            summary = "Tổng hợp cam kết xuất và nhập trả NVL sản xuất",
            description = "MRP dùng kết quả để tính availableQuantity cho GI-MATERIAL và "
                    + "returnableQuantity cho GR-MATERIAL. NEW/PENDING được tổng hợp từ "
                    + "inv_transaction; APPROVED và dòng đảo DOCUMENT-CANCEL được tổng hợp "
                    + "từ prd_inv_ref."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Tổng hợp cam kết thành công"),
            @ApiResponse(responseCode = "400", description = "Danh sách lệnh sản xuất không hợp lệ"),
            @ApiResponse(responseCode = "500", description = "Lỗi hệ thống hoặc cơ sở dữ liệu")
    })
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getProductionMaterialCommitments(
            @Parameter(name = "cid", in = ParameterIn.HEADER, required = true,
                    description = "ID công ty", example = "137")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(name = "uid", in = ParameterIn.HEADER,
                    description = "ID người gọi", example = "system")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Danh sách lệnh sản xuất và phiếu kho cần loại khỏi phép tổng hợp",
                    required = true,
                    content = @Content(schema = @Schema(implementation = PrdMatCommitmentSearch.class)))
            @Valid @RequestBody PrdMatCommitmentSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    prdMatCommitmentQueryService.summarize(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/production-material-issues")
    @Operation(
            summary = "Tra cứu dòng xuất nguyên vật liệu theo lệnh sản xuất",
            description = "Đọc các dòng GI-MATERIAL đã ghi sổ từ prd_inv_ref; phục vụ MRP "
                    + "đối soát và tính giá thành. Dòng đảo DOCUMENT-CANCEL được dùng để xác định "
                    + "chứng từ đã hủy, không sử dụng liên kết legacy ở inv_header."
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getProductionMaterialIssues(
            @Parameter(description = "ID công ty")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "ID người gọi")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Khoảng thời gian và nguyên vật liệu cần tra cứu")
            @Valid @RequestBody PrdMatIssueSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    prdMatIssueQueryService.search(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/process-save/{invHeaderId}")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> processSave(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable InvHeaderId") @PathVariable("invHeaderId") Long invHeaderId,
            @Parameter(description = "Payload Request") @Valid @RequestBody TransactionRequest<InvTransactionDTO> request
    ) {
        try {
            return ResponseUtils.handlerSuccess(invTransactionService.processSave(RequestContext.of(cid, uid), invHeaderId, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/calculate-adjust")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> calculateAdjust(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload DTO") @Valid @RequestBody AdjustTransactionDTO dto
    ) {
        try {
            return ResponseUtils.handlerSuccess(invTransactionService.calculateAdjust(RequestContext.of(cid, uid), dto));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get item transaction by ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findById(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(invTransactionService.getById(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/inv-header/{invHeaderId}")
    @Operation(summary = "Get all item transactions by invoice header")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByInvHeader(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable InvHeaderId") @PathVariable("invHeaderId") Long invHeaderId
    ) {
        try {
            return ResponseUtils.handlerSuccess(invTransactionService.findByInvHeader(RequestContext.of(cid, uid), invHeaderId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/by-headers")
    @Operation(summary = "Get all item transactions by list of invoice headers")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByInvHeaders(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody List<Long> invHeaderIds
    ) {
        try {
            Set<Long> headerSet = invHeaderIds != null ? new HashSet<>(invHeaderIds) : Collections.emptySet();
            return ResponseUtils.handlerSuccess(invTransactionService.findByInvHeaders(RequestContext.of(cid, uid), headerSet));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/item/{itemCode}")
    @Operation(summary = "Get all item transactions by item ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByItemCode(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Item Code") @PathVariable("itemCode") String itemCode
    ) {
        try {
            return ResponseUtils.handlerSuccess(invTransactionService.findByItemCode(RequestContext.of(cid, uid), itemCode));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/inv-header/{invHeaderId}/search")
    @Operation(summary = "Get all item transactions by invoice header with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getInvHeaderBySearch(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable InvHeaderId") @PathVariable Long invHeaderId,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(invTransactionService.getInvHeaderBySearch(RequestContext.of(cid, uid), invHeaderId, search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/inv-header/{invHeaderId}/list")
    @Operation(summary = "Get all item transactions by invoice header with status filter",
            description = "lotId/lotCode là LotMaster thực tế sau khi sinh lô. useManualLot cho biết "
                    + "snapshot AUTO/MANUAL; selectedLotCatalogId/selectedLotCatalogCode chỉ có với MANUAL "
                    + "và vẫn được trả khi phiếu nháp chưa sinh LotMaster. "
                    + "itemSerialRequired/itemSerialSupplierRequired trả policy Item để UI hiển thị tab serial.")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getInvHeaderByList(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable InvHeaderId") @PathVariable Long invHeaderId,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(invTransactionService.getInvHeaderByList(RequestContext.of(cid, uid), invHeaderId, search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/item/{itemCode}/search")
    @Operation(summary = "Get all item transactions by item ID with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getAllByItemCode(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ItemCode") @PathVariable String itemCode,
            @Parameter(description = "Param Keyword") @RequestParam(value = "keyword", defaultValue = "#") String keyword,
            @Parameter(description = "Param Status") @RequestParam(name = "status", defaultValue = "-1") Integer status,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(invTransactionService.getAllByItemCode(RequestContext.of(cid, uid), itemCode, keyword, status, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/list/search")
    @Operation(summary = "Get all item transactions with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getList(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Param Keyword") @RequestParam(value = "keyword", defaultValue = "#") String keyword,
            @Parameter(description = "Param Status") @RequestParam(name = "status", defaultValue = "-1") Integer status,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(invTransactionService.getAll(RequestContext.of(cid, uid), keyword, status, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list-by/ref-code")
    @Operation(summary = "Get all item transactions with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getListByRefCode(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(invTransactionService.getListByRefCode(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/get-quantity-summary")
    @Operation(summary = "Get all item transactions with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getQuantitySummary(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(invTransactionService.getQuantitySummary(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/invoice-no")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByInvoiceNo(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable InvHeaderId") @RequestParam("invoiceNo") String invoiceNo
    ) {
        try {
            return ResponseUtils.handlerSuccess(invTransactionService.findByInvoiceNo(RequestContext.of(cid, uid), invoiceNo));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
