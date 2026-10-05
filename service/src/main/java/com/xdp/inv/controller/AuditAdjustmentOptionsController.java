package com.xdp.inv.controller;

import com.xdp.inv.dto.request.AuditAdjustmentOptionsRequest;
import com.xdp.inv.handler.transaction.adjust.AdjustAuditTransactionBusiness;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

/** API chon nguon rieng; khong thay doi danh sach kiem ke goc cua man hinh kiem ke. */
@RestController
@RequestMapping("/audit/adjustment")
@RequiredArgsConstructor
public class AuditAdjustmentOptionsController {
    private final AdjustAuditTransactionBusiness business;

    @PostMapping("/headers/search")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Operation(summary = "Chọn phiếu kiểm kê còn dòng điều chỉnh được",
            description = "Chỉ phiếu kiểm kê đã duyệt, đúng chiều ADJ-IN/ADJ-OUT và còn hạn mức. "
                    + "Hạn mức trừ cả nháp/mở lại, chờ duyệt và đã duyệt; hủy/từ chối không chiếm hạn mức. "
                    + "Phân trang page/size qua query string, page bắt đầu từ 0, size từ 1 đến 100; thứ tự ID tăng dần. "
                    + "Trả content, totalElements, totalPages và các trường phân trang chuẩn. "
                    + "Trả locationId/locationCode/locationName của header; phiếu cũ không có vị trí header trả null. "
                    + "Loại phiếu hết hạn mức trước khi phân trang và đếm tổng. Bộ lọc site/kho/vị trí/hàng/lô dùng chung với API chi tiết, hỗ trợ chọn nhiều ID/mã.")
    public ResponseEntity<?> headers(
            @Parameter(description = "ID công ty") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Người dùng") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody AuditAdjustmentOptionsRequest request, Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(business.findHeaderOptions(RequestContext.of(cid, uid), request, pageable));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
            content = @io.swagger.v3.oas.annotations.media.Content(
                    schema = @io.swagger.v3.oas.annotations.media.Schema(implementation = AuditAdjustmentOptionsRequest.class),
                    examples = @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Chọn nhiều nguồn và nhiều kho",
                            value = "{\"direction\":\"ADJ-OUT\",\"auditCodes\":[\"AUDIT-001\",\"AUDIT-002\"],"
                                    + "\"siteCodes\":[\"NM01\",\"NM02\"],\"warehouseCodes\":[\"WH01\",\"WH02\"],"
                                    + "\"itemCodes\":[\"ITEM01\",\"ITEM02\"],\"lotCodes\":[\"LOT01\",\"LOT02\"]}")))
    @PostMapping("/details/search")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Operation(summary = "Lấy chi tiết còn khả dụng của một hoặc nhiều phiếu kiểm kê",
            description = "Truyền direction và auditCodes (bắt buộc từ 1 đến 50 mã) trong JSON. "
                    + "Bộ lọc nhiều: siteIds/siteCodes, warehouseIds/warehouseCodes, locationIds/locationCodes, itemIds/itemCodes, lotIds/lotCodes (tối đa 100 mỗi danh sách). "
                    + "Trong từng cấp, ID đơn gộp với danh sách ID và ưu tiên trước mã; danh sách mã dùng mã chính xác, ưu tiên trước mã đơn. "
                    + "Bỏ trống hoặc [] không lọc; các cấp kết hợp AND, các giá trị trong cùng danh sách kết hợp OR. "
                    + "Trả refType/refHeaderCode/refCode/refId để đưa vào item.transactions cùng quantity và unit. "
                    + "remainingQuantity là hạn mức theo đơn vị kiểm kê; dòng hết hạn mức không hiển thị, dòng kéo một phần vẫn trả phần còn lại. "
                    + "Trả itemId/itemCode/itemName, siteId/siteCode/siteName, warehouseId/warehouseCode/warehouseName và locationId/locationCode/locationName theo lô. "
                    + "Không loại trừ phiếu đang sửa: dòng đã lưu của chính phiếu đó cũng chiếm hạn mức. "
                    + "Sửa số lượng dòng hiện có qua API update với id đã lưu. "
                    + "Trả toàn bộ dòng còn khả dụng của các phiếu đã chọn, thứ tự ID dòng tăng dần, không phân trang. "
                    + "Kết quả tra cứu không giữ chỗ; backend kiểm tra lại dưới khóa Redis lúc lưu/gửi duyệt/phê duyệt.")
    public ResponseEntity<?> details(
            @Parameter(description = "ID công ty") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Người dùng") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody AuditAdjustmentOptionsRequest request) {
        try {
            return ResponseUtils.handlerSuccess(business.findDetailOptions(RequestContext.of(cid, uid), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
