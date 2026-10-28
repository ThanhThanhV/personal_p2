package com.xdp.inv.controller;

import com.xdp.inv.service.AllocationCommandService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("item-warehouse-allocation")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "ItemWarehouseAllocationController", description = "Item Warehouse Allocation Controller")
public class ItemWarehouseAllocationController {

    final AllocationCommandService service;

    @PostMapping("/process/so/{policy}")
    @Operation(
            summary = "Giữ tồn cấp kho cho SO",
            description = "AUTO kiểm tồn cấp kho khớp hàng/Site/kho và đơn vị; "
                    + "không dùng cờ cấu hình vị trí thay kết quả kiểm tồn. "
                    + "Kiểm dưới khóa, chặn giữ trùng và thiếu/lệch tồn trước ghi batch. "
                    + "Mỗi dòng cần headerId/headerCode, id/code, itemCode/siteCode/warehouseCode, quantity/unit. "
                    + "Thành công trả BaseResponse code=0, không có data; lỗi phải dừng gửi duyệt SO. "
                    + "NONE/MANUAL là no-op; SO không gọi endpoint này nếu không giữ hàng. "
                    + "Lệnh AUTO không tự retry sau timeout vì kết quả ghi Kho có thể đã thành công."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "BaseResponse code=0, không có data; "
                    + "caller phải kiểm code, không chỉ HTTP status",
                    content = @Content(schema = @Schema(implementation = BaseResponse.class))),
            @ApiResponse(responseCode = "400", description = "Sai master/phạm vi/đơn vị, nhà máy dừng, "
                    + "thiếu tồn, số dư lệch hoặc nguồn đã có giữ; message nêu SO/dòng/hàng/kho/lượng",
                    content = @Content(schema = @Schema(implementation = BaseResponse.class)))
    })
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> processSO(
            @Parameter(description = "Company của toàn batch giữ SO", example = "137")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Người thực hiện dùng cho audit", example = "sales-user")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Chính sách giữ; luồng SO mới chỉ gọi AUTO",
                    schema = @Schema(allowableValues = {"AUTO", "NONE", "MANUAL"}, example = "AUTO"))
            @PathVariable("policy") String policy,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    description = "Header/dòng là ID tại SO; hàng/Site/kho dùng mã nghiệp vụ. "
                            + "quantity theo unit đầu vào, Kho quy đổi về đơn vị gốc. Không nhập vị trí thực.",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = BaseTransactionDTO.class)),
                            examples = @ExampleObject(value = """
                                    [{"headerId":100,"headerCode":"SO-001","id":200,"code":"SO-001.1",
                                      "itemCode":"HH-001","siteCode":"SITE-A","warehouseCode":"WH-A",
                                      "quantity":10,"unit":"PCS"}]
                                    """)))
            @RequestBody List<BaseTransactionDTO> DTOs
    ) {
        try {
            service.processSO(RequestContext.of(cid, uid), policy, DTOs);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/process-cancel/so/{policy}")
    @Operation(
            summary = "Hoàn giữ tồn của SO",
            description = "AUTO hoàn phần giữ còn hợp lệ của đúng SO/dòng. Dùng mã hàng/Site/kho; "
                    + "không dùng cấu hình vị trí mới để chặn hoàn phần giữ cũ. "
                    + "Lỗi Kho phải dừng đổi trạng thái SO; không bỏ qua lỗi HTTP hoặc code nghiệp vụ. "
                    + "Chỉ hoàn giữ còn lại của SO; không đảo GI đã ghi sổ hoặc tự sửa giữ DO lịch sử. "
                    + "NONE/MANUAL là no-op và SO không gửi lệnh này."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "BaseResponse code=0, không có data",
                    content = @Content(schema = @Schema(implementation = BaseResponse.class))),
            @ApiResponse(responseCode = "400", description = "Nguồn/giữ hoặc số dư không hợp lệ; "
                    + "không bỏ qua lỗi trước khi đổi trạng thái SO",
                    content = @Content(schema = @Schema(implementation = BaseResponse.class)))
    })
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> processCancelSO(
            @Parameter(description = "Company đã tạo giữ SO", example = "137")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Người thực hiện dùng cho audit", example = "sales-user")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Luồng SO mới chỉ gọi AUTO khi cần hoàn giữ",
                    schema = @Schema(allowableValues = {"AUTO", "NONE", "MANUAL"}, example = "AUTO"))
            @PathVariable("policy") String policy,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    description = "Đúng identity SO/header/dòng đã giữ; không truyền identity của DO hoặc GI để hoàn SO.",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = BaseTransactionDTO.class)),
                            examples = @ExampleObject(value = """
                                    [{"headerId":100,"headerCode":"SO-001","id":200,"code":"SO-001.1",
                                      "itemCode":"HH-001","siteCode":"SITE-A","warehouseCode":"WH-A",
                                      "quantity":10,"unit":"PCS"}]
                                    """)))
            @RequestBody List<BaseTransactionDTO> DTOs
    ) {
        try {
            service.processCancelSO(RequestContext.of(cid, uid), policy, DTOs);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/process/do")
    @Operation(
            summary = "Process inventory by DO Transaction",
            description = "Endpoint tương thích tích hợp cũ. Luồng SO→DO→GI mới không gọi từ DO start/cancel; "
                    + "DO mới không giữ hàng, GI nhận trực tiếp giữ SO khi gửi duyệt."
    )
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> processDO(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload DTOs") @RequestBody List<BaseTransactionDTO> DTOs
    ) {
        try {
            service.processDO(RequestContext.of(cid, uid), DTOs);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/process-cancel/do")
    @Operation(
            summary = "Process cancel inventory by DO Transaction",
            description = "Endpoint tương thích tích hợp cũ; không gọi từ cancel-request DO mới và không dùng "
                    + "để nhả giữ SO. Claim GI lịch sử phải hoàn đúng parent đã lưu theo nghiệp vụ tương ứng."
    )
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> processCancelDO(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload DTOs") @RequestBody List<BaseTransactionDTO> DTOs
    ) {
        try {
            service.processCancelDO(RequestContext.of(cid, uid), DTOs);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
