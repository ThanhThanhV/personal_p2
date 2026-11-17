package com.xdp.inv.controller;

import com.xdp.inv.dto.request.ActualReceiptQuantityRequest;
import com.xdp.inv.dto.request.InvReceiptForInvoiceSearch;
import com.xdp.inv.dto.request.InvRefUsageRequestDTO;
import com.xdp.inv.service.InvReceiptReferenceService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;

@Slf4j
@RestController
@RequiredArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE, makeFinal = true)
@Tag(name = "InvReceiptReferenceController", description = "API tham chiếu phiếu nhập kho mua hàng cho Hóa đơn mua hàng")
public class InvReceiptReferenceController {

    InvReceiptReferenceService service;

    @PostMapping("/inv-header/list-for-ap-invoice")
    @Operation(summary = "Tìm danh sách phiếu nhập kho mua hàng đã duyệt còn số lượng chưa lập hóa đơn")
    @ActionMapping(action = Permission.VIEW)
    public ResponseEntity<?> searchForInvoice(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody InvReceiptForInvoiceSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.searchForInvoice(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/inv-header/list-for-ar-invoice")
    @Operation(summary = "Tìm danh sách phiếu xuất kho bán hàng đã duyệt còn số lượng chưa lập hóa đơn")
    @ActionMapping(action = Permission.VIEW)
    public ResponseEntity<?> searchIssueForInvoice(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody InvReceiptForInvoiceSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.searchIssueForInvoice(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/inv-issue-ref-usage/process-save")
    @Operation(summary = "Ghi nhận/kiểm tra số lượng sử dụng từ phiếu xuất kho khi lập/gửi duyệt hóa đơn bán hàng")
    @ActionMapping(action = {Permission.CREATE, Permission.UPDATE})
    public ResponseEntity<?> processSaveIssueUsage(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody List<InvRefUsageRequestDTO> requests
    ) {
        try {
            service.processSaveIssueUsage(RequestContext.of(cid, uid), requests);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/inv-issue-ref-usage/process-cancel")
    @Operation(summary = "Hủy số lượng sử dụng phiếu xuất kho khi hủy duyệt hoặc từ chối hóa đơn bán hàng")
    @ActionMapping(action = {Permission.UPDATE, Permission.CANCEL})
    public ResponseEntity<?> processCancelIssueUsage(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody List<InvRefUsageRequestDTO> requests
    ) {
        try {
            service.processCancelIssueUsage(RequestContext.of(cid, uid), requests);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/inv-ref-usage/process-save")
    @Operation(summary = "Ghi nhận/kiểm tra số lượng sử dụng từ phiếu nhập kho khi lập/gửi duyệt hóa đơn")
    @ActionMapping(action = {Permission.CREATE, Permission.UPDATE})
    public ResponseEntity<?> processSaveUsage(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody List<InvRefUsageRequestDTO> requests
    ) {
        try {
            service.processSaveUsage(RequestContext.of(cid, uid), requests);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/inv-ref-usage/process-cancel")
    @Operation(summary = "Hủy số lượng sử dụng phiếu nhập kho khi hủy duyệt hoặc xóa hóa đơn")
    @ActionMapping(action = {Permission.UPDATE, Permission.CANCEL})
    public ResponseEntity<?> processCancelUsage(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody List<InvRefUsageRequestDTO> requests
    ) {
        try {
            service.processCancelUsage(RequestContext.of(cid, uid), requests);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/inv-header/actual-receipt-quantities")
    @Operation(summary = "Lấy số lượng nhập kho thực tế cho các dòng hóa đơn tham chiếu INV/GR/PO")
    @ActionMapping(action = Permission.VIEW)
    public ResponseEntity<?> getActualReceiptQuantities(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody ActualReceiptQuantityRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getActualReceiptQuantities(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/inv-ref-usage/invoices-by-inv-codes")
    @Operation(summary = "Lấy danh sách mã hóa đơn liên kết theo mã phiếu nhập kho (INV)")
    @ActionMapping(action = Permission.VIEW)
    public ResponseEntity<?> findInvoicesByInvCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody Set<String> invCodes
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.findInvoicesByInvCodes(RequestContext.of(cid, uid), invCodes));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/inv-ref-usage/inv-codes-by-invoices")
    @Operation(summary = "Lấy Map mã phiếu nhập kho (INV) theo từng mã hóa đơn (INVOICE)")
    @ActionMapping(action = Permission.VIEW)
    public ResponseEntity<?> findInvCodesByInvoices(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody Set<String> invoiceCodes
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.findInvCodesByInvoices(RequestContext.of(cid, uid), invoiceCodes));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/inv-transaction/by-ids")
    @Operation(summary = "Lấy thông tin các dòng phiếu nhập kho theo danh sách ID")
    @ActionMapping(action = Permission.VIEW)
    public ResponseEntity<?> getReceiptTransactionsByIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody List<Long> ids
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getReceiptTransactionsByIds(RequestContext.of(cid, uid), ids));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
