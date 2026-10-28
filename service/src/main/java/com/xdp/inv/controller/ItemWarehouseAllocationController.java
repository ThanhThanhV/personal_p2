package com.xdp.inv.controller;

import com.xdp.inv.service.AllocationCommandService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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
                    + "NONE/MANUAL không tạo giữ."
    )
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> processSO(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Policy") @PathVariable("policy") String policy,
            @Parameter(description = "Payload DTOs") @RequestBody List<BaseTransactionDTO> DTOs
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
                    + "Lỗi Kho phải dừng đổi trạng thái SO; không bỏ qua lỗi HTTP hoặc code nghiệp vụ."
    )
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> processCancelSO(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Policy") @PathVariable("policy") String policy,
            @Parameter(description = "Payload DTOs") @RequestBody List<BaseTransactionDTO> DTOs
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
            description = "Process inventory allocation based on Sales Order transaction details"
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
            description = "Process cancel inventory allocation based on Sales Order transaction details"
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
