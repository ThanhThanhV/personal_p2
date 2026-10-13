package com.xdp.inv.controller;

import com.xdp.inv.service.ItemUsageService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.dto.ItemUsageDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/item-usage")
@RequiredArgsConstructor
@RegisterReflectionForBinding(ItemUsageDTO.class)
@Tag(name = "Item usage", description = "Kiểm tra dữ liệu sử dụng và khả năng đổi đơn vị hàng hóa trong Inventory; quyền VIEW.")
public class ItemUsageController {

    private final ItemUsageService service;

    @GetMapping("/check")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Operation(
            summary = "Kiểm tra dữ liệu sử dụng hàng hóa theo mã trong company",
            description = "Đọc trực tiếp DB, gồm cả Item ngừng hoạt động. Chứng từ gồm phiếu kho, kiểm kê, yêu cầu và tác vụ WMS. Status 1=đã duyệt, "
                    + "2=chờ duyệt, 5=nháp chặn đổi phương pháp tính giá và đơn vị. checkStorage=true kiểm tra thêm "
                    + "ITEM_SITE, ITEM_SITE_HISTORY, ITEM_WAREHOUSE, ITEM_WAREHOUSE_HISTORY, LOT_MASTER, "
                    + "LOT_HISTORY, ITEM_WAREHOUSE_ALLOCATION theo tồn tại bản ghi, không lọc status/số dư. "
                    + "targetUnit yêu cầu checkStorage=true và kiểm tra cả khả năng đổi cấu hình quy đổi. "
                    + "Giữ nguyên đơn vị trả unitChangeValid=true kể cả đã có usage. Kết quả bị chặn vẫn là HTTP 200 "
                    + "với unitChangeValid=false và lý do trong data. Không gọi PO, không ghi dữ liệu, không cache. "
                    + "checkInactive=true kiểm tra thêm tồn kho, lượng bị giữ và tồn lô để ngừng sử dụng; "
                    + "inactiveMessage trả lý do số dư chặn, documentCode/status vẫn chặn theo trạng thái 1/2/5. "
                    + "found=false chỉ xác nhận không có Item tại Inventory. Snapshot này không thay thế kiểm tra PO "
                    + "hoặc kiểm tra lại dưới khóa khi lưu; dữ liệu có thể phát sinh sau bước kiểm tra.",
            parameters = {
                    @Parameter(name = "key", in = ParameterIn.HEADER,
                            description = "Service key theo cơ chế xác thực liên service hiện có"),
                    @Parameter(name = "Accept-Language", in = ParameterIn.HEADER,
                            description = "Ngôn ngữ thông báo: en, vi hoặc lo", example = "vi",
                            schema = @Schema(type = "string", allowableValues = {"en", "vi", "lo"}))
            },
            responses = {
                    @ApiResponse(responseCode = "200", useReturnTypeSchema = true,
                            description = "BaseResponse<ItemUsageDTO>: code=0, success=true; kết quả kiểm tra nằm trong data",
                            content = @Content(mediaType = "application/json", examples = {
                                    @ExampleObject(name = "Đổi đơn vị hợp lệ", value = """
                                            {"code":"0","success":true,"data":{"found":true,"storageChecked":true,
                                            "unit":"EA","pricingMethod":"FIFO","storageSources":[],
                                            "targetUnit":"BOX","unitChangeValid":true}}
                                            """),
                                    @ExampleObject(name = "Bị chặn đổi đơn vị", value = """
                                            {"code":"0","success":true,"data":{"found":true,"storageChecked":true,
                                            "unit":"EA","pricingMethod":"FIFO","documentCode":"INV-000123",
                                            "documentStatus":2,"storageSources":["ITEM_WAREHOUSE"],"targetUnit":"BOX",
                                            "unitChangeValid":false,"unitChangeMessage":"Hàng hóa đã có dữ liệu sử dụng, không thể đổi đơn vị."}}
                                            """),
                                    @ExampleObject(name = "Chưa có hàng hóa kho", value = """
                                            {"code":"0","success":true,"data":{"found":false,"storageChecked":true,
                                            "storageSources":[],"targetUnit":"BOX","unitChangeValid":true}}
                                            """),
                                    @ExampleObject(name = "Chỉ kiểm tra phương pháp tính giá", value = """
                                            {"code":"0","success":true,"data":{"found":true,"storageChecked":false,
                                            "unit":"EA","pricingMethod":"FIFO","documentCode":"INV-000123",
                                            "documentStatus":5,"storageSources":[]}}
                                            """),
                                    @ExampleObject(name = "Ngừng sử dụng bị chặn do lượng bị giữ", value = """
                                            {"code":"0","success":true,"data":{"found":true,"storageChecked":false,
                                            "unit":"EA","pricingMethod":"FIFO","storageSources":[],"inactiveChecked":true,
                                            "inactiveMessage":"Không thể ngừng hoạt động hàng hóa TPS-01: kho NK có tồn thực tế 0, trong đó đang bị giữ 10; lô - có tồn khả dụng 0."}}
                                            """),
                                    @ExampleObject(name = "Quy đổi không hợp lệ", value = """
                                            {"code":"0","success":true,"data":{"found":true,"storageChecked":true,
                                            "unit":"EA","pricingMethod":"FIFO","storageSources":[],"targetUnit":"BOX",
                                            "unitChangeValid":false,"unitChangeMessage":"Không có đường quy đổi từ EA về BOX."}}
                                            """)
                            })),
                    @ApiResponse(responseCode = "400",
                            description = "Envelope lỗi theo ResponseUtils. Mã 6414: itemCode rỗng hoặc targetUnit đi với "
                                    + "checkStorage=false; 6415: lỗi đọc DB/quy đổi hoặc dữ liệu Item không duy nhất. "
                                    + "1124: targetUnit rỗng; 1804: targetUnit sai định dạng. code có tiền tố SCM-INV-. "
                                    + "Thông báo theo EN/VI/LO; lỗi không đồng nghĩa hàng hóa chưa được sử dụng.",
                            content = @Content(mediaType = "application/json",
                                    schema = @Schema(implementation = BaseResponse.class), examples = {
                                    @ExampleObject(name = "Yêu cầu không hợp lệ", value = """
                                            {"code":"SCM-INV-6414","success":false,
                                            "title":"Vui lòng cung cấp mã hàng hóa hợp lệ và bật kiểm tra dữ liệu kho khi gửi đơn vị đích.",
                                            "message":"Vui lòng cung cấp mã hàng hóa hợp lệ và bật kiểm tra dữ liệu kho khi gửi đơn vị đích."}
                                            """),
                                    @ExampleObject(name = "Không đọc được dữ liệu", value = """
                                            {"code":"SCM-INV-6415","success":false,
                                            "title":"Không kiểm tra được dữ liệu sử dụng hoặc quy đổi hàng hóa tại Kho. Vui lòng thử lại sau.",
                                            "message":"Không kiểm tra được dữ liệu sử dụng hoặc quy đổi hàng hóa tại Kho. Vui lòng thử lại sau."}
                                            """)
                            }))
            })
    public ResponseEntity<BaseResponse<ItemUsageDTO>> check(
            @Parameter(description = "Company/tenant sở hữu hàng hóa; dùng cid của company cần kiểm tra",
                    example = "137", schema = @Schema(defaultValue = "0"))
            @RequestHeader(value = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Định danh người gọi theo cơ chế xác thực hiện có", required = true, example = "system")
            @RequestHeader("uid") String uid,
            @Parameter(description = "Mã hàng hóa trong company, không truyền ID nội bộ liên service",
                    required = true, example = "TPS-01")
            @RequestParam String itemCode,
            @Parameter(description = "true: kiểm tra phiếu và bảy nguồn kho để đổi đơn vị; "
                    + "false: chỉ kiểm tra phiếu để đổi phương pháp tính giá", schema = @Schema(defaultValue = "true"))
            @RequestParam(defaultValue = "true") boolean checkStorage,
            @Parameter(description = "Đơn vị gốc dự kiến, tùy chọn và chỉ đi cùng checkStorage=true. "
                    + "Trim/viết hoa, chỉ chứa A-Z và 0-9; bỏ qua tham số để chỉ lấy snapshot usage", example = "BOX")
            @RequestParam(required = false) String targetUnit,
            @Parameter(description = "Kiểm tra số dư ngừng sử dụng: onHand, allocated của kho và available của lô. "
                    + "Nhận inactiveChecked=true mới được coi là đã kiểm tra; vẫn kiểm tra phiếu và PO.",
                    schema = @Schema(defaultValue = "false"))
            @RequestParam(defaultValue = "false") boolean checkInactive
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.check(RequestContext.of(cid, uid), itemCode, checkStorage, targetUnit, checkInactive));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
