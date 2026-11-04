package com.xdp.inv.controller;

import com.xdp.inv.service.ProductionCostService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.dto.ProductionCostUpdateResult;
import com.xdp.scm_inv.sdk.dto.request.ProductionCostUpdateRequest;
import com.xdp.scm_inv.sdk.utils.ProductionCostValidation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.SchemaProperty;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Biên REST cho MRP gửi giá đến muộn; tenant/quyền theo cơ chế chung của Inventory. */
@RestController
@RequestMapping("/inv-header")
@RequiredArgsConstructor
@RegisterReflectionForBinding(ProductionCostUpdateResult.class)
@Tag(name = "Production costs", description = "Bổ sung giá nhập sản xuất đã phê duyệt")
public class ProductionCostController {

    private final ProductionCostService service;

    @PostMapping("/production-costs")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    @Operation(summary = "Bổ sung giá GR-PROD đã duyệt theo lô",
            description = "Body là mảng tối đa 100 selector và tổng 1000 dòng giá; tối đa 500 kết quả chọn phiếu, "
                    + "10000 dòng phiếu được đọc. Chọn bằng invHeaderCode hoặc productionOrderId/productionOrderCode; "
                    + "các selector cùng truyền kết hợp AND. Đối chiếu refId và prdOrdId/prdOrdCode nếu có. "
                    + "refType tùy chọn: bỏ trống thì tự tìm loại nguồn trong các dòng khớp phiếu/LSX; "
                    + "dòng legacy thiếu ref_type vẫn được tìm theo phiếu/refId/LSX khi không nhập nhằng. "
                    + "ref_type dòng thiếu thì đối chiếu từ header; prdOrdId/prdOrdCode có thể null. "
                    + "nhiều loại phù hợp thì báo PROD_COST_012, cần truyền rõ refType hoặc thu hẹp LSX. "
                    + "Chỉ GR / GR-PROD / status=1, chưa hủy và không có yêu cầu hủy còn hiệu lực; "
                    + "chỉ sửa unitCost IS NULL. "
                    + "Snapshot giá cũ và row gốc được lưu trước sửa; thành tiền = quantity × unitCost, "
                    + "HALF_UP 6 số; tổng phiếu gồm toàn bộ dòng. Một lỗi rollback toàn lô. "
                    + "Cập nhật amount cả Nợ/Có actual bằng thành tiền dòng, giữ tài khoản/COA/SOB/dimension. "
                    + "Snapshot kế toán chụp trước sửa; thiếu cặp hoặc cần phân bổ lô thì báo PROD_COST_013. "
                    + "Gửi lại cùng giá bổ sung kế toán thiếu từ bản cũ; cả hai đã đúng thì no-op. "
                    + "Chỉ cập nhật inv_transaction, inv_header và inv_accounting; "
                    + "không tính WAC, không sửa lô/history/ledger hoặc GL. "
                    + "Lỗi nghiệp vụ nêu phiếu, LSX, mã/tên hàng nếu tìm thấy và vấn đề cần xử lý trên một dòng, "
                    + "ngăn cách dấu phẩy. Nhiều lỗi trong cùng pha kiểm tra trả PROD_COST_014 và danh sách "
                    + "gạch đầu dòng, mỗi lỗi một dòng; chưa ghi nhận thay đổi nào trong lô.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Envelope chuẩn Inventory; data là mảng "
                    + "ProductionCostUpdateResult "
                    + "(invHeaderCode, updatedTransactions, unchangedTransactions, "
                    + "updatedAccountingRows, totalAmount).",
                    content = @Content(mediaType = "application/json", schema = @Schema(type = "object"),
                            schemaProperties = {
                                    @SchemaProperty(name = "success", schema = @Schema(type = "boolean")),
                                    @SchemaProperty(name = "data", array = @ArraySchema(
                                            schema = @Schema(implementation = ProductionCostUpdateResult.class)))
                            })),
            @ApiResponse(responseCode = "400", description = "Payload không hợp lệ hoặc vi phạm điều kiện nghiệp vụ."),
            @ApiResponse(responseCode = "403", description = "Không có quyền cập nhật chứng từ kho.")
    })
    public ResponseEntity<?> updateCosts(
            @Parameter(description = "ID công ty theo context đã xác thực") @RequestHeader(name = "cid") Long cid,
            @Parameter(description = "Người thao tác") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @ArraySchema(minItems = 1, maxItems = ProductionCostUpdateRequest.MAX_REQUESTS,
                    schema = @Schema(implementation = ProductionCostUpdateRequest.class))
            @RequestBody List<ProductionCostUpdateRequest> requests) {
        try {
            // Use case validate cả REST/SDK với cùng message có vị trí phiếu/dòng; không để Bean Validation
            // chặn trước rồi trả lỗi field chung chung, mất ngữ cảnh lô và tham chiếu người dùng cần sửa.
            return ResponseUtils.handlerSuccess(service.updateCosts(RequestContext.of(cid, uid), requests));
        } catch (DataAccessException failure) {
            // Giữ nguyên nguyên nhân trong log nhưng không đưa SQL/schema của JDBC vào response công khai.
            BusinessException businessFailure = new BusinessException(ProductionCostValidation.DATABASE_FAILED);
            businessFailure.initCause(failure);
            return ResponseUtils.handlerException(businessFailure);
        } catch (Exception failure) {
            return ResponseUtils.handlerException(failure);
        }
    }
}
