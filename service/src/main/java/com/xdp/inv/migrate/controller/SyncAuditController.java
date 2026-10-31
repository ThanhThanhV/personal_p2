package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.dto.syncaudit.GrPoSyncAuditRequest;
import com.xdp.inv.migrate.dto.syncaudit.SyncAuditSearchRequest;
import com.xdp.inv.migrate.service.syncaudit.GrPoSyncAuditService;
import com.xdp.inv.migrate.service.syncaudit.SyncAuditService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/migrate-data/sync-audit")
@Tag(name = "Migration — Tra soát đồng bộ đa nghiệp vụ",
        description = "Chỉ đọc log và đối chiếu nguồn; không tự retry, duyệt hoặc sửa phiếu.")
@RegisterReflectionForBinding({SyncAuditSearchRequest.class, GrPoSyncAuditRequest.class})
@ApiResponses(@ApiResponse(responseCode = "400",
        description = "Bộ lọc không hợp lệ hoặc không đọc được nguồn; "
                + "envelope success=false, message mô tả vị trí lỗi."))
public class SyncAuditController {

    private static final String LOG_PAGE_EXAMPLE = """
            {"success":true,"code":0,"data":{"content":[
              {"log_id":123,"log_code":"GR-01","code":"GR-01","type":"GR-PO",
               "raw_type":"GR-PO","raw_state":"SUCCESS","state":"SUCCESS","method":"SyncTransactionService.processSync",
               "create_date":"2026-10-31T08:00:00Z","start_date":"2026-10-31T08:00:00Z",
               "end_date":"2026-10-31T08:00:02Z","time_sync":2,
               "document_status":null,"attempt_count":11,"error_count":10,"success_count":1,
               "is_latest":true,"message_error":null}],
              "summary":{"SUCCESS":1,"APPROVED":0,"ERROR":0,"FAILED":0,"INIT":0,"UNKNOWN":0},
              "page":0,"size":50,"totalElements":1,"totalPages":1}}
            """;

    private final SyncAuditService service;
    private final GrPoSyncAuditService grPoService;

    @PostMapping("/search")
    @ApiResponse(responseCode = "200", description = "Một dòng cho mỗi loại/mã. "
            + "code là mã nghiệp vụ đã resolve; log_code giữ mã gốc trong log. "
            + "document_status enrich cho kiểm kê/phiếu Kho; summary đếm nhóm mới nhất trước lọc states.",
            content = @Content(mediaType = "application/json", examples = @ExampleObject(value = LOG_PAGE_EXAMPLE)))
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Danh sách kết quả mới nhất của từng mã và loại nghiệp vụ",
            description = "Mỗi cặp loại/mã trả một lượt mới nhất theo create_date DESC NULLS LAST, id DESC. "
                    + "Lỗi cũ không ghi đè thành công mới; không ưu tiên SUCCESS nếu lượt mới nhất là ERROR/INIT. "
                    + "GR_PO và GR-PO là cùng loại. Kiểm kê AUDIT tra bằng mã hoặc ID phiếu. "
                    + "Log duyệt GR/GI được gom về trans_type của phiếu Kho đã xác minh; "
                    + "raw_type giữ loại log gốc. Log GL giữ riêng. "
                    + "Lọc ngày/trạng thái sau khi chọn lượt mới nhất; summary trước lọc trạng thái. "
                    + "Có attempt_count/error_count/success_count; phân trang DB tối đa 500 dòng. "
                    + "Log lỗi status=0 vẫn được đọc. Không đối chiếu PO tại endpoint này.")
    public ResponseEntity<?> search(
            @Parameter(description = "Công ty trong phạm vi xác thực hiện hành")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Người dùng") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody(required = false) SyncAuditSearchRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.search(RequestContext.of(cid, uid), request));
        } catch (Exception failure) {
            log.error("Sync audit search failed: companyId={}", cid, failure);
            return ResponseUtils.handlerException(failure);
        }
    }

    @PostMapping("/history")
    @ApiResponse(responseCode = "200", description = "Cùng cấu trúc row như search, nhưng mỗi dòng là một lần xử lý. "
            + "is_latest xét trên toàn lịch sử của loại/mã, không xét riêng trang hoặc bộ lọc. "
            + "attempt_count/error_count/success_count vẫn tính toàn lịch sử; summary đếm các lượt trong khoảng ngày.",
            content = @Content(mediaType = "application/json", examples = @ExampleObject(value = LOG_PAGE_EXAMPLE)))
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Lịch sử đầy đủ các lần xử lý của những mã đã chọn",
            description = "Bắt buộc codes (1–500); types tùy chọn để phân biệt mã trùng giữa các loại. "
                    + "Trả các lượt thành công/lỗi/đang xử lý, mới nhất trước, có is_latest. "
                    + "Lọc trạng thái/ngày không thay đổi is_latest. Tối đa 500 dòng/trang, totalElements "
                    + "cho phép đọc hết lịch sử. message_error chỉ trả thông báo lỗi nghiệp vụ; "
                    + "SQL/stack trace/credential và payload kết quả SUCCESS không trả ra client.")
    public ResponseEntity<?> history(
            @Parameter(description = "Công ty trong phạm vi xác thực hiện hành")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Người dùng") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody SyncAuditSearchRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.history(RequestContext.of(cid, uid), request));
        } catch (Exception failure) {
            log.error("Sync audit history failed: companyId={}", cid, failure);
            return ResponseUtils.handlerException(failure);
        }
    }

    @GetMapping("/types")
    @ApiResponse(responseCode = "200", description = "Danh mục loại có phân trang.",
            content = @Content(mediaType = "application/json", examples = @ExampleObject(value = """
                    {"success":true,"code":0,"data":{"content":[
                      {"type":"AUDIT","attempt_count":15,"latest_create_date":"2026-10-31T08:00:00Z"}],
                      "page":0,"size":50,"totalElements":1,"totalPages":1}}
                    """)))
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Các loại log thực tế của công ty",
            description = "Trả content gồm type, attempt_count, latest_create_date và metadata phân trang; "
                    + "page từ 0, size 1–500. Nhận diện cả loại mới, không hard-code "
                    + "danh sách GR/GI/kiểm kê. Không trả dữ liệu của công ty khác.")
    public ResponseEntity<?> types(
            @Parameter(description = "Công ty trong phạm vi xác thực hiện hành")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Người dùng") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Trang bắt đầu từ 0") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Số loại mỗi trang, tối đa 500") @RequestParam(defaultValue = "50") int size
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.types(RequestContext.of(cid, uid), page, size));
        } catch (Exception failure) {
            log.error("Sync audit types failed: companyId={}", cid, failure);
            return ResponseUtils.handlerException(failure);
        }
    }

    @PostMapping("/gr-po")
    @ApiResponse(responseCode = "200", description = "Đối chiếu nguồn PO/phiếu INV/log. "
            + "sourceNotFoundCodes là mã không có trong tập GR PO đủ điều kiện đã duyệt, "
            + "không khẳng định mã không tồn tại. issues báo lệch marker hoặc log thành công nhưng thiếu phiếu.",
            content = @Content(mediaType = "application/json", examples = @ExampleObject(value = """
                    {"success":true,"code":0,"data":{"content":[
                      {"code":"GR-01","po_id":1,"po_sync_marker":true,"sync_auto":true,
                       "inv_header_id":2,"inv_status":1,"inventory_approved":true,
                       "log_id":3,"log_type":"GR","log_state":"SUCCESS","log_method":"finishRequest",
                       "log_create_date":"2026-10-31T08:00:00Z","message_error":null,
                       "sync_state":"SYNCED","can_sync_again":false,"suggested_action":null,"issues":[]}],
                      "summary":{"NOT_IN_INV":0,"SYNC_ERROR":0,"SYNC_PENDING":0,"SYNCED":1},
                      "page":0,"size":50,"totalElements":1,"totalPages":1,"sourceNotFoundCodes":[]}}
                    """)))
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Đối chiếu GR đã duyệt bên PO với phiếu Kho và lượt đồng bộ mới nhất",
            description = "Giữ nguồn/query GR-PO trước đây: PO chỉ đọc qua SDK; nhận codes hoặc toàn nguồn "
                    + "đã duyệt, bỏ GI-RET, phiếu INV manual và marker nguồn khác mã. INV đọc receipt/log "
                    + "theo tập bằng hai query, không gọi DB theo từng mã. Log chọn bằng create_date rồi id. "
                    + "SYNCED chỉ chứng minh có phiếu INV; inventory_approved/inv_status và po_sync_marker "
                    + "trả riêng. INIT/loại trạng thái chưa rõ trả SYNC_PENDING, không báo thành công. "
                    + "Mặc định chỉ hiện NOT_IN_INV/SYNC_ERROR/SYNC_PENDING; truyền states để xem SYNCED. "
                    + "fromDate/toDate là ngày chứng từ PO, khác bộ lọc ngày tạo log của search/history.")
    public ResponseEntity<?> grPo(
            @Parameter(description = "Công ty trong phạm vi xác thực hiện hành")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Người dùng") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody(required = false) GrPoSyncAuditRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(grPoService.search(RequestContext.of(cid, uid), request));
        } catch (Exception failure) {
            log.error("Sync audit GR-PO reconciliation failed: companyId={}", cid, failure);
            return ResponseUtils.handlerException(failure);
        }
    }
}
